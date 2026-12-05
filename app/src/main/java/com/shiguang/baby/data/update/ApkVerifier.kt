package com.shiguang.baby.data.update

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.shiguang.baby.domain.update.InstalledAppVersion
import com.shiguang.baby.domain.update.UpdateException
import com.shiguang.baby.domain.update.UpdateRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

internal class ApkVerifier(context: Context) {
    private val packageManager = context.packageManager
    private val packageName = context.packageName

    fun installed(): InstalledAppVersion = currentInfo().let { InstalledAppVersion(it.versionName.orEmpty(), it.code()) }

    suspend fun verify(file: File, release: UpdateRelease, checkHash: Boolean = true): Unit = withContext(Dispatchers.IO) {
        if (!file.isFile || file.length() != release.size) throw UpdateException("安装包不存在或不完整，请重新下载")
        if (checkHash) {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            if (digest.digest().hex() != release.sha256) throw UpdateException("安装包校验失败，请重新下载")
        }
        coroutineContext.ensureActive()
        val archive = archiveInfo(file) ?: throw UpdateException("无法识别安装包，请重新下载")
        val current = currentInfo()
        if (archive.packageName != packageName) throw UpdateException("安装包不属于拾光，已停止安装")
        if (archive.code() <= current.code()) throw UpdateException("安装包版本不高于当前版本，请重新检查更新")
        if (release.versionCode != null && archive.code() != release.versionCode) throw UpdateException("安装包版本码与发布清单不一致")
        if (archive.versionName != release.versionName) throw UpdateException("安装包版本与发布信息不一致")
        val application = archive.applicationInfo ?: throw UpdateException("安装包缺少应用信息")
        if (application.minSdkVersion > Build.VERSION.SDK_INT) throw UpdateException("此版本需要更高版本的 Android 系统")
        if (release.minSdk != null && application.minSdkVersion != release.minSdk) throw UpdateException("安装包最低系统版本与清单不一致")
        if (application.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) throw UpdateException("发布包为调试版本，已停止安装")
        val signers = archive.signers()
        if (signers.isEmpty() || signers != current.signers()) {
            throw UpdateException("当前安装版本与正式版签名不同，无法覆盖升级。请保留现有应用和数据。")
        }
    }

    @Suppress("DEPRECATION")
    private fun currentInfo(): PackageInfo = if (Build.VERSION.SDK_INT >= 33) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
    } else packageManager.getPackageInfo(packageName, signingFlags())

    @Suppress("DEPRECATION")
    private fun archiveInfo(file: File): PackageInfo? = if (Build.VERSION.SDK_INT >= 33) {
        packageManager.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
    } else packageManager.getPackageArchiveInfo(file.absolutePath, signingFlags())

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun PackageInfo.code(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun PackageInfo.signers(): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
        return signatures.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }.toSet()
    }
}
