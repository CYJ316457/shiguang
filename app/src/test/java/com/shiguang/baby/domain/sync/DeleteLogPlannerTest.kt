package com.shiguang.baby.domain.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeleteLogPlannerTest {

    private fun entry(uuid: String, file: String = "$uuid.jpg") = SyncMediaEntry(
        uuid = uuid, mediaType = "PHOTO", takenAt = 1L, createdAt = 1L, updatedAt = 1L,
        mimeType = "image/jpeg", fileSize = 1L, file = file, contentHash = "h-$uuid"
    )

    @Test
    fun `远端仍存在的条目要删远端`() {
        val remote = mapOf("a" to entry("a"), "b" to entry("b"))
        val plan = DeleteLogPlanner.plan(mapOf("a" to 1L), remote, emptyMap())
        assertEquals(listOf("a"), plan.toDeleteRemote.map { it.uuid })
        assertTrue(plan.toClearLog.isEmpty())
    }

    @Test
    fun `远端没有且本地也没有的条目清除日志`() {
        val plan = DeleteLogPlanner.plan(mapOf("gone" to 1L), emptyMap(), emptyMap())
        assertTrue(plan.toDeleteRemote.isEmpty())
        assertEquals(listOf("gone"), plan.toClearLog)
    }

    @Test
    fun `本地已恢复的条目清除日志（删除意图被覆盖）`() {
        val local = mapOf("restored" to entry("restored"))
        val plan = DeleteLogPlanner.plan(mapOf("restored" to 1L), emptyMap(), local)
        assertEquals(listOf("restored"), plan.toClearLog)
    }

    @Test
    fun `远端与本地都有的条目仍删远端`() {
        val remote = mapOf("x" to entry("x"))
        val local = mapOf("x" to entry("x"))
        val plan = DeleteLogPlanner.plan(mapOf("x" to 1L), remote, local)
        assertEquals(listOf("x"), plan.toDeleteRemote.map { it.uuid })
        assertTrue(plan.toClearLog.isEmpty())
    }

    @Test
    fun `空日志返回空计划`() {
        val plan = DeleteLogPlanner.plan(emptyMap(), mapOf("a" to entry("a")), emptyMap())
        assertTrue(plan.toDeleteRemote.isEmpty() && plan.toClearLog.isEmpty())
    }

    // ---------- planExpired：墓碑过期清理 ----------

    @Test
    fun `过期且远端已无该条目才清理墓碑`() {
        val expired = DeleteLogPlanner.planExpired(
            deleteLog = mapOf("gone" to 1L),
            cutoff = 100L,
            remotePresent = { false },
            localUuids = emptySet()
        )
        assertEquals(listOf("gone"), expired)
    }

    @Test
    fun `过期但远端仍有该条目时保留墓碑防止复活`() {
        val expired = DeleteLogPlanner.planExpired(
            deleteLog = mapOf("still-there" to 1L),
            cutoff = 100L,
            remotePresent = { true },
            localUuids = emptySet()
        )
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `远端状态未知时保留墓碑`() {
        val expired = DeleteLogPlanner.planExpired(
            deleteLog = mapOf("unknown" to 1L),
            cutoff = 100L,
            remotePresent = { null },
            localUuids = emptySet()
        )
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `未过期的墓碑一律保留`() {
        val expired = DeleteLogPlanner.planExpired(
            deleteLog = mapOf("fresh" to 500L),
            cutoff = 100L,
            remotePresent = { false },
            localUuids = emptySet()
        )
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `本地已恢复同名条目时清理墓碑`() {
        val expired = DeleteLogPlanner.planExpired(
            deleteLog = mapOf("restored" to 1L),
            cutoff = 100L,
            remotePresent = { true },
            localUuids = setOf("restored")
        )
        assertEquals(listOf("restored"), expired)
    }
}
