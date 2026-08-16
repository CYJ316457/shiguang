package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AVATAR_UUID
import com.shiguang.baby.domain.p2p.AvatarMeta
import org.json.JSONArray
import org.json.JSONObject

const val P2P_PROTOCOL_VERSION = 1

/**
 * 会话层消息模型。注意：各字段用位置参数构造，[t] 固定取默认值（消息类型名），
 * 放在最后以允许位置参数省略。
 */
sealed class P2pMessage {
    abstract val t: String

    data class Hello(
        val protocolVersion: Int,
        val deviceName: String,
        val deviceId: String,
        val pairCode: String,
        override val t: String = "Hello"
    ) : P2pMessage()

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
        override val t: String = "HelloAck"
    ) : P2pMessage()

    data class FileRequest(
        val uuids: List<String>,
        override val t: String = "FileRequest"
    ) : P2pMessage()

    data class FileMeta(
        val uuid: String,
        val fileName: String,
        val mimeType: String,
        val fileSize: Long,
        val contentHash: String?,
        override val t: String = "FileMeta"
    ) : P2pMessage()

    data class FileEnd(
        val uuid: String,
        val contentHash: String?,
        override val t: String = "FileEnd"
    ) : P2pMessage()

    /** kind: MEDIA_CONTENT / BABY_BIRTH_DATE；keep: KEEP_LOCAL（发起方本机版胜）/ KEEP_PEER（对方版胜）。 */
    data class ConflictChoice(
        val uuid: String,
        val kind: String,
        val keep: String,
        override val t: String = "ConflictChoice"
    ) : P2pMessage()

    data class Done(
        val uploaded: Int,
        val downloaded: Int,
        val deleted: Int,
        val conflictCount: Int,
        override val t: String = "Done"
    ) : P2pMessage()

    data class Cancel(
        val reason: String,
        override val t: String = "Cancel"
    ) : P2pMessage()

    data class Err(
        val code: Int,
        val message: String,
        override val t: String = "Err"
    ) : P2pMessage()
}

object P2pProtocol {
    const val KEEP_LOCAL = "LOCAL"
    const val KEEP_PEER = "PEER"
    const val ERR_VERSION = 1
    const val ERR_PAIR_CODE = 2

    fun encode(msg: P2pMessage): String {
        val o = JSONObject()
        o.put("t", msg.t)
        when (msg) {
            is P2pMessage.Hello -> {
                o.put("protocolVersion", msg.protocolVersion)
                o.put("deviceName", msg.deviceName)
                o.put("deviceId", msg.deviceId)
                o.put("pairCode", msg.pairCode)
            }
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
        val o = JSONObject(json)
        return when (val t = o.optString("t")) {
            "Hello" -> P2pMessage.Hello(
                protocolVersion = o.optInt("protocolVersion", 0),
                deviceName = o.optString("deviceName"),
                deviceId = o.optString("deviceId"),
                pairCode = o.optString("pairCode")
            )
            "HelloAck" -> P2pMessage.HelloAck(
                protocolVersion = o.optInt("protocolVersion", 0),
                deviceName = o.optString("deviceName"),
                deviceId = o.optString("deviceId"),
                babyJson = o.optString("babyJson", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" },
                mediaIndexJson = o.optString("mediaIndexJson", "{}"),
                deleteLogJson = o.optString("deleteLogJson", "{}"),
                dirtyUuids = o.optJSONArray("dirtyUuids")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList(),
                avatarMetaJson = o.optString("avatarMetaJson", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" },
                freeBytes = o.optLong("freeBytes", 0L)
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
                contentHash = o.optString("contentHash", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" }
            )
            "FileEnd" -> P2pMessage.FileEnd(
                uuid = o.optString("uuid"),
                contentHash = o.optString("contentHash", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" }
            )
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
            contentHash = o.optString("contentHash", null)
                .takeIf { !it.isNullOrBlank() && it != "null" },
            extension = o.optString("extension", ".jpg"),
            updatedAt = o.optLong("updatedAt"),
            fileName = o.optString("fileName", "SYNC_$AVATAR_UUID.jpg")
        )
    } catch (_: Exception) {
        null
    }
}
