package com.shiguang.baby.domain.update

object UpdatePolicy {
    private val versionPattern = Regex("^v?(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})$")
    private val hashPattern = Regex("^[a-fA-F0-9]{64}$")
    const val MAX_APK_BYTES = 1024L * 1024 * 1024

    fun normalizedVersion(value: String): String {
        val match = versionPattern.matchEntire(value)
            ?: throw UpdateException("发布版本格式不支持，请查看发布页")
        return match.groupValues.drop(1).joinToString(".")
    }

    fun sha256(value: String): String {
        if (!hashPattern.matches(value)) throw UpdateException("发布信息缺少有效的 SHA-256 校验值")
        return value.lowercase()
    }

    fun phase(release: UpdateRelease, installed: InstalledAppVersion, sdk: Int): UpdatePhase {
        val comparison = release.versionCode?.compareTo(installed.code) ?: compareVersions(
            release.versionName, installed.name
        )
        return when {
            comparison == 0 -> UpdatePhase.UP_TO_DATE
            comparison < 0 -> UpdatePhase.LOCAL_AHEAD
            release.minSdk != null && release.minSdk > sdk -> UpdatePhase.INCOMPATIBLE
            else -> UpdatePhase.AVAILABLE
        }
    }

    /** 查询来源变化不改变 APK 身份；仍需对实际文件重新执行完整校验。 */
    fun reuseDownloadedRelease(checked: UpdateRelease, downloaded: UpdateRelease): UpdateRelease? = checked.takeIf {
        it.tag == downloaded.tag && it.versionName == downloaded.versionName &&
            it.versionCode == downloaded.versionCode && it.minSdk == downloaded.minSdk &&
            it.assetName == downloaded.assetName && it.downloadUrl == downloaded.downloadUrl &&
            it.size == downloaded.size && it.sha256 == downloaded.sha256
    }?.copy(releaseId = downloaded.releaseId, assetId = downloaded.assetId)

    private fun compareVersions(remote: String, local: String): Int {
        val left = normalizedVersion(remote).split('.').map(String::toInt)
        val right = normalizedVersion(local).split('.').map(String::toInt)
        return left.zip(right).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a.compareTo(b) } ?: 0
    }
}
