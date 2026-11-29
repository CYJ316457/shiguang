package com.shiguang.baby.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.shiguang.baby.ui.components.MotionProgressIndicator
import com.shiguang.baby.ui.components.MotionStage
import com.shiguang.baby.ui.components.CompletionFeedback
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncProgress

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BaiduSyncScreen(
    onBack: () -> Unit,
    viewModel: BaiduSyncViewModel = viewModel(factory = BaiduSyncViewModel.Factory())
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(uiState.message) {
        val msg = uiState.message
        if (!msg.isNullOrBlank()) {
            snackbar.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "百度网盘同步",
                        style = MaterialTheme.typography.displaySmall
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbar) }
    ) { paddingValues ->
        BaiduSyncBody(
            uiState = uiState,
            paddingValues = paddingValues,
            onLogin = { viewModel.login() },
            onSync = { viewModel.startSync() },
            onLogout = { viewModel.logout() },
            onKeepLocal = { viewModel.keepLocal(it) },
            onKeepRemote = { viewModel.keepRemote(it) }
        )
    }
}

@Composable
private fun BaiduSyncBody(
    uiState: BaiduSyncUiState,
    paddingValues: androidx.compose.foundation.layout.PaddingValues,
    onLogin: () -> Unit,
    onSync: () -> Unit,
    onLogout: () -> Unit,
    onKeepLocal: (SyncConflict) -> Unit,
    onKeepRemote: (SyncConflict) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "同步照片/视频/音频，以及备注、拍摄时间、宝宝信息",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(16.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(16.dp)
        ) {
            val loginTitle = if (uiState.isLoggedIn) "已登录" else "未登录"
            Text(text = loginTitle, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(6.dp))
            val statusText = when {
                uiState.isLoggedIn -> uiState.displayName ?: "百度网盘账号"
                !uiState.hasCredentials -> "请先配置开放平台 AppKey/Secret"
                else -> "登录后可将本机时间轴一键同步到网盘"
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = uiState.lastSyncText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        if (!uiState.isLoggedIn) {
            Button(
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                enabled = !uiState.isBusy
            ) {
                Text(text = "登录百度网盘")
            }
        } else {
            Button(
                onClick = onSync,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                enabled = !uiState.isBusy
            ) {
                val syncLabel = if (uiState.isBusy) "同步中…" else "立即同步"
                Text(text = syncLabel)
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onLogout,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                enabled = !uiState.isBusy
            ) {
                Text(text = "断开账号")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        ProgressSection(progress = uiState.progress, isBusy = uiState.isBusy)

        if (uiState.conflicts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "待处理冲突（" + uiState.conflicts.size + "）",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            uiState.conflicts.forEach { conflict ->
                ConflictCard(
                    conflict = conflict,
                    enabled = !uiState.isBusy,
                    onKeepLocal = { onKeepLocal(conflict) },
                    onKeepRemote = { onKeepRemote(conflict) }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        Spacer(modifier = Modifier.height(40.dp))
    }
}

@Composable
private fun ProgressSection(progress: SyncProgress, isBusy: Boolean) {
    MotionStage(stageKey = progress::class, modifier = Modifier.fillMaxWidth()) {
        when (progress) {
            is SyncProgress.Uploading -> {
                Text(
                    text = "上传中 " + progress.current + "/" + progress.total,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                MotionProgressIndicator(
                    current = progress.current,
                    total = progress.total,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            is SyncProgress.Downloading -> {
                Text(
                    text = "下载中 " + progress.current + "/" + progress.total,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                MotionProgressIndicator(
                    current = progress.current,
                    total = progress.total,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            is SyncProgress.Comparing, is SyncProgress.WritingMeta, is SyncProgress.LoggingIn -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    val label = when (progress) {
                        SyncProgress.Comparing -> "正在比对本地与网盘…"
                        SyncProgress.WritingMeta -> "正在写入元数据…"
                        SyncProgress.LoggingIn -> "登录中…"
                        else -> "处理中…"
                    }
                    Text(text = label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            is SyncProgress.Completed -> {
                CompletionFeedback(text = progress.message)
            }
            is SyncProgress.Failed -> {
                Text(text = progress.message, color = MaterialTheme.colorScheme.error)
            }
            SyncProgress.Idle -> {
                if (isBusy) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun ConflictCard(
    conflict: SyncConflict,
    enabled: Boolean,
    onKeepLocal: () -> Unit,
    onKeepRemote: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(12.dp)
    ) {
        Text(text = conflict.title, style = MaterialTheme.typography.titleSmall)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = conflict.localSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = conflict.remoteSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onKeepLocal, enabled = enabled) {
                Text(text = "保留本地")
            }
            TextButton(onClick = onKeepRemote, enabled = enabled) {
                Text(text = "保留网盘")
            }
        }
    }
}
