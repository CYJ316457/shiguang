package com.shiguang.baby.ui.settings

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.shiguang.baby.ui.theme.Primary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

private val CropBackground = Color(0xFF111214)
private val CropSurface = Color(0xFF1C1D21)

@Composable
fun AvatarCropScreen(
    sourceUri: Uri,
    onCancel: () -> Unit,
    onCropped: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var loadFailed by remember(sourceUri) { mutableStateOf(false) }
    var saving by remember(sourceUri) { mutableStateOf(false) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var transform by remember(sourceUri) { mutableStateOf(AvatarCropTransform()) }

    val colorScheme = MaterialTheme.colorScheme
    val systemDark = isSystemInDarkTheme()
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (window != null) {
            window.statusBarColor = CropBackground.toArgb()
            window.navigationBarColor = CropBackground.toArgb()
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
        }
        onDispose {
            if (window != null) {
                window.statusBarColor = colorScheme.background.toArgb()
                window.navigationBarColor = colorScheme.background.toArgb()
                controller?.isAppearanceLightStatusBars = !systemDark
                controller?.isAppearanceLightNavigationBars = !systemDark
            }
        }
    }

    LaunchedEffect(sourceUri) {
        bitmap = null
        loadFailed = false
        val loaded = withContext(Dispatchers.IO) {
            AvatarCropProcessor.loadForCropping(context, sourceUri)
        }
        if (loaded == null) {
            loadFailed = true
        } else {
            bitmap = loaded
        }
    }

    LaunchedEffect(viewportSize, bitmap) {
        if (viewportSize.width > 0 && bitmap != null) {
            transform = AvatarCropTransform()
        }
    }

    BackHandler(enabled = true) {
        if (!saving) onCancel()
    }

    val canInteract = bitmap != null && !loadFailed && !saving && viewportSize.width > 0
    val updateZoom: (Float) -> Unit = { target ->
        val image = bitmap
        if (image != null && viewportSize.width > 0) {
            transform = AvatarCropGeometry.zoomTo(
                imageWidth = image.width,
                imageHeight = image.height,
                viewportSize = viewportSize.width.toFloat(),
                current = transform,
                targetZoom = target
            )
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = CropBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCancel,
                    enabled = !saving
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White
                    )
                }
                Text(
                    text = "调整头像",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { transform = AvatarCropTransform() },
                    enabled = canInteract
                ) {
                    Text(
                        text = "重置",
                        color = if (canInteract) Color.White.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.3f)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                val readyBitmap = bitmap
                when {
                    loadFailed -> CropErrorState(onCancel = onCancel)
                    readyBitmap == null -> CircularProgressIndicator(color = Primary)
                    else -> CropViewport(
                        bitmap = readyBitmap,
                        transform = transform,
                        enabled = !saving,
                        onViewportSizeChanged = { viewportSize = it },
                        onTransform = { centroid, pan, zoomChange ->
                            if (viewportSize.width > 0) {
                                transform = AvatarCropGeometry.transform(
                                    imageWidth = readyBitmap.width,
                                    imageHeight = readyBitmap.height,
                                    viewportSize = viewportSize.width.toFloat(),
                                    current = transform,
                                    zoomChange = zoomChange,
                                    panX = pan.x,
                                    panY = pan.y,
                                    centroidX = centroid.x,
                                    centroidY = centroid.y
                                )
                            }
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            ) {
                Text(
                    text = "拖动调整位置，双指或滑块缩放",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.62f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canZoomOut = canInteract && transform.zoom > AvatarCropGeometry.MIN_ZOOM
                    IconButton(
                        onClick = { updateZoom(transform.zoom - 0.25f) },
                        enabled = canZoomOut
                    ) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription = "缩小",
                            tint = Color.White.copy(alpha = if (canZoomOut) 0.85f else 0.3f)
                        )
                    }
                    Slider(
                        value = transform.zoom.coerceIn(
                            AvatarCropGeometry.MIN_ZOOM,
                            AvatarCropGeometry.MAX_ZOOM
                        ),
                        onValueChange = updateZoom,
                        valueRange = AvatarCropGeometry.MIN_ZOOM..AvatarCropGeometry.MAX_ZOOM,
                        enabled = canInteract,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    val canZoomIn = canInteract && transform.zoom < AvatarCropGeometry.MAX_ZOOM
                    IconButton(
                        onClick = { updateZoom(transform.zoom + 0.25f) },
                        enabled = canZoomIn
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "放大",
                            tint = Color.White.copy(alpha = if (canZoomIn) 0.85f else 0.3f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !saving,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.32f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("取消", color = Color.White.copy(alpha = 0.85f))
                    }
                    Button(
                        onClick = {
                            val image = bitmap
                            if (image == null || viewportSize.width <= 0 || saving) return@Button
                            val region = AvatarCropGeometry.cropRegion(
                                imageWidth = image.width,
                                imageHeight = image.height,
                                viewportSize = viewportSize.width.toFloat(),
                                transform = transform
                            )
                            saving = true
                            scope.launch {
                                val cropped = withContext(Dispatchers.IO) {
                                    AvatarCropProcessor.saveCropped(context, image, region)
                                }
                                saving = false
                                if (cropped != null) {
                                    onCropped(cropped)
                                } else {
                                    Toast.makeText(
                                        context,
                                        "头像保存失败，请重试",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        enabled = canInteract,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Primary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("完成")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun CropErrorState(onCancel: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.PhotoLibrary,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.5f),
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "这张图片无法读取",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "请换一张 JPG、PNG 或 HEIC 图片",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.62f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onCancel,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Primary,
                contentColor = Color.White
            )
        ) {
            Text("重新选择")
        }
    }
}

@Composable
private fun CropViewport(
    bitmap: Bitmap,
    transform: AvatarCropTransform,
    enabled: Boolean,
    onViewportSizeChanged: (IntSize) -> Unit,
    onTransform: (centroid: Offset, pan: Offset, zoomChange: Float) -> Unit
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val side = minOf(maxWidth - 8.dp, maxHeight - 8.dp).coerceAtLeast(1.dp)
        Canvas(
            modifier = Modifier
                .size(side)
                .clipToBounds()
                .background(CropSurface)
                .onSizeChanged(onViewportSizeChanged)
                .pointerInput(bitmap, enabled) {
                    if (!enabled) return@pointerInput
                    detectTransformGestures { centroid, pan, zoomChange, _ ->
                        onTransform(centroid, pan, zoomChange)
                    }
                }
        ) {
            val viewport = size.minDimension
            if (viewport <= 0f) return@Canvas
            val scale = AvatarCropGeometry.baseScale(
                imageWidth = bitmap.width,
                imageHeight = bitmap.height,
                viewportSize = viewport
            )
            val imageWidth = bitmap.width * scale
            val imageHeight = bitmap.height * scale
            val effectiveScale = scale * transform.zoom
            val left = (viewport - imageWidth * transform.zoom) / 2f + transform.offsetX
            val top = (viewport - imageHeight * transform.zoom) / 2f + transform.offsetY
            val dstWidth = max(1, (bitmap.width * effectiveScale).roundToInt())
            val dstHeight = max(1, (bitmap.height * effectiveScale).roundToInt())

            drawImage(
                image = imageBitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bitmap.width, bitmap.height),
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(dstWidth, dstHeight),
                filterQuality = FilterQuality.High
            )

            val gridColor = Color.White.copy(alpha = 0.22f)
            drawLine(gridColor, Offset(viewport / 3f, 0f), Offset(viewport / 3f, viewport))
            drawLine(gridColor, Offset(viewport * 2f / 3f, 0f), Offset(viewport * 2f / 3f, viewport))
            drawLine(gridColor, Offset(0f, viewport / 3f), Offset(viewport, viewport / 3f))
            drawLine(gridColor, Offset(0f, viewport * 2f / 3f), Offset(viewport, viewport * 2f / 3f))

            val borderWidth = 1.dp.toPx()
            drawRect(
                color = Color.White.copy(alpha = 0.7f),
                topLeft = Offset.Zero,
                size = size,
                style = Stroke(width = borderWidth)
            )

            val cornerLength = 18.dp.toPx()
            val cornerWidth = 3.dp.toPx()
            val cornerColor = Color.White
            listOf(
                Offset(0f, 0f) to Offset(1f, 1f),
                Offset(viewport, 0f) to Offset(-1f, 1f),
                Offset(0f, viewport) to Offset(1f, -1f),
                Offset(viewport, viewport) to Offset(-1f, -1f)
            ).forEach { (origin, direction) ->
                drawLine(
                    color = cornerColor,
                    start = origin,
                    end = origin + Offset(direction.x * cornerLength, 0f),
                    strokeWidth = cornerWidth
                )
                drawLine(
                    color = cornerColor,
                    start = origin,
                    end = origin + Offset(0f, direction.y * cornerLength),
                    strokeWidth = cornerWidth
                )
            }
        }
    }
}
