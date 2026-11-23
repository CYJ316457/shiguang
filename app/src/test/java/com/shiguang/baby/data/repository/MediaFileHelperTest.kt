package com.shiguang.baby.data.repository

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MediaFileHelperTest {

    @Test
    fun getExtension_preservesCommonVideoContainers() {
        assertEquals(".mov", MediaFileHelper.getExtension("video/quicktime"))
        assertEquals(".mkv", MediaFileHelper.getExtension("video/x-matroska"))
        assertEquals(".ts", MediaFileHelper.getExtension("video/mp2t"))
    }

    @Test
    fun getExtension_neverStoresVideoAsJpeg() {
        assertEquals(".avi", MediaFileHelper.getExtension("video/x-msvideo", "family.avi"))
        assertEquals(".mp4", MediaFileHelper.getExtension("video/vnd.camera"))
    }

    @Test
    fun resolveMimeType_usesFilenameWhenProviderOmitsMime() {
        assertEquals(
            "video/quicktime",
            MediaFileHelper.resolveMimeType(
                reportedMime = "",
                displayName = "baby-first-step.mov",
                defaultMime = "image/jpeg"
            )
        )
        assertEquals(
            "video/x-matroska",
            MediaFileHelper.resolveMimeType(
                reportedMime = "video/x-matroska",
                displayName = "wrong.jpg",
                defaultMime = "image/jpeg"
            )
        )
        assertEquals(
            "video/quicktime",
            MediaFileHelper.resolveMimeType(
                reportedMime = "application/octet-stream",
                displayName = "baby-first-step.mov",
                defaultMime = "image/jpeg"
            )
        )
    }

    @Test
    fun parseExifDateTime_appliesOffsetInsteadOfFallingBackToGmt() {
        val wallClock = "2024:06:01 20:30:00"
        val expected = expectedMillis("2024-06-01T20:30:00", 8)

        // 修复前 TimeZone.getTimeZone("+08:00") 静默返回 GMT（偏移 0），
        // 20:30 会被当 UTC 解析，比真实时刻早 8 小时，东八区下午的照片因此跨到另一天。
        assertEquals(expected, MediaFileHelper.parseExifDateTime(wallClock, "+08:00"))
        assertEquals(expected, MediaFileHelper.parseExifDateTime(wallClock, "+0800"))
    }

    @Test
    fun parseExifDateTime_handlesNegativeOffset() {
        assertEquals(
            expectedMillis("2024-06-01T20:30:00", -5),
            MediaFileHelper.parseExifDateTime("2024:06:01 20:30:00", "-05:00")
        )
    }

    @Test
    fun parseExifDateTime_withoutOffsetStillParses() {
        // 无 OFFSET_TIME 时沿用设备默认时区（ExifInterface 既有语义），只要求可解析。
        assertNotNull(MediaFileHelper.parseExifDateTime("2024:06:01 20:30:00", null))
    }

    @Test
    fun parseExifDateTime_ignoresUnparsableOffsetAndTimestamp() {
        assertEquals(
            MediaFileHelper.parseExifDateTime("2024:06:01 20:30:00", null),
            MediaFileHelper.parseExifDateTime("2024:06:01 20:30:00", "not-a-zone")
        )
        assertNull(MediaFileHelper.parseExifDateTime("bogus", "+08:00"))
    }

    private fun expectedMillis(localDateTime: String, offsetHours: Int): Long =
        LocalDateTime.parse(localDateTime)
            .toInstant(ZoneOffset.ofHours(offsetHours))
            .toEpochMilli()
}
