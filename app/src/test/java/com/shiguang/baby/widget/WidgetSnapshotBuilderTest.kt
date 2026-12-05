package com.shiguang.baby.widget

import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class WidgetSnapshotBuilderTest {
    private val birthDate = 1_704_067_200_000L
    private val now = 1_735_689_600_000L

    private fun builder(baby: BabyInfo?, media: MediaItem?) =
        WidgetSnapshotBuilder(
            loadBabyInfo = { baby },
            loadLatestMedia = { media },
            nowMillis = { now }
        )

    @Test
    fun missingBabyReturnsUnconfigured() {
        val result = runBlocking { builder(null, null).build() }

        assertEquals(WidgetState.UNCONFIGURED, result.state)
        assertEquals("拾光", result.babyName)
        assertNull(result.latestMedia)
        assertNull(result.dayNumber)
    }

    @Test
    fun babyWithoutMediaReturnsNoMedia() {
        val baby = BabyInfo(
            name = "小满",
            birthDate = birthDate,
            avatarUri = "android.resource://com.shiguang.baby/drawable/avatar_preset_01"
        )

        val result = runBlocking { builder(baby, null).build() }

        assertEquals(WidgetState.NO_MEDIA, result.state)
        assertEquals("小满", result.babyName)
        assertEquals(baby.avatarUri, result.avatarUri)
        assertNull(result.latestMedia)
        assertEquals(367, result.dayNumber)
    }

    @Test
    fun mapsPhotoVideoAndAudioTypes() {
        fun item(type: MediaType) = MediaItem(
            id = 8,
            uri = "content://com.shiguang.baby.fileprovider/pictures/item",
            mediaType = type,
            takenAt = now,
            mimeType = "application/octet-stream"
        )

        val photo = runBlocking {
            builder(BabyInfo(birthDate = birthDate), item(MediaType.PHOTO)).build()
        }
        val video = runBlocking {
            builder(BabyInfo(birthDate = birthDate), item(MediaType.VIDEO)).build()
        }
        val audio = runBlocking {
            builder(BabyInfo(birthDate = birthDate), item(MediaType.AUDIO)).build()
        }

        assertEquals(MediaType.PHOTO, photo.latestMedia?.mediaType)
        assertEquals(MediaType.VIDEO, video.latestMedia?.mediaType)
        assertEquals(MediaType.AUDIO, audio.latestMedia?.mediaType)
    }

    @Test
    fun blankNameAndBirthdayUseStableFallbacks() {
        val result = runBlocking {
            builder(BabyInfo(name = "", birthDate = now, avatarUri = ""), null).build()
        }

        assertEquals("我的宝宝", result.babyName)
        assertEquals("出生日", result.relativeAge)
        assertNull(result.avatarUri)
        assertEquals(1, result.dayNumber)
    }

    @Test
    fun recentMediaKeepsCarouselSlidesNewestFirst() {
        val baby = BabyInfo(birthDate = birthDate)
        val older = MediaItem(
            id = 1,
            uri = "content://com.shiguang.baby.fileprovider/pictures/older",
            mediaType = MediaType.PHOTO,
            takenAt = now - 60_000,
            mimeType = "image/jpeg"
        )
        val newer = MediaItem(
            id = 2,
            uri = "content://com.shiguang.baby.fileprovider/pictures/newer",
            mediaType = MediaType.VIDEO,
            takenAt = now,
            mimeType = "video/mp4"
        )

        val result = runBlocking {
            WidgetSnapshotBuilder(
                loadBabyInfo = { baby },
                loadLatestMedia = { newer },
                loadRecentMedia = { listOf(newer, older) },
                nowMillis = { now }
            ).build()
        }

        assertEquals(listOf(newer.takenAt, older.takenAt), result.recentMedia.map { it.takenAt })
        assertEquals(
            listOf(MediaType.VIDEO, MediaType.PHOTO),
            result.recentMedia.map { it.mediaType }
        )
    }
}
