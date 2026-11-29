package com.shiguang.baby.ui.p2p

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.shiguang.baby.ui.components.MotionProgressIndicator
import com.shiguang.baby.ui.components.MotionStage
import com.shiguang.baby.ui.components.CompletionFeedback
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shiguang.baby.data.p2p.P2pProgress
import com.shiguang.baby.data.p2p.P2pProtocol

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceToFaceSyncScreen(
    onBack: () -> Unit,
    viewModel: FaceToFaceSyncViewModel = viewModel(factory = FaceToFaceSyncViewModel.Factory())
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    // 同步期间保持屏幕常亮
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    var showExitConfirm by remember { mutableStateOf(false) }
    BackHandler(enabled = state.phase == F2FPhase.Syncing && state.conflicts.isEmpty()) { showExitConfirm = true }
    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("退出面对面同步？") },
            text = { Text("同步正在进行，退出将中断本次传输。") },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirm = false
                    viewModel.cancel()
                    onBack()
                }) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) { Text("继续同步") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "面对面同步",
                        style = MaterialTheme.typography.displaySmall
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (state.phase == F2FPhase.Syncing) showExitConfirm = true else onBack() }) {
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
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MotionStage(stageKey = state.phase, modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (state.phase) {
                        F2FPhase.Discovering -> DiscoveringContent(viewModel, state)
                        F2FPhase.Connecting -> ConnectingContent()
                        F2FPhase.AwaitingPeer -> AwaitingPeerContent(state)
                        F2FPhase.AwaitingAccept -> AwaitingAcceptContent(viewModel, state)
                        F2FPhase.Pairing -> PairingContent(viewModel, state)
                        F2FPhase.Syncing -> SyncingContent(state)
                        F2FPhase.Done -> DoneContent(viewModel, state, onBack)
                        F2FPhase.Failed -> FailedContent(viewModel, state)
                    }
                }
            }
            if (state.phase == F2FPhase.Syncing) {
                OutlinedButton(
                    onClick = viewModel::cancel,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("取消同步")
                }
            }
            state.errorMessage
                ?.takeIf { state.phase == F2FPhase.Discovering || state.phase == F2FPhase.Pairing }
                ?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    // 冲突裁决弹窗（发起方，逐项处理）
    if (state.conflicts.isNotEmpty()) {
        val conflict = state.conflicts.first()
        AlertDialog(
            onDismissRequest = { },
            title = { Text(conflict.title) },
            text = {
                Column {
                    Text("本机：${conflict.localSummary}")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("对方：${conflict.remoteSummary}")
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.resolveConflict(conflict.uuid, P2pProtocol.KEEP_LOCAL) }) {
                    Text("保留本机")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resolveConflict(conflict.uuid, P2pProtocol.KEEP_PEER) }) {
                    Text("保留对方")
                }
            }
        )
    }
}

