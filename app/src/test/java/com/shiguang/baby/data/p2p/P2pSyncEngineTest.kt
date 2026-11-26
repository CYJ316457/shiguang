package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AvatarMeta
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncMediaEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class P2pSyncEngineTest {

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun entry(uuid: String, updatedAt: Long = 1L, hash: String? = null, note: String = "") = SyncMediaEntry(
        uuid = uuid, mediaType = "PHOTO", takenAt = 1L, createdAt = 1L, updatedAt = updatedAt,
        mimeType = "image/jpeg", fileSize = 0L, note = note, file = "$uuid.jpg",
        contentHash = hash ?: "hash-$uuid"
    )

    private class FakeStore(
        var media: Map<String, SyncMediaEntry> = emptyMap(),
        var files: Map<String, ByteArray> = emptyMap(),
        var deleteLog: Map<String, Long> = emptyMap(),
        var dirty: Set<String> = emptySet(),
        var baby: SyncBaby? = null,
        var avatar: AvatarMeta? = null,
        var avatarBytes: ByteArray? = null
    ) : P2pLocalStore {
        val applied = mutableListOf<String>()
        val appliedMeta = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        var appliedBaby: SyncBaby? = null
        var appliedAvatar: AvatarMeta? = null
        val tmpDir = Files.createTempDirectory("p2p").toFile()

        override suspend fun buildSnapshot() = LocalSyncSnapshot(baby, media, media.mapValues { "content://${it.key}" })
        override suspend fun dirtyUuids() = dirty
        override suspend fun deleteLog() = deleteLog
        override suspend fun mediaFile(uuid: String): File? {
            if (uuid == "baby-avatar") {
                return avatarBytes?.let { File(tmpDir, "avatar").apply { writeBytes(it) } }
            }
            return files[uuid]?.let { File(tmpDir, uuid).apply { writeBytes(it) } }
        }
        override suspend fun applyMedia(entry: SyncMediaEntry, downloadedFile: File) {
            applied += entry.uuid
            media = media + (entry.uuid to entry)
            files = files + (entry.uuid to downloadedFile.readBytes())
        }
        override suspend fun applyMeta(entry: SyncMediaEntry) {
            appliedMeta += entry.uuid
            media = media + (entry.uuid to entry)
        }
        override suspend fun markSynced(uuids: Collection<String>) {
            dirty = dirty - uuids.toSet()
        }
        override suspend fun deleteLocal(uuids: Collection<String>) {
            deleted += uuids
            media = media - uuids.toSet()
        }
        override suspend fun avatarMeta() = avatar
        override suspend fun avatarFile(): File? =
            avatarBytes?.let { File(tmpDir, "avatarSrc").apply { writeBytes(it) } }
        override suspend fun applyAvatar(fromFile: File, meta: AvatarMeta) {
            appliedAvatar = meta
            avatarBytes = fromFile.readBytes()
            avatar = meta
        }
        override suspend fun applyBaby(b: SyncBaby) { appliedBaby = b; baby = b }
        override fun freeBytes() = 1L shl 40
    }

    private fun pipePair(): Pair<P2pConnection, P2pConnection> {
        val aIn = PipedInputStream(1 shl 16); val aOut = PipedOutputStream()
        val bIn = PipedInputStream(1 shl 16); val bOut = PipedOutputStream()
        aIn.connect(bOut); bIn.connect(aOut)
        return P2pConnection(aIn, aOut) to P2pConnection(bIn, bOut)
    }

    private class MemoryTrustStore(
        private val failWrites: Boolean = false
    ) : TrustedDeviceStore {
        private val devices = linkedMapOf<String, TrustedDevice>()

        override fun all(): List<TrustedDevice> =
            devices.values.sortedWith(compareByDescending<TrustedDevice> { it.lastSeenAt }.thenBy { it.deviceId })

        override fun find(deviceId: String): TrustedDevice? = devices[deviceId.trim().lowercase()]

        override fun isTrusted(deviceId: String): Boolean = find(deviceId) != null

        override fun trust(deviceId: String, displayName: String, now: Long): Boolean {
            if (failWrites) return false
            val id = deviceId.trim().lowercase()
            if (id.isBlank() || id == "unknown") return false
            val existing = devices[id]
            devices[id] = TrustedDevice(id, displayName, existing?.trustedAt ?: now, now)
            return true
        }

        override fun touch(deviceId: String, displayName: String, now: Long): Boolean {
            if (failWrites) return false
            val id = deviceId.trim().lowercase()
            val existing = devices[id] ?: return false
            devices[id] = existing.copy(displayName = displayName, lastSeenAt = now)
            return true
        }

        override fun remove(deviceId: String): Boolean {
            devices.remove(deviceId.trim().lowercase())
            return true
        }
    }

    private data class SessionOutcome(
        val initiator: P2pProgress,
        val responder: P2pProgress,
        val initiatorTrust: MemoryTrustStore,
        val responderTrust: MemoryTrustStore,
        val pairCodeRequestCount: Int,
        val wasTrusted: Boolean,
        val responderPairCode: String?
    )

    private fun runSession(
        initiatorStore: P2pLocalStore,
        responderStore: P2pLocalStore,
        actualCode: String? = null,
        resolver: suspend (List<SyncConflict>) -> Map<String, String> = { emptyMap() }
    ): Pair<P2pProgress, P2pProgress> {
        val outcome = runSessionDetailed(
            initiatorStore = initiatorStore,
            responderStore = responderStore,
            codeFor = { generated -> actualCode ?: generated },
            resolver = resolver
        )
        return outcome.initiator to outcome.responder
    }

    private fun runSessionDetailed(
        initiatorStore: P2pLocalStore,
        responderStore: P2pLocalStore,
        initiatorTrust: MemoryTrustStore = MemoryTrustStore(),
        responderTrust: MemoryTrustStore = MemoryTrustStore(),
        trustRequested: Boolean = true,
        codeFor: (String) -> String = { it },
        resolver: suspend (List<SyncConflict>) -> Map<String, String> = { emptyMap() }
    ): SessionOutcome = runBlocking {
        val (iConn, rConn) = pipePair()
        val iEngine = P2pSyncEngine(initiatorStore, initiatorTrust)
        val rEngine = P2pSyncEngine(responderStore, responderTrust)
        val generatedCode = CompletableDeferred<String>()
        var requestCount = 0
        var wasTrusted = false
        var responderPairCode: String? = null
        val rJob = async(Dispatchers.IO) {
            val hello = rEngine.readHello(rConn)
            rEngine.runResponder(
                conn = rConn,
                hello = hello,
                deviceName = "R-Device",
                deviceId = "r-id",
                trustRequested = trustRequested,
                onPairCode = {
                    responderPairCode = it
                    generatedCode.complete(it)
                },
                onAuthorized = {}
            )
        }
        val iResult = iEngine.runInitiator(
            conn = iConn,
            deviceName = "I-Device",
            deviceId = "i-id",
            requestPairCode = { request ->
                requestCount++
                wasTrusted = request.wasTrusted
                codeFor(generatedCode.await())
            },
            onAuthorized = {},
            resolveConflicts = resolver
        )
        val rResult = rJob.await()
        SessionOutcome(
            initiator = iResult,
            responder = rResult,
            initiatorTrust = initiatorTrust,
            responderTrust = responderTrust,
            pairCodeRequestCount = requestCount,
            wasTrusted = wasTrusted,
            responderPairCode = responderPairCode
        )
    }

    @Test
    fun `双向互传新增媒体`() {
        val iBytes = byteArrayOf(1, 2, 3)
        val rBytes = byteArrayOf(4, 5)
        val iStore = FakeStore(media = mapOf("onlyI" to entry("onlyI", hash = md5(iBytes))), files = mapOf("onlyI" to iBytes))
        val rStore = FakeStore(media = mapOf("onlyR" to entry("onlyR", hash = md5(rBytes))), files = mapOf("onlyR" to rBytes))
        val (iRes, rRes) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertEquals(listOf("onlyR"), iStore.applied)
        assertEquals(listOf("onlyI"), rStore.applied)
        assertEquals(1, (iRes as P2pProgress.Done).summary.downloaded)
        assertEquals(1, (rRes as P2pProgress.Done).summary.downloaded)
    }

    @Test
    fun `对方删除且本机干净则本机应用删除`() {
        val iStore = FakeStore(media = mapOf("x" to entry("x")))
        val rStore = FakeStore(deleteLog = mapOf("x" to 100L))
        val (iRes, _) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done)
        assertEquals(listOf("x"), iStore.deleted)
    }

    @Test
    fun `配对码错误双方失败`() {
        val (iRes, rRes) = runSession(FakeStore(), FakeStore(), actualCode = "999999")
        assertTrue(iRes is P2pProgress.Failed && rRes is P2pProgress.Failed)
    }

    @Test
    fun `内容冲突由发起方裁决保留对方`() {
        val iBytes = byteArrayOf(1)
        val rBytes = byteArrayOf(9, 9)
        val iStore = FakeStore(
            media = mapOf("c" to entry("c", hash = md5(iBytes), note = "i")),
            files = mapOf("c" to iBytes)
        )
        val rStore = FakeStore(
            media = mapOf("c" to entry("c", hash = md5(rBytes), note = "r")),
            files = mapOf("c" to rBytes)
        )
        val (iRes, rRes) = runSession(iStore, rStore) { conflicts ->
            assertEquals(1, conflicts.size)
            mapOf(conflicts[0].uuid to P2pProtocol.KEEP_PEER)
        }
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertTrue(iStore.applied.contains("c"))
        assertEquals(md5(rBytes), iStore.media["c"]?.contentHash)
        // R 保留自己的版本，无重复应用
        assertTrue(!rStore.applied.contains("c") || rStore.applied.count { it == "c" } == 1)
    }

    @Test
    fun `内容冲突由发起方裁决保留本机`() {
        val iBytes = byteArrayOf(1)
        val rBytes = byteArrayOf(9)
        val iStore = FakeStore(
            media = mapOf("c" to entry("c", hash = md5(iBytes))),
            files = mapOf("c" to iBytes)
        )
        val rStore = FakeStore(
            media = mapOf("c" to entry("c", hash = md5(rBytes))),
            files = mapOf("c" to rBytes)
        )
        val (iRes, rRes) = runSession(iStore, rStore) { conflicts ->
            mapOf(conflicts[0].uuid to P2pProtocol.KEEP_LOCAL)
        }
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertTrue(rStore.applied.contains("c"))
        assertEquals(md5(iBytes), rStore.media["c"]?.contentHash)
    }

    @Test
    fun `元数据LWW自动应用对方备注`() {
        val iStore = FakeStore(media = mapOf("m" to entry("m", updatedAt = 100L, hash = "same", note = "旧")))
        val rStore = FakeStore(media = mapOf("m" to entry("m", updatedAt = 200L, hash = "same", note = "新")))
        val (iRes, _) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done)
        // hash 相同、对方 updatedAt 新 → I 端应用元数据（applyMeta 或文件级覆盖均可，note 最终为"新"）
        assertEquals("新", iStore.media["m"]?.note)
    }

    @Test
    fun `宝宝信息LWW自动同步`() {
        val iBaby = SyncBaby("b", "小宝", 100L, null, 1L, 1L)
        val rBaby = SyncBaby("b", "小宝", 100L, null, 1L, updatedAt = 200L)
        val iStore = FakeStore(baby = iBaby)
        val rStore = FakeStore(baby = rBaby)
        val (iRes, rRes) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertEquals(200L, iStore.baby?.updatedAt)
        assertEquals(200L, rStore.baby?.updatedAt)
    }

    @Test
    fun `头像自动同步到对方`() {
        val avatarBytes = byteArrayOf(7, 7, 7)
        val iAvatar = AvatarMeta(md5(avatarBytes), "jpg", 100L, "SYNC_baby-avatar.jpg")
        val iStore = FakeStore(avatar = iAvatar, avatarBytes = avatarBytes)
        val rStore = FakeStore()
        val (iRes, rRes) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertTrue(rStore.appliedAvatar != null)
        assertTrue(rStore.avatarBytes?.contentEquals(avatarBytes) == true)
    }

    @Test
    fun `哈希校验失败跳过该文件不中断整体`() {
        val iStore = FakeStore()
        val rStore = FakeStore(
            media = mapOf("bad" to entry("bad", hash = "declared-hash")),
            files = mapOf("bad" to byteArrayOf(1, 2, 3))
        )
        val (iRes, _) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done)
        assertTrue(iStore.applied.isEmpty())
    }

    @Test
    fun `双会话删除复活回归`() {
        // 会话1：A 有新照片 y（dirty）推给 B
        val iStore = FakeStore(media = mapOf("y" to entry("y", hash = md5(byteArrayOf(1)))), files = mapOf("y" to byteArrayOf(1)), dirty = setOf("y"))
        val rStore = FakeStore()
        runSession(iStore, rStore)
        assertTrue(rStore.applied.contains("y"))
        assertTrue("推送后 A 的 dirty 应清除") { !iStore.dirty.contains("y") }
        // 会话2：B 删除 y，A 不再有陈旧 dirty → 不复活
        rStore.media = rStore.media - "y"
        rStore.files = rStore.files - "y"
        rStore.deleteLog = mapOf("y" to 999L)
        iStore.deleteLog = emptyMap()
        val (iRes, rRes) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertTrue("A 应应用删除而不复活") { !iStore.media.containsKey("y") }
        assertEquals(listOf("y"), iStore.deleted)
    }

    @Test
    fun `出生日期冲突保留本机`() {
        val iBaby = SyncBaby("b", "小宝", 100L, null, 1L, updatedAt = 10L)
        val rBaby = SyncBaby("b", "小宝", 86_400_000L, null, 1L, updatedAt = 20L)
        val iStore = FakeStore(baby = iBaby)
        val rStore = FakeStore(baby = rBaby)
        runSession(iStore, rStore) { cs -> mapOf(cs.first().uuid to P2pProtocol.KEEP_LOCAL) }
        assertEquals(100L, rStore.baby?.birthDate)
        assertEquals(100L, iStore.baby?.birthDate)
    }

    @Test
    fun `出生日期冲突保留对方`() {
        val iBaby = SyncBaby("b", "小宝", 100L, null, 1L, updatedAt = 10L)
        val rBaby = SyncBaby("b", "小宝", 86_400_000L, null, 1L, updatedAt = 20L)
        val iStore = FakeStore(baby = iBaby)
        val rStore = FakeStore(baby = rBaby)
        runSession(iStore, rStore) { cs -> mapOf(cs.first().uuid to P2pProtocol.KEEP_PEER) }
        assertEquals(86_400_000L, iStore.baby?.birthDate)
        assertEquals(86_400_000L, rStore.baby?.birthDate)
    }

    @Test
    fun `首次配对勾选信任后双方都保存对方`() {
        val outcome = runSessionDetailed(FakeStore(), FakeStore(), trustRequested = true)
        assertTrue(outcome.initiator is P2pProgress.Done && outcome.responder is P2pProgress.Done)
        assertEquals(1, outcome.pairCodeRequestCount)
        assertTrue(outcome.initiatorTrust.isTrusted("r-id"))
        assertTrue(outcome.responderTrust.isTrusted("i-id"))
    }

    @Test
    fun `首次配对不勾选信任双方都不保存`() {
        val outcome = runSessionDetailed(FakeStore(), FakeStore(), trustRequested = false)
        assertTrue(outcome.initiator is P2pProgress.Done && outcome.responder is P2pProgress.Done)
        assertEquals(1, outcome.pairCodeRequestCount)
        assertTrue(outcome.initiatorTrust.all().isEmpty())
        assertTrue(outcome.responderTrust.all().isEmpty())
    }

    @Test
    fun `已信任设备免配对码但仍完成同步`() {
        val iTrust = MemoryTrustStore().apply { trust("r-id", "R-Device", now = 1L) }
        val rTrust = MemoryTrustStore().apply { trust("i-id", "I-Device", now = 1L) }
        val outcome = runSessionDetailed(
            FakeStore(), FakeStore(), initiatorTrust = iTrust, responderTrust = rTrust
        )
        assertTrue(outcome.initiator is P2pProgress.Done && outcome.responder is P2pProgress.Done)
        assertEquals(0, outcome.pairCodeRequestCount)
        assertNull(outcome.responderPairCode)
        assertTrue(iTrust.isTrusted("r-id"))
        assertTrue(rTrust.isTrusted("i-id"))
    }

    @Test
    fun `撤销信任触发配对码并要求重新配对`() {
        val iTrust = MemoryTrustStore().apply { trust("r-id", "R-Device", now = 1L) }
        val rTrust = MemoryTrustStore()
        val outcome = runSessionDetailed(
            FakeStore(), FakeStore(), initiatorTrust = iTrust, responderTrust = rTrust,
            trustRequested = true
        )
        assertTrue(outcome.initiator is P2pProgress.Done && outcome.responder is P2pProgress.Done)
        assertEquals(1, outcome.pairCodeRequestCount)
        assertTrue(outcome.wasTrusted)
        assertTrue(iTrust.isTrusted("r-id"))
        assertTrue(rTrust.isTrusted("i-id"))
    }

    @Test
    fun `配对码错误双方失败且不写信任`() {
        val outcome = runSessionDetailed(
            FakeStore(), FakeStore(),
            trustRequested = true,
            codeFor = { generated -> if (generated == "999999") "000000" else "999999" }
        )
        assertTrue(outcome.initiator is P2pProgress.Failed && outcome.responder is P2pProgress.Failed)
        assertTrue(outcome.initiatorTrust.all().isEmpty())
        assertTrue(outcome.responderTrust.all().isEmpty())
    }

    @Test
    fun `信任写失败仍完成同步但不建立信任`() {
        val iTrust = MemoryTrustStore()
        val rTrust = MemoryTrustStore(failWrites = true)
        val outcome = runSessionDetailed(
            FakeStore(), FakeStore(), initiatorTrust = iTrust, responderTrust = rTrust,
            trustRequested = true
        )
        assertTrue(outcome.initiator is P2pProgress.Done && outcome.responder is P2pProgress.Done)
        assertTrue(iTrust.all().isEmpty())
        assertTrue(rTrust.all().isEmpty())
    }

    @Test
    fun `拒绝同步时发起方收到明确错误且不写信任`() = runBlocking {
        val (iConn, rConn) = pipePair()
        val iTrust = MemoryTrustStore()
        val rTrust = MemoryTrustStore()
        val iEngine = P2pSyncEngine(FakeStore(), iTrust)
        val rEngine = P2pSyncEngine(FakeStore(), rTrust)
        val rJob = async(Dispatchers.IO) {
            rEngine.readHello(rConn)
            rEngine.reject(rConn)
        }
        val iResult = iEngine.runInitiator(
            conn = iConn,
            deviceName = "I-Device",
            deviceId = "i-id",
            requestPairCode = { "123456" },
            onAuthorized = {},
            resolveConflicts = { emptyMap() }
        )
        rJob.await()
        assertTrue(iResult is P2pProgress.Failed)
        assertEquals("对方拒绝同步", (iResult as P2pProgress.Failed).message)
        assertTrue(iTrust.all().isEmpty())
        assertTrue(rTrust.all().isEmpty())
    }

    @Test
    fun `协议版本不一致时读 Hello 拒绝并回错误`() = runBlocking {
        val (peerConn, responderConn) = pipePair()
        val responderEngine = P2pSyncEngine(FakeStore(), MemoryTrustStore())
        val peerJob = async(Dispatchers.IO) {
            peerConn.sendText(
                P2pProtocol.encode(P2pMessage.Hello(P2P_PROTOCOL_VERSION - 1, "Old", "old-id"))
            )
            P2pProtocol.decode(peerConn.receiveText()!!)
        }
        var failure: Throwable? = null
        try {
            responderEngine.readHello(responderConn)
        } catch (e: Throwable) {
            failure = e
        }
        assertTrue(failure is P2pProtocolException)
        val reply = peerJob.await()
        assertTrue(reply is P2pMessage.Err && reply.code == P2pProtocol.ERR_VERSION)
    }
}
