package com.shiguang.baby.data.repository

import com.shiguang.baby.data.repository.MediaImportDeduplicator.Decision
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class MediaImportDeduplicatorTest {

    @Test
    fun `null hash imports without db lookup`() = runBlocking {
        val deduplicator = MediaImportDeduplicator()
        var dbCalls = 0
        val decision = deduplicator.decide(null) { dbCalls++; false }
        assertEquals(Decision.IMPORT, decision)
        assertEquals(0, dbCalls)
    }

    @Test
    fun `blank hash imports without db lookup`() = runBlocking {
        val deduplicator = MediaImportDeduplicator()
        var dbCalls = 0
        val decision = deduplicator.decide("") { dbCalls++; false }
        assertEquals(Decision.IMPORT, decision)
        assertEquals(0, dbCalls)
    }

    @Test
    fun `new hash imports and is recorded`() = runBlocking {
        val deduplicator = MediaImportDeduplicator()
        val decision = deduplicator.decide("hash-a") { false }
        assertEquals(Decision.IMPORT, decision)
    }

    @Test
    fun `hash existing in db is skipped`() = runBlocking {
        val deduplicator = MediaImportDeduplicator()
        val decision = deduplicator.decide("hash-a") { it == "hash-a" }
        assertEquals(Decision.SKIP_DUPLICATE, decision)
    }

    @Test
    fun `same hash twice within one batch is skipped on second`() = runBlocking {
        val deduplicator = MediaImportDeduplicator()
        var dbCalls = 0
        val first = deduplicator.decide("hash-a") { dbCalls++; false }
        val second = deduplicator.decide("hash-a") { dbCalls++; false }
        assertEquals(Decision.IMPORT, first)
        assertEquals(Decision.SKIP_DUPLICATE, second)
        assertEquals(1, dbCalls)
    }

    @Test
    fun `hash skipped via db stays skipped for the rest of the batch`() = runBlocking {
        val deduplicator = MediaImportDeduplicator()
        var dbCalls = 0
        val first = deduplicator.decide("hash-a") { dbCalls++; true }
        val second = deduplicator.decide("hash-a") { dbCalls++; false }
        assertEquals(Decision.SKIP_DUPLICATE, first)
        assertEquals(Decision.SKIP_DUPLICATE, second)
        assertEquals(1, dbCalls)
    }

    @Test
    fun `different hashes are independent`() = runBlocking {
        val deduplicator = MediaImportDeduplicator()
        val first = deduplicator.decide("hash-a") { false }
        val second = deduplicator.decide("hash-b") { false }
        assertEquals(Decision.IMPORT, first)
        assertEquals(Decision.IMPORT, second)
    }
}
