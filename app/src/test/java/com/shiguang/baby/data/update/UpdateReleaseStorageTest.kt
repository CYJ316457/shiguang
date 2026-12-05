package com.shiguang.baby.data.update

import com.shiguang.baby.domain.update.UpdateException
import com.shiguang.baby.domain.update.UpdateRelease
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateReleaseStorageTest {
    private val hash = "a".repeat(64)
    private val release = UpdateRelease(
        null, "v1.0.49", "1.0.49", 50, 26, "说明", "",
        "https://github.com/CYJ316457/shiguang/releases/tag/v1.0.49", null,
        "shiguang-v1.0.49-release.apk",
        "https://github.com/CYJ316457/shiguang/releases/download/v1.0.49/shiguang-v1.0.49-release.apk",
        24_454_037, hash
    )

    @Test
    fun `公开清单安装包用摘要命名且可安全清理`() {
        assertEquals("$hash.apk", release.fileName)
        assertTrue(updateFilePattern.matches(release.fileName))
        assertTrue(updateFilePattern.matches("${release.fileName}.part"))
    }

    @Test
    fun `旧 API 任务保留原安装包文件名`() {
        assertEquals("470306745-1234.apk", release.copy(releaseId = 470306745, assetId = 1234).fileName)
        assertTrue(updateFilePattern.matches("470306745-1234.apk"))
        assertTrue(updateFilePattern.matches("470306745-1234.apk.part"))
    }

    @Test
    fun `清理规则不匹配非更新文件`() {
        for (name in listOf("photo.jpg", "app.apk", "../$hash.apk", "$hash.apk.backup", "${"g".repeat(64)}.apk", "task.json")) {
            assertFalse(updateFilePattern.matches(name), name)
        }
    }

    @Test
    fun `无 GitHub 内部 ID 的清单任务可持久化恢复`() {
        val json = JSONObject(encodeRelease(release).toString())
        assertEquals(release, decodeRelease(json))
    }

    @Test
    fun `历史 API 任务可持久化恢复`() {
        val legacy = release.copy(releaseId = 470306745, assetId = 1234)
        assertEquals(legacy, decodeRelease(JSONObject(encodeRelease(legacy).toString())))
    }

    @Test
    fun `损坏的可选 ID 不能当作缺失跳过`() {
        for (value in listOf<Any>(-1, 0, "1234", 1.5)) {
            assertFailsWith<UpdateException> { decodeRelease(encodeRelease(release).put("releaseId", value)) }
        }
    }
}
