package com.shiguang.baby.data.p2p

import com.shiguang.baby.data.sync.DeleteLogCodec
import com.shiguang.baby.data.sync.SyncPackageCodec
import com.shiguang.baby.data.sync.SyncResultNotifier
import com.shiguang.baby.domain.p2p.AVATAR_UUID
import com.shiguang.baby.domain.p2p.AvatarMeta
import com.shiguang.baby.domain.p2p.P2pMergePlanner
import com.shiguang.baby.domain.sync.ConflictKind
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncMediaEntry
import com.shiguang.baby.domain.sync.SyncMediaIndex
import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.SocketTimeoutException
import java.security.MessageDigest

data class P2pSyncSummary(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val deleted: Int = 0,
    val conflictCount: Int = 0
)

sealed class P2pProgress {
    data object Idle : P2pProgress()
    data object Exchanging : P2pProgress()
    data object Merging : P2pProgress()
    data class Transferring(val label: String, val current: Int, val total: Int) : P2pProgress()
    data class Conflicting(val pending: Int) : P2pProgress()
    data class Done(val summary: P2pSyncSummary) : P2pProgress()
    data class Failed(val message: String) : P2pProgress()
}

class P2pCancelled(message: String) : Exception(message)

data class PairCodeRequest(
    val peer: P2pMessage.PairCodeRequired,
    val wasTrusted: Boolean
)

/**
 * 面对面同步会话引擎（单驱动模型）：
 * 发起方是唯一驱动者——基于同一份交换快照代算对方计划（planner 镜像调用，两端计划互补），
 * 依次完成冲突裁决→拉取→推送→baby→Done；响应方是纯 serve 循环，不主动发起任何请求。
 * 所有阻塞收发包裹在 Dispatchers.IO；取消/断开依赖 P2pConnection.close() 解除阻塞读。
 */
