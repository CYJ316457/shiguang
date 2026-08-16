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
 *
 * 头像 updatedAt 平局（双端 hash 不同且 updatedAt 相等）时双端均得 push=true、不拉取，
 * 静默保持现状，直到任一端更新打破平局。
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
        // 基础差量剔除被删除日志覆盖的 uuid（"恢复推送/拉取"也由这两条 filter 承接）：
        // 对方已删除且本机不脏 → 不推送（转为删除本地）；本机已删除且对方不脏 → 不拉取（维持删除）。
        val toPull = base.toDownload.filter { it.uuid !in myDeleteLog || it.uuid in peerDirtyUuids }
        val toPush = base.toUpload.filter { it.uuid !in peerDeleteLog || it.uuid in myDirtyUuids }

        // 对方删除 × 本地仍持有且不脏 → 删除本地；本机 dirty 时由上面 filter 保留推送恢复对方
        val toDeleteLocal = peerDeleteLog.keys.filter { it in me.media && it !in myDirtyUuids }

        // 删除意图优先：命中任一删除日志的条目不做冲突/元数据裁决，交由删除传播路径收敛
        val deletedUuids = myDeleteLog.keys + peerDeleteLog.keys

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
            toPull = toPull,
            toPush = toPush,
            toDeleteLocal = toDeleteLocal,
            metaApplyPeerWins = base.metaRemoteWins.filterNot { it.uuid in deletedUuids },
            babyApplyPeer = base.babyToApplyRemote,
            conflicts = base.conflicts.filterNot { it.uuid in deletedUuids },
            avatarPull = avatarPull,
            avatarPush = avatarPush
        )
    }
}
