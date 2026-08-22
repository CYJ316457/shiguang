package com.shiguang.baby.ui.share

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.share.TimelinePosterRenderer
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.ui.theme.OnSurfaceVariant
import com.shiguang.baby.ui.theme.Primary
import com.shiguang.baby.util.ShareHelper
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

private enum class ShareRange(val label: String) {
    RECENT("最近20条"),
    THIS_MONTH("本月"),
    ALL("全部(最多20)")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareTimelineScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var range by remember { mutableStateOf(ShareRange.RECENT) }
    var loading by remember { mutableStateOf(false) }
    var posterFile by remember { mutableStateOf<File?>(null) }
    var previewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var babyName by remember { mutableStateOf("我的宝宝") }
    var allMedia by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var birthDate by remember { mutableStateOf(System.currentTimeMillis()) }

    val currentPoster by rememberUpdatedState(posterFile)
    DisposableEffect(Unit) {
        onDispose { currentPoster?.delete() }
    }

    LaunchedEffect(Unit) {
        val baby = ShiGuangApp.instance.babyRepository.getBabyInfoOnce()
        babyName = baby?.name ?: "我的宝宝"
        birthDate = baby?.birthDate ?: System.currentTimeMillis()
        allMedia = ShiGuangApp.instance.mediaRepository.getAllMediaItemsOnce()
    }

    fun filtered(): List<MediaItem> {
        val sorted = allMedia
            .filter { it.mediaType == MediaType.PHOTO || it.mediaType == MediaType.VIDEO }
            .sortedByDescending { it.takenAt }
        return when (range) {
            ShareRange.RECENT -> sorted.take(20)
            ShareRange.THIS_MONTH -> {
                val cal = Calendar.getInstance()
                val year = cal.get(Calendar.YEAR)
                val month = cal.get(Calendar.MONTH)
                sorted.filter {
                    val c = Calendar.getInstance().apply { timeInMillis = it.takenAt }
                    c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == month
                }.take(20)
            }
            ShareRange.ALL -> sorted.take(20)
        }
    }

    fun generate() {
        scope.launch {
            val media = filtered()
            if (media.isEmpty()) {
                snackbar.showSnackbar("暂无照片或视频可生成长图")
                return@launch
            }
            loading = true
            try {
                val file = TimelinePosterRenderer.renderToCache(
                    context,
                    TimelinePosterRenderer.PosterInput(
                        babyName = babyName,
                        birthDate = birthDate,
                        mediaItems = media
                    )
                )
                posterFile?.delete() // 回收上一张临时文件
                posterFile = file
                previewBitmap = decodePreview(file) // 不手动 recycle：组合可能仍引用旧图，交 GC
            } catch (e: Exception) {
                snackbar.showSnackbar("生成失败：${e.message ?: "未知错误"}")
            } finally {
                loading = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("成长长图") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "选择范围后生成竖长海报，可分享到微信等应用",
                style = MaterialTheme.typography.bodyMedium,
                color = OnSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareRange.entries.forEach { r ->
                    FilterChip(
                        selected = range == r,
                        onClick = {
                            range = r
                            posterFile = null
                            previewBitmap = null
                        },
                        label = { Text(r.label) }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { generate() },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (loading) "生成中…" else "生成长图")
            }

            if (loading) {
                Spacer(Modifier.height(24.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Primary)
                }
            }

            previewBitmap?.let { bmp ->
                Spacer(Modifier.height(16.dp))
                Text("预览", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "长图预览",
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.FillWidth
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        posterFile?.let {
                            ShareHelper.shareCacheFile(context, it, "image/png", "分享成长长图")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("分享长图")
                }
            }
        }
    }
}

/** 预览用降采样解码：限高约 4096px，足够屏显且内存可控。 */
private fun decodePreview(file: File): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    while (bounds.outHeight / (sample * 2) >= 4096) sample *= 2
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
}