@Composable
private fun DiscoveringContent(viewModel: FaceToFaceSyncViewModel, state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(8.dp))
    Text("发现的设备", style = MaterialTheme.typography.titleMedium)
    if (state.devices.isEmpty()) {
        Text(
            text = "正在扫描…请确认两台手机都打开了此页面、连着同一个 Wi-Fi",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        state.devices.forEach { device ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(text = device.displayName)
                    Text(
                        text = "${device.host}:${device.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { viewModel.connectDevice(device) },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("连接")
                }
            }
            HorizontalDivider()
        }
    }
    if (state.trustedDevices.isNotEmpty()) {
        Spacer(modifier = Modifier.height(12.dp))
        Text("已信任设备", style = MaterialTheme.typography.titleMedium)
        state.trustedDevices.forEach { device ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = device.displayName)
                    Text(
                        text = "#${device.deviceId.take(8)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { viewModel.removeTrustedDevice(device.deviceId) }) {
                    Text("移除")
                }
            }
            HorizontalDivider()
        }
    }
    Spacer(modifier = Modifier.height(12.dp))
    Text("或手动连接", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.manualHost,
            onValueChange = viewModel::updateManualHost,
            label = { Text("IP 地址") },
            singleLine = true,
            modifier = Modifier.weight(2f)
        )
        OutlinedTextField(
            value = state.manualPort,
            onValueChange = viewModel::updateManualPort,
            label = { Text("端口") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f)
        )
    }
    Button(
        onClick = viewModel::connectManual,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("连接")
    }
    Text(
        text = "本机地址：${state.localAddress.ifBlank { "未获取到（未连接 Wi-Fi？）" }}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun ConnectingContent() {
    Spacer(modifier = Modifier.height(24.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("正在连接…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AwaitingPeerContent(state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(24.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (state.pairCodeSubmitting) "正在验证配对码…" else "等待对方确认…",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    state.peerDeviceName?.let {
        Text(it, style = MaterialTheme.typography.titleMedium)
    }
    Text("请让对方在手机上点「接受同步」", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AwaitingAcceptContent(viewModel: FaceToFaceSyncViewModel, state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(24.dp))
    if (!state.awaitAccepted) {
        Text(
            text = "「${state.peerDeviceName ?: "对方"}」请求同步",
            style = MaterialTheme.typography.titleMedium
        )
        state.peerDeviceId?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = "设备 ID：${it.take(8)}（前 8 位）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (state.peerTrusted) {
            Text("已信任设备 · 本次无需配对码", color = MaterialTheme.colorScheme.primary)
        } else if (state.peerTrustable) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.trustDevice,
                    onCheckedChange = viewModel::setTrustDevice
                )
                Text("信任此设备，下次无需配对码")
            }
            Text("接受后将生成配对码", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(
                "该设备无法保存信任，本次仍需配对码",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row {
            Button(
                onClick = { viewModel.respondAcceptance(true) },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("接受同步")
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedButton(
                onClick = { viewModel.respondAcceptance(false) },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("拒绝")
            }
        }
    } else {
        Text("把这个配对码告诉对方", style = MaterialTheme.typography.titleMedium)
        state.pairCode?.let {
            Text(
                text = it.chunked(3).joinToString(" "),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text("配对码 3 分钟内有效", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("等待对方输入配对码…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PairingContent(viewModel: FaceToFaceSyncViewModel, state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(24.dp))
    if (state.staleTrustCleared) {
        Text("对方已取消信任，需要重新配对", color = MaterialTheme.colorScheme.primary)
    }
    Text("输入对方手机上显示的 6 位配对码", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        value = state.pairCodeInput,
        onValueChange = viewModel::updatePairCodeInput,
        label = { Text("配对码") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Text("配对码 3 分钟内有效", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Button(
        onClick = viewModel::startInitiatorSync,
        shape = RoundedCornerShape(12.dp),
        enabled = state.pairCodeInput.length == 6,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(if (state.pairCodeSubmitting) "正在验证…" else "开始同步")
    }
}

@Composable
private fun SyncingContent(state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(24.dp))
    val p = state.progress
    val direction = (p as? P2pProgress.Transferring)?.label
    MotionStage(stageKey = p::class to direction, modifier = Modifier.fillMaxWidth()) {
        when (p) {
            is P2pProgress.Exchanging -> Text("正在交换数据索引…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            is P2pProgress.Merging -> Text("正在比对…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            is P2pProgress.Transferring -> {
                Text(
                    if (p.total > 0) "${p.label} ${p.current}/${p.total}" else "${p.label} 第 ${p.current} 项",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                MotionProgressIndicator(
                    current = p.current,
                    total = p.total,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            is P2pProgress.Conflicting -> Text("等待冲突处理…（剩余 ${p.pending}）", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Text("同步中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DoneContent(
    viewModel: FaceToFaceSyncViewModel,
    state: FaceToFaceUiState,
    onBack: () -> Unit
) {
    Spacer(modifier = Modifier.height(24.dp))
    CompletionFeedback("同步完成", style = MaterialTheme.typography.titleMedium)
    state.summary?.let {
        Text("上传 ${it.uploaded} · 下载 ${it.downloaded} · 删除 ${it.deleted} · 冲突 ${it.conflictCount}")
    }
    Button(onClick = viewModel::retry, shape = RoundedCornerShape(12.dp)) {
        Text("再同步一次")
    }
    OutlinedButton(onClick = onBack, shape = RoundedCornerShape(12.dp)) {
        Text("返回")
    }
}

@Composable
private fun FailedContent(viewModel: FaceToFaceSyncViewModel, state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(24.dp))
    val cancelled = state.errorMessage == "已取消"
    Text(
        text = if (cancelled) "已取消" else "同步失败",
        style = MaterialTheme.typography.titleMedium,
        color = if (cancelled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
    )
    Text(
        text = state.errorMessage ?: "未知错误",
        color = MaterialTheme.colorScheme.error
    )
    Button(onClick = viewModel::retry, shape = RoundedCornerShape(12.dp)) {
        Text("重试")
    }
}
