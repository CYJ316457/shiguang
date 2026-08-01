package com.shiguang.baby.data.repository

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
