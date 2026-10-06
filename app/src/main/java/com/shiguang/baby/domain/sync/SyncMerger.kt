package com.shiguang.baby.domain.sync

import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale

object SyncMerger {

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    fun merge(local: LocalSyncSnapshot, remote: RemoteSyncSnapshot): MergePlan {
        val toUpload = mutableListOf<SyncMediaEntry>()
        val toDownload = mutableListOf<SyncMediaEntry>()
        val metaLocal = mutableListOf<SyncMediaEntry>()
        val metaRemote = mutableListOf<SyncMediaEntry>()
        val conflicts = mutableListOf<SyncConflict>()

        val allUuids = (local.media.keys + remote.media.keys).toSet()
        for (uuid in allUuids) {
            val l = local.media[uuid]
            val r = remote.media[uuid]
            when {
                l != null && r == null -> toUpload += l
                l == null && r != null -> toDownload += r
                l != null && r != null -> {
                    val sameHash = !l.contentHash.isNullOrBlank() &&
                        l.contentHash == r.contentHash
                    if (sameHash) {
                        when {
                            l.updatedAt > r.updatedAt -> metaLocal += l
                            r.updatedAt > l.updatedAt -> metaRemote += r
                        }
                    } else {
                        conflicts += SyncConflict(
                            kind = ConflictKind.MEDIA_CONTENT,
                            uuid = uuid,
                            title = l.note.ifBlank { "媒体 ${dateFmt.format(Date(l.takenAt))}" },
                            localSummary = mediaSummary(l),
                            remoteSummary = mediaSummary(r),
                            localMedia = l,
                            remoteMedia = r
                        )
                    }
                }
            }
        }

        var babyUpload: SyncBaby? = null
        var babyRemote: SyncBaby? = null
        val lb = local.baby
        val rb = remote.baby
        when {
            lb != null && rb == null -> babyUpload = lb
            lb == null && rb != null -> babyRemote = rb
            lb != null && rb != null -> {
                if (!sameDay(lb.birthDate, rb.birthDate)) {
                    conflicts += SyncConflict(
                        kind = ConflictKind.BABY_BIRTH_DATE,
                        uuid = lb.uuid.ifBlank { rb.uuid },
                        title = "宝宝出生日期冲突",
                        localSummary = "本地：${lb.name} · ${dateFmt.format(Date(lb.birthDate))}",
                        remoteSummary = "网盘：${rb.name} · ${dateFmt.format(Date(rb.birthDate))}",
                        localBaby = lb,
                        remoteBaby = rb
                    )
                } else if (lb.updatedAt >= rb.updatedAt) {
                    babyUpload = lb
                } else {
                    babyRemote = rb
                }
            }
        }

        return MergePlan(
            toUpload = toUpload,
            toDownload = toDownload,
            metaLocalWins = metaLocal,
            metaRemoteWins = metaRemote,
            babyToUpload = babyUpload,
            babyToApplyRemote = babyRemote,
            conflicts = conflicts
        )
    }

    fun canPublishMetadata(plan: MergePlan): Boolean = plan.conflicts.isEmpty()

    /** 出生日期只精确到日：同一日历日即使毫秒值不同也不算冲突。 */
    private fun sameDay(a: Long, b: Long): Boolean {
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(a).atZone(zone).toLocalDate() ==
            Instant.ofEpochMilli(b).atZone(zone).toLocalDate()
    }

    private fun mediaSummary(e: SyncMediaEntry): String {
        val note = e.note.take(40).ifBlank { "(无备注)" }
        val time = dateFmt.format(Date(e.takenAt))
        val hash = e.contentHash?.take(8) ?: "?"
        return "${e.mediaType} · $time · $note · hash=$hash · u=${e.updatedAt}"
    }
}
