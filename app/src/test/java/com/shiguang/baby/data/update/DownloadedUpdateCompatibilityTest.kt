package com.shiguang.baby.data.update

import com.shiguang.baby.domain.update.UpdatePolicy
import com.shiguang.baby.domain.update.UpdateRelease
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DownloadedUpdateCompatibilityTest {
    private val fetched = UpdateRelease(
        null, "v1.0.49", "1.0.49", 50, 26, "新说明", "2026-12-05T12:00:00Z",
        "https://github.com/CYJ316457/shiguang/releases/tag/v1.0.49", null,
        "shiguang-v1.0.49-release.apk",
        "https://github.com/CYJ316457/shiguang/releases/download/v1.0.49/shiguang-v1.0.49-release.apk",
        24_454_037, "a".repeat(64)
    )

    @Test
    fun `公开清单命中原 API 下载任务时复用旧文件身份和新说明`() {
        val previous = fetched.copy(releaseId = 470306745, assetId = 1234, notes = "旧说明")
        val reusable = UpdatePolicy.reuseDownloadedRelease(fetched, previous)
        assertEquals(previous.fileName, reusable?.fileName)
        assertEquals("新说明", reusable?.notes)
    }

    @Test
    fun `API 回退也能复用公开清单下载的任务`() {
        val api = fetched.copy(releaseId = 470306745, assetId = 1234)
        assertEquals(fetched.fileName, UpdatePolicy.reuseDownloadedRelease(api, fetched)?.fileName)
    }

    @Test
    fun `版本或摘要等身份信息不一致时不能复用已下载任务`() {
        val mismatches = listOf(
            fetched.copy(tag = "v1.0.48"),
            fetched.copy(versionName = "1.0.48"),
            fetched.copy(versionCode = 49),
            fetched.copy(minSdk = 27),
            fetched.copy(assetName = "other.apk"),
            fetched.copy(downloadUrl = "https://github.com/other.apk"),
            fetched.copy(size = 100),
            fetched.copy(sha256 = "b".repeat(64))
        )
        for (previous in mismatches) {
            assertNull(UpdatePolicy.reuseDownloadedRelease(fetched, previous), previous.toString())
        }
    }
}
