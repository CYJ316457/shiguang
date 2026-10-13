package com.shiguang.baby.ui.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource
import com.shiguang.baby.ui.components.MediaTypeIcon
import com.shiguang.baby.ui.components.ShiGuangDatePickerDialog
import com.shiguang.baby.ui.theme.Primary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.shiguang.baby.ui.components.ActionIcon
import com.shiguang.baby.ui.components.ActionIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditMediaSheet(
    mediaItem: MediaItem,
    onDismiss: () -> Unit,
    onSave: (MediaItem) -> Unit,
    onError: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var draftUri by remember(mediaItem.id) { mutableStateOf(mediaItem.uri) }
    var draftMediaType by remember(mediaItem.id) { mutableStateOf(mediaItem.mediaType) }
    var draftMimeType by remember(mediaItem.id) { mutableStateOf(mediaItem.mimeType) }
    var draftFileSize by remember(mediaItem.id) { mutableLongStateOf(mediaItem.fileSize) }
    var draftDurationMs by remember(mediaItem.id) { mutableStateOf(mediaItem.durationMs) }
    var draftTakenAt by remember(mediaItem.id) { mutableLongStateOf(mediaItem.takenAt) }
    var draftNote by remember(mediaItem.id) { mutableStateOf(mediaItem.note) }
    var draftTimeSource by remember(mediaItem.id) { mutableStateOf(mediaItem.timeSource) }
    val originalUri = remember(mediaItem.id) { mediaItem.uri }
    var showTakenDatePicker by remember { mutableStateOf(false) }

    // 草稿文件所有权：未保存前属本 sheet；取消/被替换时回收，保存后随新 uri 由仓库接管
    fun discardDraft() {
        if (draftUri != originalUri) {
            MediaFileHelper.deleteInternalUri(context, draftUri)
            draftUri = originalUri
        }
    }

    fun handleDismiss() {
        discardDraft()
        onDismiss()
    }

    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }

    fun applySelectedMedia(sourceUri: Uri) {
        val displayName = MediaFileHelper.getDisplayName(context, sourceUri)
        val mimeType = MediaFileHelper.resolveMimeType(
            reportedMime = MediaFileHelper.getMimeType(context, sourceUri),
            displayName = displayName,
            defaultMime = "image/jpeg"
        )
        val mediaType = MediaFileHelper.mediaTypeFromMime(mimeType)
        val extension = MediaFileHelper.getExtension(mimeType, displayName)
        val fileSize = MediaFileHelper.getFileSize(context, sourceUri)
        val max = MediaFileHelper.maxBytesFor(mediaType)
        if (fileSize > max) {
            onError("文件过大，请选择不超过 ${MediaFileHelper.maxBytesLabel(mediaType)} 的文件")
            return
        }
        val internalUri = MediaFileHelper.copyToInternalStorage(context, sourceUri, extension)
        if (internalUri == null) {
            onError("保存媒体失败，请重试")
            return
        }
        if (draftUri != originalUri) {
            MediaFileHelper.deleteInternalUri(context, draftUri)
        }
        draftUri = internalUri.toString()
        draftMediaType = mediaType
        draftMimeType = mimeType
        draftFileSize = fileSize
        draftDurationMs = MediaFileHelper.resolveDurationMs(context, sourceUri, mediaType)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { applySelectedMedia(it) }
    }

    ModalBottomSheet(
        onDismissRequest = { handleDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "编辑记录",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                when (draftMediaType) {
                    MediaType.PHOTO, MediaType.VIDEO -> {
                        AsyncImage(
                            model = mediaThumbnailModel(
                                context = LocalContext.current,
                                mediaItem = mediaItem.copy(
                                    uri = draftUri,
                                    mediaType = draftMediaType,
                                    thumbnailUri = null
                                )
                            ),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentScale = ContentScale.Crop
                        )
                        if (draftMediaType == MediaType.VIDEO) {
                            Box(
                                modifier = Modifier.size(40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                ActionIcon(
                                    iconRes = ActionIcons.play,
                                    contentDescription = "播放视频",
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                        }
                    }
                    MediaType.AUDIO -> {
                        MediaTypeIcon(
                            mediaType = MediaType.AUDIO,
                            modifier = Modifier.size(64.dp),
                            contentDescription = "音频"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = { galleryLauncher.launch("*/*") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("更换媒体")
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "拍摄日期", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                    .clickable { showTakenDatePicker = true }
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = dateFormat.format(Date(draftTakenAt)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (showTakenDatePicker) {
                ShiGuangDatePickerDialog(
                    title = "拍摄日期",
                    initialDateMillis = draftTakenAt,
                    onDismiss = { showTakenDatePicker = false },
                    onConfirm = { year, month, dayOfMonth ->
                        showTakenDatePicker = false
                        val newCal = Calendar.getInstance().apply {
                            timeInMillis = draftTakenAt
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                        }
                        val candidate = newCal.timeInMillis
                        if (candidate > System.currentTimeMillis() + 60_000) {
                            onError("拍摄时间不能是未来时间")
                        } else {
                            draftTakenAt = candidate
                            draftTimeSource = TimeSource.MANUAL
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "备注", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = draftNote,
                onValueChange = { draftNote = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                placeholder = { Text("写下这一刻的心情…") },
                shape = RoundedCornerShape(12.dp),
                maxLines = 5
            )

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { handleDismiss() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("取消") }
                Button(
                    onClick = {
                        val mediaChanged = draftUri != mediaItem.uri
                        onSave(
                            mediaItem.copy(
                                uri = draftUri,
                                mediaType = draftMediaType,
                                takenAt = draftTakenAt,
                                mimeType = draftMimeType,
                                fileSize = draftFileSize,
                                durationMs = draftDurationMs,
                                thumbnailUri = if (mediaChanged) null else mediaItem.thumbnailUri,
                                note = draftNote.trim(),
                                timeSource = draftTimeSource
                            )
                        )
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("保存") }
            }
        }
    }
}
