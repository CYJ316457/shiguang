package com.shiguang.baby.data.sync

import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncManifest
import com.shiguang.baby.domain.sync.SyncMediaEntry
import com.shiguang.baby.domain.sync.SyncMediaIndex
import org.json.JSONArray
import org.json.JSONObject

object SyncPackageCodec {

    fun encodeManifest(m: SyncManifest): String {
        return JSONObject().apply {
            put("formatVersion", m.formatVersion)
            put("exportedAt", m.exportedAt)
            put("deviceId", m.deviceId)
            put("mediaCount", m.mediaCount)
            put("contentHash", m.contentHash)
            put("appVersion", m.appVersion)
        }.toString()
    }

    fun decodeManifest(json: String): SyncManifest {
        val o = JSONObject(json)
        return SyncManifest(
            formatVersion = o.optInt("formatVersion", 1),
            exportedAt = o.optLong("exportedAt"),
            deviceId = o.optString("deviceId", ""),
            mediaCount = o.optInt("mediaCount"),
            contentHash = o.optString("contentHash", null)
                .takeIf { !it.isNullOrBlank() && it != "null" },
            appVersion = o.optString("appVersion", "1.0")
        )
    }

    fun encodeBaby(b: SyncBaby): String {
        return JSONObject().apply {
            put("uuid", b.uuid)
            put("name", b.name)
            put("birthDate", b.birthDate)
            put("avatarFile", b.avatarFile)
            put("createdAt", b.createdAt)
            put("updatedAt", b.updatedAt)
        }.toString()
    }

    fun decodeBaby(json: String): SyncBaby {
        val o = JSONObject(json)
        return SyncBaby(
            uuid = o.getString("uuid"),
            name = o.optString("name", "我的宝宝"),
            birthDate = o.getLong("birthDate"),
            avatarFile = o.optString("avatarFile", null)
                .takeIf { !it.isNullOrBlank() && it != "null" },
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt")
        )
    }

    fun encodeMediaIndex(index: SyncMediaIndex): String {
        val arr = JSONArray()
        for (item in index.items) {
            arr.put(JSONObject().apply {
                put("uuid", item.uuid)
                put("mediaType", item.mediaType)
                put("takenAt", item.takenAt)
                put("createdAt", item.createdAt)
                put("updatedAt", item.updatedAt)
                put("mimeType", item.mimeType)
                put("fileSize", item.fileSize)
                if (item.durationMs != null) put("durationMs", item.durationMs)
                else put("durationMs", JSONObject.NULL)
                put("note", item.note)
                put("timeSource", item.timeSource)
                put("file", item.file)
                put("contentHash", item.contentHash)
                if (item.motionVideoOffset != null) put("motionVideoOffset", item.motionVideoOffset)
                else put("motionVideoOffset", JSONObject.NULL)
                if (item.motionVideoLength != null) put("motionVideoLength", item.motionVideoLength)
                else put("motionVideoLength", JSONObject.NULL)
            })
        }
        return JSONObject().apply {
            put("formatVersion", index.formatVersion)
            put("items", arr)
        }.toString()
    }

    fun decodeMediaIndex(json: String): SyncMediaIndex {
        val o = JSONObject(json)
        val arr = o.optJSONArray("items") ?: JSONArray()
        val items = mutableListOf<SyncMediaEntry>()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            val duration = if (e.isNull("durationMs")) null else e.optLong("durationMs")
            items += SyncMediaEntry(
                uuid = e.getString("uuid"),
                mediaType = e.optString("mediaType", "PHOTO"),
                takenAt = e.optLong("takenAt"),
                createdAt = e.optLong("createdAt"),
                updatedAt = e.optLong("updatedAt"),
                mimeType = e.optString("mimeType", "image/jpeg"),
                fileSize = e.optLong("fileSize"),
                durationMs = duration,
                note = e.optString("note", ""),
                timeSource = e.optString("timeSource", "NOW"),
                file = e.optString("file", ""),
                contentHash = e.optString("contentHash", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" },
                motionVideoOffset = if (e.has("motionVideoOffset") && !e.isNull("motionVideoOffset"))
                    e.optLong("motionVideoOffset") else null,
                motionVideoLength = if (e.has("motionVideoLength") && !e.isNull("motionVideoLength"))
                    e.optLong("motionVideoLength") else null
            )
        }
        return SyncMediaIndex(
            formatVersion = o.optInt("formatVersion", 1),
            items = items
        )
    }
}
