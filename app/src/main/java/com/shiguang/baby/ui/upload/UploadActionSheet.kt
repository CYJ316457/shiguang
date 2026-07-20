package com.shiguang.baby.ui.upload

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shiguang.baby.R
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaImportHelper
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource
import com.shiguang.baby.ui.components.MediaIcon
import java.io.File
import kotlinx.coroutines.launch

data class CapturedMedia(
    val uri: String,
    val mediaType: MediaType,
    val takenAt: Long,
    val mimeType: String,
    val fileSize: Long,
    val durationMs: Long?,
    val timeSource: TimeSource,
    val thumbnailUri: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadActionSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    onMediaCaptured: (CapturedMedia) -> Unit,
    onBatchUrisPicked: (List<Uri>) -> Unit,
    onError: (String) -> Unit
) {
    if (!show) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var showRecorder by remember { mutableStateOf(false) }
    var pendingCameraAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun processMedia(
        sourceUri: Uri,
        defaultMime: String = "image/jpeg",
        defaultTakenAt: Long = System.currentTimeMillis(),
        alreadyInternal: Boolean = false,
        durationOverrideMs: Long? = null
    ) {
        scope.launch {
            when (
                val result = MediaImportHelper.prepareFromUri(
                context = context,
                sourceUri = sourceUri,
                defaultMime = defaultMime,
                defaultTakenAt = defaultTakenAt,
                alreadyInternal = alreadyInternal,
                durationOverrideMs = durationOverrideMs
            )
            ) {
                is MediaImportHelper.PrepareResult.Success -> onMediaCaptured(result.media)
                is MediaImportHelper.PrepareResult.Failure -> onError(result.message)
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && pendingUri != null) {
            processMedia(pendingUri!!, defaultMime = "image/jpeg", alreadyInternal = true)
        }
    }

    val galleryImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = MediaImportHelper.MAX_BATCH_ITEMS
        )
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onDismiss()
            onBatchUrisPicked(uris)
        }
    }

    val galleryVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = MediaImportHelper.MAX_BATCH_ITEMS
        )
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onDismiss()
            onBatchUrisPicked(uris)
        }
    }

    val videoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        if (success && pendingUri != null) {
            processMedia(pendingUri!!, defaultMime = "video/mp4", alreadyInternal = true)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingCameraAction?.invoke()
        } else {
            onError("需要相机/录音权限才能继续")
        }
        pendingCameraAction = null
    }

    fun withPermission(permission: String, action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingCameraAction = action
            permissionLauncher.launch(permission)
        }
    }

    fun launchCameraCapture() {
        val file = MediaFileHelper.createCaptureFile(context, "IMG", ".jpg")
        pendingUri = MediaFileHelper.toFileProviderUri(context, file)
        cameraLauncher.launch(pendingUri!!)
    }

    fun launchVideoCapture() {
        val file = MediaFileHelper.createCaptureFile(context, "VID", ".mp4")
        pendingUri = MediaFileHelper.toFileProviderUri(context, file)
        videoLauncher.launch(pendingUri!!)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 32.dp)
        ) {
            UploadOption(iconRes = R.drawable.ic_media_photo, label = "拍照") {
                withPermission(Manifest.permission.CAMERA) { launchCameraCapture() }
            }
            HorizontalDivider()
            UploadOption(iconRes = R.drawable.ic_media_gallery, label = "从相册选照片（可多选）") {
                galleryImageLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
            HorizontalDivider()
            UploadOption(iconRes = R.drawable.ic_media_video, label = "从相册选视频（可多选）") {
                galleryVideoLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            }
            HorizontalDivider()
            UploadOption(iconRes = R.drawable.ic_media_video, label = "录制视频") {
                withPermission(Manifest.permission.CAMERA) { launchVideoCapture() }
            }
            HorizontalDivider()
            UploadOption(iconRes = R.drawable.ic_media_audio, label = "录音") {
                withPermission(Manifest.permission.RECORD_AUDIO) { showRecorder = true }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clickable { onDismiss() }
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "取消",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }

    if (showRecorder) {
        AudioRecordDialog(
            onDismiss = { showRecorder = false },
            onRecorded = { file, durationMs ->
                showRecorder = false
                val uri = MediaFileHelper.toFileProviderUri(context, file)
                processMedia(
                    sourceUri = uri,
                    defaultMime = "audio/mp4",
                    defaultTakenAt = System.currentTimeMillis(),
                    alreadyInternal = true,
                    durationOverrideMs = durationMs.takeIf { it > 0 }
                )
            },
            onError = {
                showRecorder = false
                onError(it)
            }
        )
    }
}

@Composable
private fun UploadOption(@DrawableRes iconRes: Int, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        MediaIcon(
            iconRes,
            Modifier.size(28.dp),
            contentDescription = null
        )
        Spacer(modifier = Modifier.size(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AudioRecordDialog(
    onDismiss: () -> Unit,
    onRecorded: (File, Long) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    var isRecording by remember { mutableStateOf(false) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var outputFile by remember { mutableStateOf<File?>(null) }

    fun stopInternal(save: Boolean) {
        val rec = recorder
        val file = outputFile
        val duration = if (startedAt > 0) System.currentTimeMillis() - startedAt else 0L
        try {
            rec?.stop()
        } catch (_: Exception) {
        }
        try {
            rec?.release()
        } catch (_: Exception) {
        }
        recorder = null
        isRecording = false
        if (save && file != null && file.exists() && file.length() > 0) {
            onRecorded(file, duration)
        } else {
            file?.delete()
            if (save) onError("录音失败，请重试")
            else onDismiss()
        }
        outputFile = null
    }

    fun startRecording() {
        try {
            val file = MediaFileHelper.createCaptureFile(context, "AUD", ".m4a")
            outputFile = file
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setOutputFile(file.absolutePath)
            mediaRecorder.prepare()
            mediaRecorder.start()
            recorder = mediaRecorder
            startedAt = System.currentTimeMillis()
            isRecording = true
        } catch (_: Exception) {
            onError("无法启动录音")
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                recorder?.release()
            } catch (_: Exception) {
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (isRecording) stopInternal(save = false) else onDismiss()
        },
        title = { Text(if (isRecording) "正在录音…" else "录音") },
        text = {
            Text(
                if (isRecording) "点击“完成”保存录音" else "点击“开始”录制宝宝的声音"
            )
        },
        confirmButton = {
            if (isRecording) {
                TextButton(onClick = { stopInternal(save = true) }) { Text("完成") }
            } else {
                TextButton(onClick = { startRecording() }) { Text("开始") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (isRecording) stopInternal(save = false) else onDismiss()
            }) { Text("取消") }
        }
    )
}
