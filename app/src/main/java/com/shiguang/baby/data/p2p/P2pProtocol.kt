package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AVATAR_UUID
import com.shiguang.baby.domain.p2p.AvatarMeta
import org.json.JSONArray
import org.json.JSONObject

const val P2P_PROTOCOL_VERSION = 2

/**
 * 会话层消息模型。各字段可直接用位置参数构造；[t] 为派生 getter（消息类型名），
 * 不进 equals/hashCode/copy，杜绝 copy 篡改类型导致静默误路由。
 */
sealed class P2pMessage {
    abstract val t: String

    data class Hello(
        val protocolVersion: Int,
        val deviceName: String,
        val deviceId: String
    ) : P2pMessage() {
        override val t: String get() = "Hello"
    }

    /** 被连接方：本次未信任该设备，需要发起方提交配对码。 */
    data class PairCodeRequired(
        val protocolVersion: Int,
        val deviceName: String,
        val deviceId: String
    ) : P2pMessage() {
        override val t: String get() = "PairCodeRequired"
    }

    data class PairCodeProof(
        val pairCode: String
    ) : P2pMessage() {
        override val t: String get() = "PairCodeProof"
    }

    data class HelloAck(
        val protocolVersion: Int,
        val deviceName: String,
        val deviceId: String,
        val babyJson: String?,
        val mediaIndexJson: String,
        val deleteLogJson: String,
        val dirtyUuids: List<String>,
        val avatarMetaJson: String?,
        val freeBytes: Long,
        /** 仅被连接方的首份 HelloAck 有意义：已成功把发起方写入信任列表。 */
        val trustGranted: Boolean = false
    ) : P2pMessage() {
        override val t: String get() = "HelloAck"
    }

    data class FileRequest(
        val uuids: List<String>
    ) : P2pMessage() {
        override val t: String get() = "FileRequest"
    }

    data class FileMeta(
        val uuid: String,
        val fileName: String,
        val mimeType: String,
        val fileSize: Long,
        val contentHash: String?
    ) : P2pMessage() {
        override val t: String get() = "FileMeta"
    }

    data class FileEnd(
        val uuid: String,
        val contentHash: String?
    ) : P2pMessage() {
        override val t: String get() = "FileEnd"
    }

    /** 发起方主动推送文件前的元数据（携带完整 SyncMediaEntry JSON，接收方据此落地入库）。 */
    data class FilePush(
        val entryJson: String
    ) : P2pMessage() {
        override val t: String get() = "FilePush"
    }

    /** 发起方把宝宝信息传给响应方（LWW 胜出或冲突裁决后）。 */
    data class BabyUpdate(
        val babyJson: String
    ) : P2pMessage() {
        override val t: String get() = "BabyUpdate"
    }

    /** kind: MEDIA_CONTENT / BABY_BIRTH_DATE；keep: KEEP_LOCAL（发起方本机版胜）/ KEEP_PEER（对方版胜）。 */
    data class ConflictChoice(
        val uuid: String,
        val kind: String,
        val keep: String
    ) : P2pMessage() {
        override val t: String get() = "ConflictChoice"
    }

    data class Done(
        val uploaded: Int,
        val downloaded: Int,
        val deleted: Int,
        val conflictCount: Int
    ) : P2pMessage() {
        override val t: String get() = "Done"
    }

    data class Cancel(
        val reason: String
    ) : P2pMessage() {
        override val t: String get() = "Cancel"
    }

    data class Err(
        val code: Int,
        val message: String
    ) : P2pMessage() {
        override val t: String get() = "Err"
    }
}

object P2pProtocol {
    const val KEEP_LOCAL = "LOCAL"
    const val KEEP_PEER = "PEER"
    const val ERR_VERSION = 1
    const val ERR_PAIR_CODE = 2
    const val ERR_REJECTED = 3
    const val ERR_PROTOCOL = 4

    fun encode(msg: P2pMessage): String {
        val o = JSONObject()
        o.put("t", msg.t)
        when (msg) {
            is P2pMessage.Hello -> {
                o.put("protocolVersion", msg.protocolVersion)
                o.put("deviceName", msg.deviceName)
                o.put("deviceId", msg.deviceId)
            }
            is P2pMessage.PairCodeRequired -> {
                o.put("protocolVersion", msg.protocolVersion)
                o.put("deviceName", msg.deviceName)
                o.put("deviceId", msg.deviceId)
            }
            is P2pMessage.PairCodeProof -> o.put("pairCode", msg.pairCode)
            is P2pMessage.HelloAck -> {
                o.put("protocolVersion", msg.protocolVersion)
                o.put("deviceName", msg.deviceName)
                o.put("deviceId", msg.deviceId)
                o.put("babyJson", msg.babyJson ?: JSONObject.NULL)
                o.put("mediaIndexJson", msg.mediaIndexJson)
                o.put("deleteLogJson", msg.deleteLogJson)
                o.put("dirtyUuids", JSONArray(msg.dirtyUuids))
                o.put("avatarMetaJson", msg.avatarMetaJson ?: JSONObject.NULL)
                o.put("freeBytes", msg.freeBytes)
                o.put("trustGranted", msg.trustGranted)
            }
            is P2pMessage.FileRequest -> o.put("uuids", JSONArray(msg.uuids))
            is P2pMessage.FileMeta -> {
                o.put("uuid", msg.uuid)
                o.put("fileName", msg.fileName)
                o.put("mimeType", msg.mimeType)
                o.put("fileSize", msg.fileSize)
                o.put("contentHash", msg.contentHash ?: JSONObject.NULL)
            }
            is P2pMessage.FileEnd -> {
                o.put("uuid", msg.uuid)
                o.put("contentHash", msg.contentHash ?: JSONObject.NULL)
            }
            is P2pMessage.FilePush -> o.put("entryJson", msg.entryJson)
            is P2pMessage.BabyUpdate -> o.put("babyJson", msg.babyJson)
            is P2pMessage.ConflictChoice -> {
                o.put("uuid", msg.uuid)
                o.put("kind", msg.kind)
                o.put("keep", msg.keep)
            }
            is P2pMessage.Done -> {
                o.put("uploaded", msg.uploaded)
                o.put("downloaded", msg.downloaded)
                o.put("deleted", msg.deleted)
                o.put("conflictCount", msg.conflictCount)
            }
            is P2pMessage.Cancel -> o.put("reason", msg.reason)
            is P2pMessage.Err -> {
                o.put("code", msg.code)
                o.put("message", msg.message)
            }
        }
        return o.toString()
    }

