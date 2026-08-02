package com.shiguang.baby.data.repository

import kotlin.test.Test
import kotlin.test.assertEquals

class MediaImportPerformanceTest {
    @Test
    fun scaleToMaxEdge_capsBothOrientationsWithoutUpscaling() {
        assertEquals(ThumbnailSize(640, 360), ThumbnailDimensions.scaleToMaxEdge(1920, 1080, 640))
        assertEquals(ThumbnailSize(360, 640), ThumbnailDimensions.scaleToMaxEdge(1080, 1920, 640))
        assertEquals(ThumbnailSize(320, 200), ThumbnailDimensions.scaleToMaxEdge(320, 200, 640))
    }

    @Test
    fun md5_isStableForIdenticalBytes() {
        assertEquals(ContentHasher.md5("baby".byteInputStream()), ContentHasher.md5("baby".byteInputStream()))
    }
}