class P2pSyncEngine(
    private val store: P2pLocalStore,
    private val trustedDevices: TrustedDeviceStore
) {

    private val _progress = MutableStateFlow<P2pProgress>(P2pProgress.Idle)
    val progress: StateFlow<P2pProgress> = _progress.asStateFlow()

    private val resultNotifier = SyncResultNotifier()
    val resultEvents: Flow<SyncResultEvent> = resultNotifier.events

    private val chunkBuf = ByteArray(512 * 1024)

    suspend fun runInitiator(
        conn: P2pConnection,
        deviceName: String,
        deviceId: String,
        requestPairCode: suspend (PairCodeRequest) -> String,
        onAuthorized: () -> Unit,
        resolveConflicts: suspend (List<SyncConflict>) -> Map<String, String>
    ): P2pProgress = withContext(Dispatchers.IO) {
        var downloaded = 0
        var uploaded = 0
        var deletedCount = 0
        val pendingMark = mutableListOf<String>() // 推送成功 uuid 收集，Done 双向确认后才 markSynced，中途失败保持 dirty 可重推
        try {
            conn.sendText(P2pProtocol.encode(P2pMessage.Hello(P2P_PROTOCOL_VERSION, deviceName, deviceId)))
            val ack = awaitAuthorization(conn, requestPairCode)
            if (ack.protocolVersion != P2P_PROTOCOL_VERSION) {
                failVersion(conn)
            }
            // 被连接方确认落盘成功才回 true；已存在的信任会话只刷新 lastSeenAt
            if (ack.trustGranted) {
                trustedDevices.trust(ack.deviceId, ack.deviceName)
            } else if (trustedDevices.isTrusted(ack.deviceId)) {
                trustedDevices.touch(ack.deviceId, ack.deviceName)
            }
            onAuthorized()
            _progress.value = P2pProgress.Exchanging
            val mySnapshot = store.buildSnapshot()
            val myDirty = store.dirtyUuids()
            val myDeleteLog = store.deleteLog()
            val myAvatar = store.avatarMeta()
            conn.sendText(P2pProtocol.encode(
                buildHelloAck(mySnapshot, myDirty, myDeleteLog, myAvatar, deviceName, deviceId)
            ))

            _progress.value = P2pProgress.Merging
            val peerSnapshot = decodePeerSnapshot(ack)
            val peerDirty = ack.dirtyUuids.toSet()
            val peerDeleteLog = DeleteLogCodec.decode(ack.deleteLogJson)
            val peerAvatar = P2pProtocol.decodeAvatarMeta(ack.avatarMetaJson)
            val myPlan = P2pMergePlanner.plan(mySnapshot, peerSnapshot, myDirty, peerDirty, myDeleteLog, peerDeleteLog, myAvatar, peerAvatar)
            // 代算对方计划（同一份快照镜像调用；planner 两端互补已由双视角测试保证）
            val peerPlan = P2pMergePlanner.plan(peerSnapshot, mySnapshot, peerDirty, myDirty, peerDeleteLog, myDeleteLog, peerAvatar, myAvatar)

            // 冲突裁决（传输前完成，响应方在 serve 循环阻塞读等待，属正常等待）
            val choices: Map<String, String> = if (myPlan.conflicts.isNotEmpty()) {
                _progress.value = P2pProgress.Conflicting(myPlan.conflicts.size)
                resolveConflicts(myPlan.conflicts)
            } else emptyMap()
            var babyKeepPeer = false
            var babyKeepLocal = false
            for (conflict in myPlan.conflicts) {
                val keep = choices[conflict.uuid] ?: continue
                conn.sendText(P2pProtocol.encode(P2pMessage.ConflictChoice(conflict.uuid, conflict.kind.name, keep)))
                if (conflict.kind == ConflictKind.BABY_BIRTH_DATE) {
                    when (keep) {
                        P2pProtocol.KEEP_PEER -> babyKeepPeer = true
                        P2pProtocol.KEEP_LOCAL -> babyKeepLocal = true
                    }
                }
            }

            // 拉取：myPlan.toPull + 头像 + 媒体冲突中对方胜出的文件
            val pullList = myPlan.toPull.toMutableList()
            if (myPlan.avatarPull) pullList += avatarEntry(peerAvatar)
            pullList += myPlan.conflicts.mapNotNull { c ->
                if (c.kind == ConflictKind.MEDIA_CONTENT && choices[c.uuid] == P2pProtocol.KEEP_PEER) c.remoteMedia else null
            }
            conn.setReadTimeout(P2pConnection.TRANSFER_TIMEOUT_MS)
            ensureSpace(pullList)
            pullFiles(conn, pullList) { downloaded += it }

            // 推送：对方计划的 toPull + 头像 + 媒体冲突中本机胜出的文件（对方需要）
            val pushList = peerPlan.toPull.toMutableList()
            if (peerPlan.avatarPull) pushList += avatarEntry(myAvatar)
            pushList += myPlan.conflicts.mapNotNull { c ->
                if (c.kind == ConflictKind.MEDIA_CONTENT && choices[c.uuid] == P2pProtocol.KEEP_LOCAL) c.localMedia else null
            }
            val pushed = pushFiles(conn, pushList)
            uploaded += pushed.size
            pendingMark += pushed // Done 双向确认后再清 dirty，中途失败保持 dirty 可重推

            // baby：对方需要的我的 baby（对方视角 babyApplyPeer，或出生日期冲突本机胜）
            val babyForPeer = peerPlan.babyApplyPeer ?: mySnapshot.baby?.takeIf { babyKeepLocal }
            if (babyForPeer != null) {
                conn.sendText(P2pProtocol.encode(P2pMessage.BabyUpdate(SyncPackageCodec.encodeBaby(babyForPeer))))
            }

            // 应用本地
            deletedCount = myPlan.toDeleteLocal.size
            if (myPlan.toDeleteLocal.isNotEmpty()) store.deleteLocal(myPlan.toDeleteLocal)
            for (meta in myPlan.metaApplyPeerWins) store.applyMeta(meta)
            when {
                babyKeepPeer -> peerSnapshot.baby?.let { store.applyBaby(it) }
                !babyKeepLocal -> myPlan.babyApplyPeer?.let { store.applyBaby(it) }
            }

            val summary = P2pSyncSummary(uploaded, downloaded, deletedCount, myPlan.conflicts.size)
            conn.sendText(P2pProtocol.encode(P2pMessage.Done(summary.uploaded, summary.downloaded, summary.deleted, summary.conflictCount)))
            val finalText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
            when (val final = P2pProtocol.decode(finalText)) {
                is P2pMessage.Done -> Unit
                is P2pMessage.Cancel -> throw P2pCancelled(final.reason)
                else -> throw P2pProtocolException("期望 Done")
            }
            if (pendingMark.isNotEmpty()) store.markSynced(pendingMark)
            finishDone(summary)
        } catch (e: P2pCancelled) {
            finishFailed(e.message ?: "同步已取消")
        } catch (e: CancellationException) {
            runCatching { conn.close() }
            throw e
        } catch (e: SocketTimeoutException) {
            finishFailed("连接超时，请确认双方仍在同步页面后重试")
        } catch (e: Exception) {
            runCatching { conn.sendText(P2pProtocol.encode(P2pMessage.Cancel(e.message ?: "错误"))) }
            finishFailed(e.message ?: "同步失败")
        } finally {
            runCatching { conn.close() }
        }
    }

    /**
     * 被连接方在展示确认面板前读取 Hello。
     * 成功后将读超时恢复为握手窗口；版本/协议/超时失败时尽力告知对端并抛出中文异常。
     */
    suspend fun readHello(conn: P2pConnection): P2pMessage.Hello = withContext(Dispatchers.IO) {
        conn.setReadTimeout(P2pConnection.HELLO_TIMEOUT_MS)
        val text = try {
            conn.receiveText() ?: throw P2pProtocolException("连接中断")
        } catch (e: SocketTimeoutException) {
            handshakeError(conn, P2pProtocol.ERR_VERSION, "握手超时，请确认双方已升级到最新版本")
        }
        val hello = try {
            P2pProtocol.decode(text) as? P2pMessage.Hello
                ?: throw P2pProtocolException("期望 Hello")
        } catch (e: Exception) {
            handshakeError(conn, P2pProtocol.ERR_PROTOCOL, "连接协议异常，请确认双方已升级到最新版本")
        }
        if (hello.protocolVersion != P2P_PROTOCOL_VERSION) {
            handshakeError(conn, P2pProtocol.ERR_VERSION, "协议版本不一致，请双方升级 App")
        }
        conn.setReadTimeout(P2pConnection.HANDSHAKE_TIMEOUT_MS)
        hello
    }

    /** 被连接方用户拒绝：先告知对端，再关闭连接。 */
    suspend fun reject(conn: P2pConnection, message: String = "对方拒绝同步") {
        withContext(Dispatchers.IO) {
            runCatching {
                conn.sendText(P2pProtocol.encode(P2pMessage.Err(P2pProtocol.ERR_REJECTED, message)))
            }
            runCatching { conn.close() }
        }
    }

    suspend fun runResponder(
        conn: P2pConnection,
        hello: P2pMessage.Hello,
        deviceName: String,
        deviceId: String,
        trustRequested: Boolean,
        onPairCode: (String) -> Unit,
        onAuthorized: () -> Unit
    ): P2pProgress = withContext(Dispatchers.IO) {
        var downloaded = 0
        var uploaded = 0
        var deletedCount = 0
        val pendingMark = mutableListOf<String>() // 服务成功 uuid 收集，Done 双向确认后才 markSynced，中途失败保持 dirty 可重推
        try {
            if (hello.protocolVersion != P2P_PROTOCOL_VERSION) {
                failVersion(conn)
            }
            val peerTrusted = trustedDevices.isTrusted(hello.deviceId)
            var trustGranted = false
            if (peerTrusted) {
                trustedDevices.touch(hello.deviceId, hello.deviceName)
            } else {
                val pairCode = generatePairCode()
                conn.sendText(P2pProtocol.encode(
                    P2pMessage.PairCodeRequired(P2P_PROTOCOL_VERSION, deviceName, deviceId)
                ))
                onPairCode(pairCode)
                val proofText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
                val proof = when (val decoded = P2pProtocol.decode(proofText)) {
                    is P2pMessage.PairCodeProof -> decoded
                    is P2pMessage.Err -> throw P2pProtocolException(errText(decoded))
                    is P2pMessage.Cancel -> throw P2pCancelled(decoded.reason)
                    else -> throw P2pProtocolException("期望 PairCodeProof")
                }
                if (proof.pairCode != pairCode) {
                    conn.sendText(P2pProtocol.encode(P2pMessage.Err(P2pProtocol.ERR_PAIR_CODE, "配对码错误")))
                    throw P2pProtocolException("配对码错误")
                }
                if (trustRequested) {
                    trustGranted = trustedDevices.trust(hello.deviceId, hello.deviceName)
                }
            }
            onAuthorized() // 授权通过：通知 UI 离开确认/配对码页进入同步；须早于首个进度发射
            // 会话超时推迟到首个文件请求/推送到达再切短：在此之前发起方可能正阻塞在用户冲突裁决，
            // 与配对码输入同为用户交互窗口，应沿用握手超时（180s）而非帧间超时（30s）。
            _progress.value = P2pProgress.Exchanging
            val mySnapshot = store.buildSnapshot()
            val myDirty = store.dirtyUuids()
            val myDeleteLog = store.deleteLog()
            val myAvatar = store.avatarMeta()
            conn.sendText(P2pProtocol.encode(
                buildHelloAck(
                    mySnapshot, myDirty, myDeleteLog, myAvatar, deviceName, deviceId,
                    trustGranted = trustGranted
                )
            ))
            val ackText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
            val ack = when (val decoded = P2pProtocol.decode(ackText)) {
                is P2pMessage.HelloAck -> decoded
                is P2pMessage.Err -> throw P2pProtocolException(decoded.message)
                else -> throw P2pProtocolException("期望 HelloAck")
            }

            _progress.value = P2pProgress.Merging
            val peerSnapshot = decodePeerSnapshot(ack)
            val peerDirty = ack.dirtyUuids.toSet()
            val peerDeleteLog = DeleteLogCodec.decode(ack.deleteLogJson)
            val peerAvatar = P2pProtocol.decodeAvatarMeta(ack.avatarMetaJson)
            val myPlan = P2pMergePlanner.plan(mySnapshot, peerSnapshot, myDirty, peerDirty, myDeleteLog, peerDeleteLog, myAvatar, peerAvatar)

            // serve 循环：响应发起方的一切驱动，不主动发起请求
            var babyUpdatedByPush = false
            loop@ while (true) {
                val text = conn.receiveText() ?: throw P2pProtocolException("连接中断")
                when (val msg = P2pProtocol.decode(text)) {
                    is P2pMessage.ConflictChoice -> Unit // 裁决结果由发起方的拉取/推送/BabyUpdate 体现，本地无需动作
                    is P2pMessage.FileRequest -> {
                        conn.setReadTimeout(P2pConnection.TRANSFER_TIMEOUT_MS) // 首个传输请求到达：进入帧密集交换，切短超时
                        val served = serveRequest(conn, msg.uuids)
                        uploaded += served.size
                        pendingMark += served // 待发起方 Done 到达后统一清
                    }
                    is P2pMessage.FilePush -> {
                        conn.setReadTimeout(P2pConnection.TRANSFER_TIMEOUT_MS) // 同上：推送路径同样进入帧密集交换
                        val entry = decodeEntryJson(msg.entryJson)
                        if (entry != null) {
                            if (entry.fileSize > 0 && store.freeBytes() < entry.fileSize) {
                                throw P2pCancelled("本机存储空间不足（需约 ${maxOf(1L, entry.fileSize / 1024 / 1024)}MB）")
                            }
                            _progress.value = P2pProgress.Transferring("接收推送", downloaded + 1, 0)
                            if (receiveFileBody(conn, entry)) downloaded++
                        } else {
                            skipFileBody(conn) // 元数据损坏：仍需消费文件体，避免二进制帧错位到 serve 循环
                        }
                    }
                    is P2pMessage.BabyUpdate -> {
                        val baby = runCatching { SyncPackageCodec.decodeBaby(msg.babyJson) }.getOrNull()
                        if (baby != null) {
                            store.applyBaby(baby)
                            babyUpdatedByPush = true
                        }
                    }
                    is P2pMessage.Done -> break@loop
                    is P2pMessage.Cancel -> throw P2pCancelled(msg.reason)
                    is P2pMessage.Err -> throw P2pProtocolException(msg.message)
                    else -> throw P2pProtocolException("意外的消息 ${msg.t}")
                }
            }
            if (pendingMark.isNotEmpty()) store.markSynced(pendingMark)

            // 应用本地
            deletedCount = myPlan.toDeleteLocal.size
            if (myPlan.toDeleteLocal.isNotEmpty()) store.deleteLocal(myPlan.toDeleteLocal)
            for (meta in myPlan.metaApplyPeerWins) store.applyMeta(meta)
            if (!babyUpdatedByPush) myPlan.babyApplyPeer?.let { store.applyBaby(it) }

            val summary = P2pSyncSummary(uploaded, downloaded, deletedCount, myPlan.conflicts.size)
            conn.sendText(P2pProtocol.encode(P2pMessage.Done(summary.uploaded, summary.downloaded, summary.deleted, summary.conflictCount)))
            finishDone(summary)
        } catch (e: P2pCancelled) {
            finishFailed(e.message ?: "同步已取消")
        } catch (e: CancellationException) {
            runCatching { conn.close() }
            throw e
        } catch (e: SocketTimeoutException) {
            finishFailed("连接超时，请确认双方仍在同步页面后重试")
        } catch (e: Exception) {
            runCatching { conn.sendText(P2pProtocol.encode(P2pMessage.Cancel(e.message ?: "错误"))) }
            finishFailed(e.message ?: "同步失败")
        } finally {
            runCatching { conn.close() }
        }
    }

    // ---------- 内部 ----------

    private suspend fun ensureSpace(entries: List<SyncMediaEntry>) {
        val totalBytes = entries.sumOf { it.fileSize }.coerceAtLeast(0L)
        if (totalBytes > 0 && store.freeBytes() in 0 until totalBytes) {
            throw P2pCancelled("本机存储空间不足（需约 ${maxOf(1L, totalBytes / 1024 / 1024)}MB）")
        }
    }

    /** 拉取：发 FileRequest → 逐文件接收 FileMeta / CHUNK… / FileEnd → 校验 → 落地；serve 方跳过的 uuid 以 FileEnd 空标记回应。 */
    private suspend fun pullFiles(conn: P2pConnection, entries: List<SyncMediaEntry>, onApplied: (Int) -> Unit) {
        if (entries.isEmpty()) return
        conn.sendText(P2pProtocol.encode(P2pMessage.FileRequest(entries.map { it.uuid })))
        var done = 0
        for (entry in entries) {
            _progress.value = P2pProgress.Transferring("拉取", done + 1, entries.size)
            val metaText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
            when (val first = P2pProtocol.decode(metaText)) {
                is P2pMessage.FileEnd -> continue // 对方文件缺失，跳过
                is P2pMessage.Cancel -> throw P2pCancelled(first.reason)
                is P2pMessage.FileMeta -> if (receiveFileBody(conn, entry, first.contentHash)) {
                    done++
                    onApplied(1)
                }
                else -> throw P2pProtocolException("期望 FileMeta")
            }
        }
    }

    /**
     * 接收单文件数据体（CHUNK…→FileEnd），校验哈希后落地。
     * 拉取路径传 metaHash（来自 FileMeta 声明）；推送路径（FilePush）用 entry.contentHash。
     * 返回是否成功（仅哈希不符跳过该文件，整体继续）；IO/落地异常向上传播终止会话。
     */
    private suspend fun receiveFileBody(conn: P2pConnection, entry: SyncMediaEntry, metaHash: String? = null): Boolean {
        val expectedHash = metaHash ?: entry.contentHash
        val tmp = File.createTempFile("p2p_", ".tmp")
        val maxBytes = when {
            entry.uuid == AVATAR_UUID -> P2P_MAX_AVATAR_BYTES
            entry.fileSize > 0 -> entry.fileSize + P2P_SIZE_SLACK_BYTES
            else -> P2P_MAX_UNKNOWN_BYTES
        }
        return try {
            FileOutputStream(tmp).use { out ->
                var written = 0L
                while (true) {
                    val frame = conn.receiveFrame() ?: throw P2pProtocolException("连接中断")
                    if (frame.type == FrameCodec.TYPE_TEXT) {
                        val end = P2pProtocol.decode(String(frame.payload, Charsets.UTF_8)) as? P2pMessage.FileEnd
                            ?: throw P2pProtocolException("期望 FileEnd")
                        if (end.uuid != entry.uuid && entry.uuid != AVATAR_UUID) {
                            throw P2pProtocolException("文件流 uuid 不匹配")
                        }
                        break
                    }
                    written += frame.payload.size
                    if (written > maxBytes) {
                        throw P2pProtocolException("接收数据超过上限(${maxBytes / 1024 / 1024}MB)，中止会话")
                    }
                    out.write(frame.payload)
                }
            }
            val actual = md5Hex(tmp)
            if (!expectedHash.isNullOrBlank() && actual != expectedHash) {
                false // 哈希不符：跳过（tmp 由 finally 清理）
            } else {
                if (entry.uuid == AVATAR_UUID) {
                    store.applyAvatar(tmp, AvatarMeta(expectedHash, extensionOf(entry.file), entry.updatedAt, entry.file))
                } else {
                    store.applyMedia(entry, tmp)
                }
                true
            }
        } finally {
            tmp.delete() // 落地成功时文件已被 rename 走，delete 为无害 no-op
        }
    }

    /** 消费并丢弃一个文件体（CHUNK…→FileEnd），用于 FilePush 元数据损坏时保持帧对齐。 */
    private fun skipFileBody(conn: P2pConnection) {
        var discarded = 0L
        while (true) {
            val frame = conn.receiveFrame() ?: throw P2pProtocolException("连接中断")
            if (frame.type == FrameCodec.TYPE_TEXT) break
            discarded += frame.payload.size
            if (discarded > P2P_MAX_UNKNOWN_BYTES) throw P2pProtocolException("丢弃流超过上限，中止会话")
        }
    }

    /** 推送：对每个 entry 发 FilePush(单条 entry JSON) + CHUNK… + FileEnd（接收方被动落地）。返回实际发送成功的 uuid。 */
    private suspend fun pushFiles(conn: P2pConnection, entries: List<SyncMediaEntry>): List<String> {
        if (entries.isEmpty()) return emptyList()
        val sent = mutableListOf<String>()
        for (entry in entries) {
            _progress.value = P2pProgress.Transferring("推送", sent.size + 1, entries.size)
            val file = store.mediaFile(entry.uuid) ?: continue // 推送方自行跳过，接收方不感知此文件，无帧错位
            conn.sendText(P2pProtocol.encode(P2pMessage.FilePush(encodeEntryJson(entry))))
            FileInputStream(file).use { input ->
                while (true) {
                    val n = input.read(chunkBuf)
                    if (n <= 0) break
                    conn.sendBinary(if (n == chunkBuf.size) chunkBuf else chunkBuf.copyOf(n))
                }
            }
            conn.sendText(P2pProtocol.encode(P2pMessage.FileEnd(entry.uuid, entry.contentHash)))
            sent += entry.uuid
        }
        return sent
    }

    /** serve 拉取请求：逐文件 FileMeta + CHUNK… + FileEnd；文件缺失时发 FileEnd 空标记让拉取方跳过。返回成功服务的 uuid。 */
    private suspend fun serveRequest(conn: P2pConnection, uuids: List<String>): List<String> {
        val served = mutableListOf<String>()
        val snapshot = store.buildSnapshot()
        val avatarMeta = store.avatarMeta()
        for ((index, uuid) in uuids.withIndex()) {
            _progress.value = P2pProgress.Transferring("对方拉取", index + 1, uuids.size)
            val entry = if (uuid == AVATAR_UUID) avatarEntry(avatarMeta) else snapshot.media[uuid]
            val file = store.mediaFile(uuid)
            if (entry == null || file == null) {
                conn.sendText(P2pProtocol.encode(P2pMessage.FileEnd(uuid, null)))
                continue
            }
            conn.sendText(P2pProtocol.encode(
                P2pMessage.FileMeta(uuid, entry.file, entry.mimeType, file.length(), entry.contentHash)
            ))
            FileInputStream(file).use { input ->
                while (true) {
                    val n = input.read(chunkBuf)
                    if (n <= 0) break
                    conn.sendBinary(if (n == chunkBuf.size) chunkBuf else chunkBuf.copyOf(n))
                }
            }
            conn.sendText(P2pProtocol.encode(P2pMessage.FileEnd(uuid, entry.contentHash)))
            served += uuid
        }
        return served
    }

    private fun extensionOf(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "")
        return if (ext.isBlank()) ".jpg" else ".$ext"
    }

    /** 单条 entry JSON：复用 media index 编解码格式（items 数组取一项 / 包裹回数组），两端对称。 */
    private fun encodeEntryJson(entry: SyncMediaEntry): String =
        JSONObject(SyncPackageCodec.encodeMediaIndex(SyncMediaIndex(items = listOf(entry))))
            .getJSONArray("items").getJSONObject(0).toString()

    private fun decodeEntryJson(entryJson: String): SyncMediaEntry? = runCatching {
        SyncPackageCodec.decodeMediaIndex("""{"formatVersion":1,"items":[$entryJson]}""").items.firstOrNull()
    }.getOrNull()

    /**
     * 发起方完成首轮授权：
     * - 已信任：直接收到 HelloAck；
     * - 未信任/信任已撤销：收到 PairCodeRequired -> 取码 -> 提交 PairCodeProof -> 等 HelloAck。
     */
    private suspend fun awaitAuthorization(
        conn: P2pConnection,
        requestPairCode: suspend (PairCodeRequest) -> String
    ): P2pMessage.HelloAck {
        val firstText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
        return when (val first = P2pProtocol.decode(firstText)) {
            is P2pMessage.HelloAck -> first
            is P2pMessage.PairCodeRequired -> {
                if (first.protocolVersion != P2P_PROTOCOL_VERSION) {
                    failVersion(conn)
                }
                // 对方不再认可本机信任：清除陈旧记录并由 UI 提示重新配对
                val wasTrusted = trustedDevices.isTrusted(first.deviceId)
                if (wasTrusted) trustedDevices.remove(first.deviceId)
                val code = requestPairCode(PairCodeRequest(first, wasTrusted))
                if (code.length != 6) throw P2pProtocolException("请输入 6 位配对码")
                conn.sendText(P2pProtocol.encode(P2pMessage.PairCodeProof(code)))
                val replyText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
                when (val reply = P2pProtocol.decode(replyText)) {
                    is P2pMessage.HelloAck -> reply
                    is P2pMessage.Err -> throw P2pProtocolException(errText(reply))
                    is P2pMessage.Cancel -> throw P2pCancelled(reply.reason)
                    else -> throw P2pProtocolException("期望 HelloAck")
                }
            }
            is P2pMessage.Err -> throw P2pProtocolException(errText(first))
            is P2pMessage.Cancel -> throw P2pCancelled(first.reason)
            else -> throw P2pProtocolException("期望 HelloAck 或 PairCodeRequired")
        }
    }

    private fun handshakeError(conn: P2pConnection, code: Int, message: String): Nothing {
        runCatching { conn.sendText(P2pProtocol.encode(P2pMessage.Err(code, message))) }
        throw P2pProtocolException(message)
    }

    private fun failVersion(conn: P2pConnection): Nothing =
        handshakeError(conn, P2pProtocol.ERR_VERSION, "协议版本不一致，请双方升级 App")

    private fun errText(err: P2pMessage.Err): String {
        if (err.message.isNotBlank()) return err.message
        return when (err.code) {
            P2pProtocol.ERR_VERSION -> "协议版本不一致，请双方升级 App"
            P2pProtocol.ERR_PAIR_CODE -> "配对码错误，请重新连接"
            P2pProtocol.ERR_REJECTED -> "对方拒绝同步"
            P2pProtocol.ERR_PROTOCOL -> "连接协议异常，请确认双方已升级"
            else -> "同步失败"
        }
    }

    private fun generatePairCode(): String {
        val sb = StringBuilder()
        repeat(6) { sb.append((0..9).random()) }
        return sb.toString()
    }

    private fun buildHelloAck(
        snapshot: LocalSyncSnapshot,
        dirtyUuids: Set<String>,
        deleteLog: Map<String, Long>,
        avatar: AvatarMeta?,
        deviceName: String,
        deviceId: String,
        trustGranted: Boolean = false
    ): P2pMessage.HelloAck = P2pMessage.HelloAck(
        protocolVersion = P2P_PROTOCOL_VERSION,
        deviceName = deviceName,
        deviceId = deviceId,
        babyJson = snapshot.baby?.let { SyncPackageCodec.encodeBaby(it) },
        mediaIndexJson = SyncPackageCodec.encodeMediaIndex(SyncMediaIndex(items = snapshot.media.values.toList())),
        deleteLogJson = DeleteLogCodec.encode(deleteLog),
        dirtyUuids = dirtyUuids.toList(),
        avatarMetaJson = P2pProtocol.encodeAvatarMeta(avatar),
        freeBytes = store.freeBytes(),
        trustGranted = trustGranted
    )

    private fun decodePeerSnapshot(ack: P2pMessage.HelloAck): LocalSyncSnapshot {
        val baby = ack.babyJson?.let { runCatching { SyncPackageCodec.decodeBaby(it) }.getOrNull() }
        val index = runCatching { SyncPackageCodec.decodeMediaIndex(ack.mediaIndexJson) }.getOrNull()
        val media = index?.items?.associateBy { it.uuid } ?: emptyMap()
        return LocalSyncSnapshot(baby, media, emptyMap())
    }

    private fun avatarEntry(meta: AvatarMeta?): SyncMediaEntry = SyncMediaEntry(
        uuid = AVATAR_UUID, mediaType = "PHOTO", takenAt = 0L,
        createdAt = 0L, updatedAt = meta?.updatedAt ?: 0L,
        mimeType = "image/jpeg", fileSize = 0L,
        file = meta?.fileName ?: "SYNC_$AVATAR_UUID.jpg",
        contentHash = meta?.contentHash
    )

    private fun finishDone(summary: P2pSyncSummary): P2pProgress {
        val p = P2pProgress.Done(summary)
        _progress.value = p
        resultNotifier.publish(SyncResultEvent.Completed("面对面同步完成：上传 ${summary.uploaded}，下载 ${summary.downloaded}，删除 ${summary.deleted}"))
        return p
    }

    private fun finishFailed(message: String): P2pProgress {
        val p = P2pProgress.Failed(message)
        _progress.value = p
        resultNotifier.publish(SyncResultEvent.Failed("面对面同步失败：$message"))
        return p
    }

    private fun md5Hex(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        FileInputStream(file).use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** 接收流大小上限：有声明用声明值+松量；头像与未声明场景兜底，防对端虚报写满磁盘。 */
private const val P2P_SIZE_SLACK_BYTES = 1L * 1024 * 1024
private const val P2P_MAX_AVATAR_BYTES = 20L * 1024 * 1024
private const val P2P_MAX_UNKNOWN_BYTES = 600L * 1024 * 1024 // 媒体单文件上限 500MB
