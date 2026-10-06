package com.shiguang.baby.domain.p2p

import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class P2pMergePlannerTest {

    private fun entry(uuid: String, updatedAt: Long = 1L, hash: String? = null, note: String = "") = SyncMediaEntry(
        uuid = uuid, mediaType = "PHOTO", takenAt = 1L, createdAt = 1L, updatedAt = updatedAt,
        mimeType = "image/jpeg", fileSize = 1L, note = note, file = "$uuid.jpg",
        contentHash = hash ?: "hash-$uuid"
    )

    private fun snapshot(
        media: Map<String, SyncMediaEntry> = emptyMap(),
        baby: SyncBaby? = null
    ) = LocalSyncSnapshot(baby, media, media.mapValues { "content://uri/${it.key}" })

    @Test
    fun `仅对方有的条目要拉取仅本机有的要推送`() {
        val me = snapshot(mapOf("mine" to entry("mine")))
        val peer = snapshot(mapOf("theirs" to entry("theirs")))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(), emptyMap(), emptyMap(), null, null)
        assertEquals(listOf("theirs"), plan.toPull.map { it.uuid })
        assertEquals(listOf("mine"), plan.toPush.map { it.uuid })
    }

    @Test
    fun `对方删除且本机干净则删除本地`() {
        val me = snapshot(mapOf("x" to entry("x")))
        val peer = snapshot()
        val plan = P2pMergePlanner.plan(me, peer, myDirtyUuids = emptySet(), peerDirtyUuids = emptySet(),
            myDeleteLog = emptyMap(), peerDeleteLog = mapOf("x" to 100L), myAvatar = null, peerAvatar = null)
        assertEquals(listOf("x"), plan.toDeleteLocal)
        assertTrue(plan.toPull.isEmpty() && plan.toPush.isEmpty())
    }

    @Test
    fun `对方删除但本机dirty则保留并推送`() {
        val me = snapshot(mapOf("x" to entry("x", updatedAt = 200L)))
        val peer = snapshot()
        val plan = P2pMergePlanner.plan(me, peer, myDirtyUuids = setOf("x"), peerDirtyUuids = emptySet(),
            myDeleteLog = emptyMap(), peerDeleteLog = mapOf("x" to 100L), myAvatar = null, peerAvatar = null)
        assertTrue(plan.toDeleteLocal.isEmpty())
        assertEquals(listOf("x"), plan.toPush.map { it.uuid })
    }

    @Test
    fun `本机删除且对方dirty则恢复拉取`() {
        val me = snapshot()
        val peer = snapshot(mapOf("x" to entry("x", updatedAt = 200L)))
        val plan = P2pMergePlanner.plan(me, peer, myDirtyUuids = emptySet(), peerDirtyUuids = setOf("x"),
            myDeleteLog = mapOf("x" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        assertEquals(listOf("x"), plan.toPull.map { it.uuid })
    }

    @Test
    fun `本机删除且对方也干净则不拉取`() {
        val me = snapshot()
        val peer = snapshot(mapOf("x" to entry("x")))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(),
            myDeleteLog = mapOf("x" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        assertTrue(plan.toPull.isEmpty())
    }

    @Test
    fun `内容哈希不同进冲突相同则元数据LWW`() {
        val me = snapshot(mapOf(
            "conflict" to entry("conflict", updatedAt = 1L, hash = "hA"),
            "meta" to entry("meta", updatedAt = 1L, hash = "same")
        ))
        val peer = snapshot(mapOf(
            "conflict" to entry("conflict", updatedAt = 2L, hash = "hB"),
            "meta" to entry("meta", updatedAt = 2L, hash = "same")
        ))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(), emptyMap(), emptyMap(), null, null)
        assertEquals(1, plan.conflicts.size)
        assertEquals("conflict", plan.conflicts[0].uuid)
        assertEquals(listOf("meta"), plan.metaApplyPeerWins.map { it.uuid })
    }

    @Test
    fun `出生日期不同进冲突`() {
        val me = snapshot(baby = SyncBaby("b", "小宝", 100L, null, 1L, 1L))
        val peer = snapshot(baby = SyncBaby("b", "小宝", 86_400_000L, null, 1L, 1L))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(), emptyMap(), emptyMap(), null, null)
        assertTrue(plan.conflicts.any { it.kind == com.shiguang.baby.domain.sync.ConflictKind.BABY_BIRTH_DATE })
    }

    @Test
    fun `头像哈希不同时新updatedAt胜`() {
        val mine = AvatarMeta("hA", ".jpg", 100L, "a.jpg")
        val theirs = AvatarMeta("hB", ".jpg", 200L, "b.jpg")
        val plan = P2pMergePlanner.plan(snapshot(), snapshot(), emptySet(), emptySet(), emptyMap(), emptyMap(), mine, theirs)
        assertTrue(plan.avatarPull && !plan.avatarPush)
        val reversed = P2pMergePlanner.plan(snapshot(), snapshot(), emptySet(), emptySet(), emptyMap(), emptyMap(), theirs, mine)
        assertTrue(reversed.avatarPush && !reversed.avatarPull)
    }

    @Test
    fun `头像哈希相同不动作`() {
        val plan = P2pMergePlanner.plan(snapshot(), snapshot(), emptySet(), emptySet(), emptyMap(), emptyMap(),
            AvatarMeta("h", ".jpg", 100L, "a.jpg"), AvatarMeta("h", ".jpg", 900L, "b.jpg"))
        assertTrue(!plan.avatarPull && !plan.avatarPush)
    }

    @Test
    fun `双向删除同一uuid双方都不拉不推`() {
        val me = snapshot()
        val peer = snapshot()
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(),
            myDeleteLog = mapOf("x" to 100L), peerDeleteLog = mapOf("x" to 200L), myAvatar = null, peerAvatar = null)
        assertTrue(plan.toPull.isEmpty() && plan.toPush.isEmpty() && plan.toDeleteLocal.isEmpty())
    }

    @Test
    fun `基础差量与恢复拉取合并不重复`() {
        // x：对方有我没有（基础拉取）；y：我删除、对方 dirty（恢复拉取）
        val me = snapshot()
        val peer = snapshot(mapOf("x" to entry("x"), "y" to entry("y", updatedAt = 300L)))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), peerDirtyUuids = setOf("y"),
            myDeleteLog = mapOf("y" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        assertEquals(listOf("x", "y"), plan.toPull.map { it.uuid }.sorted())
    }

    @Test
    fun `双视角计划互补`() {
        val meMedia = mapOf("a1" to entry("a1"), "x" to entry("x", hash = "hA"))
        val peerMedia = mapOf("b1" to entry("b1"), "x" to entry("x", hash = "hB"))
        val me = snapshot(meMedia)
        val peer = snapshot(peerMedia)
        val planA = P2pMergePlanner.plan(me, peer, myDirtyUuids = setOf("x"), peerDirtyUuids = emptySet(),
            myDeleteLog = mapOf("d1" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        val planB = P2pMergePlanner.plan(peer, me, myDirtyUuids = emptySet(), peerDirtyUuids = setOf("x"),
            myDeleteLog = emptyMap(), peerDeleteLog = mapOf("d1" to 100L), myAvatar = null, peerAvatar = null)
        assertEquals(planA.toPull.map { it.uuid }.sorted(), planB.toPush.map { it.uuid }.sorted())
        assertEquals(planA.toPush.map { it.uuid }.sorted(), planB.toPull.map { it.uuid }.sorted())
        assertEquals(planA.conflicts.map { it.uuid }.sorted(), planB.conflicts.map { it.uuid }.sorted())
    }

    @Test
    fun `双视角删除场景互补`() {
        // A 删了 dead；B 干净持有 dead → A 不拉、B 删本地
        val me = snapshot()
        val peer = snapshot(mapOf("dead" to entry("dead")))
        val planA = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(),
            myDeleteLog = mapOf("dead" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        val planB = P2pMergePlanner.plan(peer, me, emptySet(), emptySet(),
            myDeleteLog = emptyMap(), peerDeleteLog = mapOf("dead" to 100L), myAvatar = null, peerAvatar = null)
        assertTrue(planA.toPull.isEmpty())
        assertEquals(listOf("dead"), planB.toDeleteLocal)
    }

    @Test
    fun `命中删除日志的冲突条目被抑制`() {
        // 病态双态：A 既有 x 又在删除日志（如百度删除失败残留）；hash 不同本应冲突
        val me = snapshot(mapOf("x" to entry("x", hash = "hA")))
        val peer = snapshot(mapOf("x" to entry("x", hash = "hB")))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(),
            myDeleteLog = mapOf("x" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        assertTrue(plan.conflicts.isEmpty())
    }
}
