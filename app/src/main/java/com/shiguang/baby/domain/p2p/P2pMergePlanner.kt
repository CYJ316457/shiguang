package com.shiguang.baby.domain.p2p

import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.RemoteSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncMediaEntry
import com.shiguang.baby.domain.sync.SyncMerger

data class P2pMergePlan(
    val toPull: List<SyncMediaEntry> = emptyList(),
    val toPush: List<SyncMediaEntry> = emptyList(),
    val toDeleteLocal: List<String> = emptyList(),
    val metaApplyPeerWins: List<SyncMediaEntry> = emptyList(),
    val babyApplyPeer: SyncBaby? = null,
    val conflicts: List<SyncConflict> = emptyList(),
    val avatarPull: Boolean = false,
    val avatarPush: Boolean = false
)

/**
 * 局域网双端合并决策。基于同一份交换快照（我方/对方 LocalSyncSnapshot + 双方删除日志 + 双方 dirty 集合），
 * 两端各自调用本函数得到互补计划。
 */
object P2pMergePlanner {

    fun plan(
        me: LocalSyncSnapshot,
        peer: LocalSyncSnapshot,
        myDirtyUuids: Set<String>,
        peerDirtyUuids: Set<String>,
        myDeleteLog: Map<String, Long>,
        peerDeleteLog: Map<String, Long>,
        myAvatar: AvatarMeta?,
        peerAvatar: AvatarMeta?
    ): P2pMergePlan {
        val base = SyncMerger.merge(me, RemoteSyncSnapshot(manifest = null, baby = peer.baby, media = peer.media))
        // 基础差量需剔除被删除日志覆盖的 uuid：
        // 对方已删除且本机不脏 → 不推送（转为删除本地）；本机已删除且对方不脏 → 不拉取（维持删除）。
        val toPull = base.toDownload
            .filter { it.uuid !in myDeleteLog || it.uuid in peerDirtyUuids }
            .toMutableList()
        val toPush = base.toUpload
            .filter { it.uuid !in peerDeleteLog || it.uuid in myDirtyUuids }
            .toMutableList()
        val toDeleteLocal = mutableListOf<String>()

        // 对方删除 × 本地状态
        for (uuid in peerDeleteLog.keys) {
            val mine = me.media[uuid] ?: continue
            if (uuid in myDirtyUuids) {
                toPush += mine            // 本地有未同步修改：保留胜出，推送恢复对方
            } else {
                toDeleteLocal += uuid     // 本地干净：应用删除
            }
        }

        // 本机删除 × 对方状态（恢复拉取）
        for (uuid in myDeleteLog.keys) {
            val theirs = peer.media[uuid] ?: continue
            if (uuid in peerDirtyUuids) {
                toPull += theirs          // 对方有未同步修改：对方胜，恢复本地
            }
            // 对方非 dirty：对方端会自行删除，我不拉取
        }

        var avatarPull = false
        var avatarPush = false
        val sameAvatarHash = myAvatar?.contentHash != null && myAvatar.contentHash == peerAvatar?.contentHash
        if (!sameAvatarHash) {
            when {
                myAvatar == null && peerAvatar != null -> avatarPull = true
                myAvatar != null && peerAvatar == null -> avatarPush = true
                myAvatar != null && peerAvatar != null ->
                    if (peerAvatar.updatedAt > myAvatar.updatedAt) avatarPull = true else avatarPush = true
            }
        }

        return P2pMergePlan(
            toPull = toPull.distinctBy { it.uuid },
            toPush = toPush.distinctBy { it.uuid },
            toDeleteLocal = toDeleteLocal,
            metaApplyPeerWins = base.metaRemoteWins,
            babyApplyPeer = base.babyToApplyRemote,
            conflicts = base.conflicts,
            avatarPull = avatarPull,
            avatarPush = avatarPush
        )
    }
}
