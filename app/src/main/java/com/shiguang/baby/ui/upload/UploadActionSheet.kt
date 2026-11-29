package com.shiguang.baby.ui.upload

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.LocalIndication
import com.shiguang.baby.ui.components.pressFeedback
import com.shiguang.baby.ui.theme.ShiGuangMotion
import android.Manifest
import android.content.ActivityNotFoundException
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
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

data class CapturedMedia(
    val uri: String,
    val mediaType: MediaType,
    val takenAt: Long,
    val mimeType: String,
    val fileSize: Long,
    val durationMs: Long?,
    val timeSource: TimeSource,
    val thumbnailUri: String? = null,
    val motionVideoOffset: Long? = null,
    val motionVideoLength: Long? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadActionSheet(
    show: Boolean,
    onDismiss: () -> Unit,
    onMediaCaptured: (CapturedMedia) -> Unit,
    onBatchUrisPicked: (List<Uri>) -> Unit,
    onPrepareMedia: (
        sourceUri: Uri,
        defaultMime: String,
        defaultTakenAt: Long,
        alreadyInternal: Boolean,
        durationOverrideMs: Long?,
        onPrepared: (MediaImportHelper.PrepareResult) -> Unit
    ) -> Unit,
    onError: (String) -> Unit
) {
    // Launcher / remember 必须始终调用，不能放在 if (!show) return 之后，
    // 否则 show 切换时 Compose 会因 remember 数量变化直接崩溃。
    val context = LocalContext.current
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var showRecorder by remember { mutableStateOf(false) }
    var pendingCameraAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val onMediaCapturedState by rememberUpdatedState(onMediaCaptured)
    val onBatchUrisPickedState by rememberUpdatedState(onBatchUrisPicked)
    val onErrorState by rememberUpdatedState(onError)
    val onDismissState by rememberUpdatedState(onDismiss)

    val onPrepareMediaState by rememberUpdatedState(onPrepareMedia)


    fun processMedia(
        sourceUri: Uri,
        defaultMime: String = "image/jpeg",
        defaultTakenAt: Long = System.currentTimeMillis(),
        alreadyInternal: Boolean = false,
        durationOverrideMs: Long? = null
    ) {
        // 准备工作（复制/解码）由调用方 ViewModel 在 viewModelScope + Dispatchers.IO 执行，
        // 存活于组合之外；本函数只做薄委托与结果分发。
        onPrepareMediaState(
            sourceUri,
            defaultMime,
            defaultTakenAt,
            alreadyInternal,
            durationOverrideMs
        ) { result ->
            when (result) {
                is MediaImportHelper.PrepareResult.Success -> onMediaCapturedState(result.media)
                is MediaImportHelper.PrepareResult.Failure -> {
                    if (alreadyInternal) {
                        MediaFileHelper.deleteCaptureUri(context, sourceUri)
                    }
                    onErrorState(result.message)
                }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingUri
        pendingUri = null
        if (success && uri != null) {
            processMedia(uri, defaultMime = "image/jpeg", alreadyInternal = true)
        } else {
            MediaFileHelper.deleteCaptureUri(context, uri)
        }
    }

    val photoPickerAvailable = remember {
        ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)
    }

    val galleryImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = MediaImportHelper.MAX_BATCH_ITEMS
        )
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onDismissState()
            onBatchUrisPickedState(uris)
        }
    }

    val galleryVideoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = MediaImportHelper.MAX_BATCH_ITEMS
        )
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onDismissState()
            onBatchUrisPickedState(uris)
        }
    }

    // 无系统 Photo Picker 时回退到传统多选（GET_CONTENT）
    val galleryImageFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onDismissState()
            onBatchUrisPickedState(uris.take(MediaImportHelper.MAX_BATCH_ITEMS))
        }
    }

    val galleryVideoFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onDismissState()
            onBatchUrisPickedState(uris.take(MediaImportHelper.MAX_BATCH_ITEMS))
        }
    }

    val videoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = pendingUri
        pendingUri = null
        if (success && uri != null) {
            processMedia(uri, defaultMime = "video/mp4", alreadyInternal = true)
        } else {
            MediaFileHelper.deleteCaptureUri(context, uri)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingCameraAction?.invoke()
        } else {
            onErrorState("需要相机/录音权限才能继续")
        }
        pendingCameraAction = null
    }

    fun withPermission(permission: String, action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingCameraAction = action
            try {
                permissionLauncher.launch(permission)
            } catch (_: ActivityNotFoundException) {
                pendingCameraAction = null
                onErrorState("当前设备无法请求权限")
            }
        }
    }

    fun launchSafely(errorMessage: String, block: () -> Unit) {
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            onErrorState(errorMessage)
        } catch (e: Exception) {
            onErrorState(e.message?.takeIf { it.isNotBlank() } ?: errorMessage)
        }
    }

    fun launchCameraCapture() {
        launchSafely("当前设备没有可用的相机应用") {
            val file = MediaFileHelper.createCaptureFile(context, "IMG", ".jpg")
            val uri = MediaFileHelper.toFileProviderUri(context, file)
            pendingUri = uri
            cameraLauncher.launch(uri)
        }
    }

    fun launchVideoCapture() {
        launchSafely("当前设备没有可用的相机应用") {
            val file = MediaFileHelper.createCaptureFile(context, "VID", ".mp4")
            val uri = MediaFileHelper.toFileProviderUri(context, file)
            pendingUri = uri
            videoLauncher.launch(uri)
        }
    }

    fun launchGalleryImages() {
        launchSafely("当前设备没有可用的相册/文件选择器") {
            if (photoPickerAvailable) {
                galleryImagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            } else {
                galleryImageFallbackLauncher.launch("image/*")
            }
        }
    }

    fun launchGalleryVideos() {
        launchSafely("当前设备没有可用的相册/文件选择器") {
            if (photoPickerAvailable) {
                galleryVideoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            } else {
                galleryVideoFallbackLauncher.launch("video/*")
            }
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    if (show) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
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
                    launchGalleryImages()
                }
                HorizontalDivider()
                UploadOption(iconRes = R.drawable.ic_media_video, label = "从相册选视频（可多选）") {
                    launchGalleryVideos()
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
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        MediaIcon(
            iconRes,
            Modifier.size(28.dp).pressFeedback(pressed, ShiGuangMotion.IconPressedScale),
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
    val recorderRef = remember { arrayOfNulls<MediaRecorder>(1) }
    val outputFileRef = remember { arrayOfNulls<File>(1) }
    val committedRef = remember { booleanArrayOf(false) }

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
        recorderRef[0] = null
        isRecording = false
        if (save && file != null && file.exists() && file.length() > 0) {
            committedRef[0] = true
            onRecorded(file, duration)
        } else {
            file?.delete()
            if (save) onError("录音失败，请重试")
            else onDismiss()
        }
        outputFile = null
        outputFileRef[0] = null
    }

    fun startRecording() {
        try {
            val file = MediaFileHelper.createCaptureFile(context, "AUD", ".m4a")
            outputFile = file
            outputFileRef[0] = file
            committedRef[0] = false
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
            recorderRef[0] = mediaRecorder
            startedAt = System.currentTimeMillis()
            isRecording = true
        } catch (_: Exception) {
            outputFileRef[0]?.delete()
            outputFile = null
            outputFileRef[0] = null
            onError("无法启动录音")
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                recorderRef[0]?.release()
            } catch (_: Exception) {
            }
            if (!committedRef[0]) {
                outputFileRef[0]?.delete()
            }
            recorderRef[0] = null
            outputFileRef[0] = null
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
