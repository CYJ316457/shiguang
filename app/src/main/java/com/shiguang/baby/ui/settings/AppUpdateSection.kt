package com.shiguang.baby.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shiguang.baby.BuildConfig
import com.shiguang.baby.data.update.UpdateSource
import com.shiguang.baby.domain.update.AppUpdateState
import com.shiguang.baby.domain.update.UpdatePhase
import com.shiguang.baby.ui.components.MotionProgressIndicator
import com.shiguang.baby.util.ApkInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

@Composable
fun AppUpdateSection(
    settingsViewModel: SettingsViewModel,
    isImporting: () -> Boolean,
    viewModel: AppUpdateViewModel = viewModel(factory = AppUpdateViewModel.Factory())
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val latestImporting by rememberUpdatedState(isImporting)
    var expanded by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmSave by rememberSaveable { mutableStateOf(false) }
    var permissionPrompt by rememberSaveable { mutableStateOf(false) }
    var requestingInstall by remember { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permissionPrompt = false
        notice = if (context.packageManager.canRequestPackageInstalls()) {
            "已允许安装应用，请点击安装更新"
        } else "尚未获得安装授权，可稍后继续"
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // 系统安装成功可能结束旧进程；仍然返回旧进程时也核对本地真实版本。
                if (viewModel.state.value.phase == UpdatePhase.READY) viewModel.coordinator.restore()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openReleasePage() {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UpdateSource.RELEASES_PAGE)))
        } catch (_: ActivityNotFoundException) {
            error = "未找到可以打开发布页的浏览器"
        } catch (_: SecurityException) {
            error = "系统暂不允许打开浏览器"
        }
    }

    fun install(saveFirst: Boolean = false) {
        if (requestingInstall || state.phase != UpdatePhase.READY) return
        val settings = settingsViewModel.uiState.value
        if (settings.showConfirmDialog) {
            error = "请先确认或取消出生日期修改"
            return
        }
        viewModel.installationBlockedReason(latestImporting())?.let { error = it; return }
        if (settings.isDirty && !saveFirst) {
            confirmSave = true
            return
        }
        requestingInstall = true
        scope.launch {
            try {
                if (saveFirst) settingsViewModel.saveForUpdate()
                if (settingsViewModel.uiState.value.isDirty) {
                    error = "宝宝信息仍有未保存的修改，请保存后再安装"
                    return@launch
                }
                if (!context.packageManager.canRequestPackageInstalls()) {
                    permissionPrompt = true
                    return@launch
                }
                val apk = viewModel.coordinator.prepareInstall() ?: return@launch
                viewModel.installationBlockedReason(latestImporting())?.let { error = it; return@launch }
                if (settingsViewModel.uiState.value.isDirty) {
                    error = "宝宝信息有新的修改，请保存后再安装"
                    return@launch
                }
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                val activity = ApkInstaller.activity(context)
                if (activity == null || activity.isFinishing || activity.isDestroyed) {
                    error = "请返回设置页后重新点击安装"
                    return@launch
                }
                activity.startActivity(ApkInstaller.installIntent(context, apk))
                notice = "已交给系统安装；若取消，可再次点击安装更新"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ActivityNotFoundException) {
                error = "未找到系统安装器，可前往发布页手动安装"
            } catch (_: SecurityException) {
                error = "系统阻止了安装，请检查安装来源授权"
            } catch (_: Exception) {
                error = "保存信息或启动安装失败，请重试"
            } finally {
                requestingInstall = false
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = {
                notice = null
                expanded = true
                if (state.phase in setOf(UpdatePhase.IDLE, UpdatePhase.UP_TO_DATE, UpdatePhase.LOCAL_AHEAD, UpdatePhase.INCOMPATIBLE)) {
                    viewModel.coordinator.check()
                }
            },
            enabled = state.phase != UpdatePhase.RESTORING,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) { Text(state.buttonLabel()) }
        if (state.phase != UpdatePhase.IDLE) {
            Text(state.description(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.checkedAt?.let {
                Text("最近检查：${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (expanded) {
        AlertDialog(
            onDismissRequest = { if (!requestingInstall) expanded = false },
            title = { Text(if (state.release != null) "拾光 v${state.release!!.versionName}" else "检查更新") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("当前版本：v${BuildConfig.VERSION_NAME}")
                    Text(state.description())
                    notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    if (state.phase in setOf(UpdatePhase.CHECKING, UpdatePhase.RESTORING, UpdatePhase.VERIFYING)) {
                        MotionProgressIndicator(0, 0, Modifier.fillMaxWidth(), stageKey = state.phase)
                    }
                    if (state.phase == UpdatePhase.DOWNLOADING) {
                        val total = state.release?.size ?: 0L
                        val fraction = if (total > 0) (state.downloadedBytes.toDouble() / total).coerceIn(0.0, 1.0) else 0.0
                        MotionProgressIndicator((fraction * 10000).toInt(), if (total > 0) 10000 else 0, Modifier.fillMaxWidth(), stageKey = state.phase)
                        Text("${(fraction * 100).toInt()}% · ${sizeText(state.downloadedBytes)} / ${sizeText(total)}")
                    }
                    state.release?.let { release ->
                        Text("安装包：${sizeText(release.size)}")
                        runCatching { Date.from(Instant.parse(release.publishedAt)) }.getOrNull()?.let {
                            Text("发布日期：${DateFormat.getDateInstance().format(it)}")
                        }
                        if (state.phase == UpdatePhase.AVAILABLE) Text("下载可能使用移动数据。应用关闭后如下载中断，可重新下载。")
                        if (state.phase == UpdatePhase.INCOMPATIBLE) Text("此版本最低需要 Android API ${release.minSdk}")
                        Text("更新说明", style = MaterialTheme.typography.titleSmall)
                        Text(release.notes.ifBlank { "此版本未提供更新说明" })
                    }
                    TextButton(onClick = ::openReleasePage) { Text("查看发布页") }
                    if (state.phase in setOf(UpdatePhase.AVAILABLE, UpdatePhase.READY, UpdatePhase.FAILED)) {
                        TextButton(onClick = { notice = null; viewModel.coordinator.check() }, enabled = !requestingInstall) { Text("重新检查更新") }
                    }
                }
            },
            confirmButton = {
                when (state.phase) {
                    UpdatePhase.AVAILABLE -> TextButton(onClick = { notice = null; viewModel.coordinator.download() }) { Text("下载更新") }
                    UpdatePhase.READY -> TextButton(onClick = { install() }, enabled = !requestingInstall) { Text("安装更新") }
                    UpdatePhase.FAILED -> TextButton(onClick = { notice = null; viewModel.coordinator.retry() }) { Text("重试") }
                    UpdatePhase.DOWNLOADING -> TextButton(onClick = { viewModel.coordinator.cancelDownload() }) { Text("取消下载") }
                    else -> TextButton(onClick = { expanded = false }, enabled = !requestingInstall) { Text("关闭") }
                }
            },
            dismissButton = {
                if (state.phase in setOf(UpdatePhase.AVAILABLE, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING, UpdatePhase.READY)) {
                    TextButton(onClick = { expanded = false }, enabled = !requestingInstall) {
                        Text(if (state.phase == UpdatePhase.READY) "稍后安装" else if (state.busy) "收起" else "稍后")
                    }
                }
            }
        )
    }

    if (confirmSave) {
        AlertDialog(
            onDismissRequest = { confirmSave = false },
            title = { Text("宝宝信息尚未保存") },
            text = { Text("安装升级会关闭应用，请先保存修改。") },
            confirmButton = { TextButton(onClick = { confirmSave = false; install(saveFirst = true) }) { Text("保存并继续安装") } },
            dismissButton = { TextButton(onClick = { confirmSave = false }) { Text("暂不安装") } }
        )
    }
    if (permissionPrompt) {
        AlertDialog(
            onDismissRequest = { permissionPrompt = false },
            title = { Text("允许拾光安装应用") },
            text = { Text("请在系统设置中允许来自拾光的安装请求，返回后再次点击“安装更新”。") },
            confirmButton = {
                TextButton(onClick = {
                    permissionPrompt = false
                    try { permissionLauncher.launch(ApkInstaller.permissionIntent(context)) }
                    catch (_: Exception) { error = "无法打开安装来源设置，请在系统设置中为拾光开启授权" }
                }) { Text("前往设置") }
            },
            dismissButton = { TextButton(onClick = { permissionPrompt = false }) { Text("暂不安装") } }
        )
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("暂时无法继续") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { error = null }) { Text("知道了") } })
    }
    Spacer(Modifier.height(4.dp))
}

private fun AppUpdateState.buttonLabel(): String = when (phase) {
    UpdatePhase.RESTORING -> "正在读取更新记录…"
    UpdatePhase.CHECKING -> "正在检查更新…"
    UpdatePhase.DOWNLOADING -> "查看下载进度"
    UpdatePhase.VERIFYING -> "正在校验安装包…"
    UpdatePhase.READY -> "安装更新"
    UpdatePhase.AVAILABLE -> "查看新版本"
    UpdatePhase.FAILED -> "查看更新问题"
    else -> "检查更新"
}

private fun AppUpdateState.description(): String = message ?: when (phase) {
    UpdatePhase.RESTORING -> "正在核对本地安装包"
    UpdatePhase.IDLE -> ""
    UpdatePhase.CHECKING -> "正在检查 GitHub 正式版本…"
    UpdatePhase.UP_TO_DATE -> "当前已是最新版本"
    UpdatePhase.LOCAL_AHEAD -> "暂无更新，当前版本高于已发布版本"
    UpdatePhase.AVAILABLE -> "发现新版本 v${release?.versionName}"
    UpdatePhase.INCOMPATIBLE -> "当前 Android 系统不支持此版本"
    UpdatePhase.DOWNLOADING -> "正在下载更新…"
    UpdatePhase.VERIFYING -> "正在校验安装包…"
    UpdatePhase.READY -> "安装包已就绪"
    UpdatePhase.FAILED -> "更新失败，请重试"
}

private fun sizeText(bytes: Long): String = String.format(Locale.getDefault(), "%.1f MB", bytes / 1_000_000.0)