    fun decode(json: String): P2pMessage {
        val o = try {
            JSONObject(json)
        } catch (e: org.json.JSONException) {
            throw P2pProtocolException("消息不是合法 JSON: ${e.message}")
        }
        return when (val t = o.optString("t")) {
            "Hello" -> P2pMessage.Hello(
                protocolVersion = o.optInt("protocolVersion", 0),
                deviceName = o.optString("deviceName"),
                deviceId = o.optString("deviceId")
            )
            "PairCodeRequired" -> P2pMessage.PairCodeRequired(
                protocolVersion = o.optInt("protocolVersion", 0),
                deviceName = o.optString("deviceName"),
                deviceId = o.optString("deviceId")
            )
            "PairCodeProof" -> P2pMessage.PairCodeProof(pairCode = o.optString("pairCode"))
            "HelloAck" -> P2pMessage.HelloAck(
                protocolVersion = o.optInt("protocolVersion", 0),
                deviceName = o.optString("deviceName"),
                deviceId = o.optString("deviceId"),
                babyJson = o.optStringOrNull("babyJson"),
                mediaIndexJson = o.optString("mediaIndexJson", "{}"),
                deleteLogJson = o.optString("deleteLogJson", "{}"),
                dirtyUuids = o.optJSONArray("dirtyUuids")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList(),
                avatarMetaJson = o.optStringOrNull("avatarMetaJson"),
                freeBytes = o.optLong("freeBytes", 0L),
                trustGranted = o.optBoolean("trustGranted", false)
            )
            "FileRequest" -> P2pMessage.FileRequest(
                uuids = o.optJSONArray("uuids")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList()
            )
            "FileMeta" -> P2pMessage.FileMeta(
                uuid = o.optString("uuid"),
                fileName = o.optString("fileName"),
                mimeType = o.optString("mimeType"),
                fileSize = o.optLong("fileSize"),
                contentHash = o.optStringOrNull("contentHash")
            )
            "FileEnd" -> P2pMessage.FileEnd(
                uuid = o.optString("uuid"),
                contentHash = o.optStringOrNull("contentHash")
            )
            "FilePush" -> P2pMessage.FilePush(entryJson = o.optString("entryJson"))
            "BabyUpdate" -> P2pMessage.BabyUpdate(babyJson = o.optString("babyJson"))
            "ConflictChoice" -> P2pMessage.ConflictChoice(
                uuid = o.optString("uuid"),
                kind = o.optString("kind"),
                keep = o.optString("keep")
            )
            "Done" -> P2pMessage.Done(
                uploaded = o.optInt("uploaded"),
                downloaded = o.optInt("downloaded"),
                deleted = o.optInt("deleted"),
                conflictCount = o.optInt("conflictCount")
            )
            "Cancel" -> P2pMessage.Cancel(reason = o.optString("reason"))
            "Err" -> P2pMessage.Err(code = o.optInt("code"), message = o.optString("message"))
            else -> throw P2pProtocolException("未知消息类型: $t")
        }
    }

    fun encodeAvatarMeta(m: AvatarMeta?): String? = m?.let {
        JSONObject().apply {
            put("contentHash", it.contentHash ?: JSONObject.NULL)
            put("extension", it.extension)
            put("updatedAt", it.updatedAt)
            put("fileName", it.fileName)
        }.toString()
    }

    fun decodeAvatarMeta(json: String?): AvatarMeta? = if (json.isNullOrBlank()) null else try {
        val o = JSONObject(json)
        AvatarMeta(
            contentHash = o.optStringOrNull("contentHash"),
            extension = o.optString("extension", ".jpg"),
            updatedAt = o.optLong("updatedAt"),
            fileName = o.optString("fileName", "SYNC_$AVATAR_UUID.jpg")
        )
    } catch (_: Exception) {
        null
    }
}

/** 键缺失、值为 JSON null、空白或字面量 "null" 时返回 null。 */
private fun JSONObject.optStringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }
