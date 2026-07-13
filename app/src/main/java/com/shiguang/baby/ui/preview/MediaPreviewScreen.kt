package com.shiguang.baby.ui.preview

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.ui.components.MediaTypeIcon
import com.shiguang.baby.ui.theme.Primary
import com.shiguang.baby.util.ShareHelper
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPreviewScreen(
    mediaId: Long,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var loadError by remember { mutableStateOf(false) }
    // 照片放大时关闭翻页，避免与缩放手势冲突
    var photoScale by remember { mutableFloatStateOf(1f) }
    // 方案 A：沉浸式全屏（隐藏顶栏+系统栏，不强制横屏）
    var isFullscreen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        items = ShiGuangApp.instance.mediaRepository.getAllMediaItemsOnce()
        loadError = items.isEmpty()
    }

    val initialPage = remember(items, mediaId) {
        items.indexOfFirst { it.id == mediaId }.takeIf { it >= 0 } ?: 0
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { items.size.coerceAtLeast(1) }
    )

    // 列表加载后定位到入口媒体
    LaunchedEffect(items, mediaId) {
        if (items.isEmpty()) return@LaunchedEffect
        val idx = items.indexOfFirst { it.id == mediaId }
        if (idx >= 0) {
            pagerState.scrollToPage(idx)
        }
        photoScale = 1f
    }

    // 翻页后重置缩放（不要在这里强制关全屏，否则按钮反馈会被冲掉）
    LaunchedEffect(pagerState.currentPage) {
        photoScale = 1f
    }

    val currentItem = items.getOrNull(pagerState.currentPage)
    val canPageSwipe = photoScale <= 1.05f && items.size > 1 && !isFullscreen
    val hasPrev = pagerState.currentPage > 0
    val hasNext = pagerState.currentPage < items.lastIndex

    fun goRelative(delta: Int) {
        if (items.size <= 1) return
        val target = (pagerState.currentPage + delta).coerceIn(0, items.lastIndex)
        if (target != pagerState.currentPage) {
            scope.launch {
                // 切页时退出全屏，避免状态串页
                isFullscreen = false
                pagerState.animateScrollToPage(target)
            }
        }
    }

    // 系统栏沉浸式：全屏隐藏，退出恢复
    DisposableEffect(isFullscreen) {
        val activity = context.findActivity()
        val window = activity?.window
        val controller = if (window != null) {
            WindowCompat.getInsetsController(window, view)
        } else {
            null
        }
        if (controller != null) {
            if (isFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // 返回键：全屏时先退出全屏，再退出预览
    BackHandler {
        if (isFullscreen) {
            isFullscreen = false
        } else {
            onBack()
        }
    }

    Scaffold(
        topBar = {
            if (!isFullscreen) {
                TopAppBar(
                    title = {
                        val title = when (currentItem?.mediaType) {
                            MediaType.PHOTO -> "照片"
                            MediaType.VIDEO -> "视频"
                            MediaType.AUDIO -> "音频"
                            null -> "预览"
                        }
                        val counter = if (items.isNotEmpty()) {
                            "  ${pagerState.currentPage + 1}/${items.size}"
                        } else {
                            ""
                        }
                        Text(title + counter)
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        // 明确的上一个/下一个，不依赖手势
                        if (items.size > 1) {
                            IconButton(
                                onClick = { goRelative(-1) },
                                enabled = hasPrev
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "上一个",
                                    tint = if (hasPrev) Color.White else Color.White.copy(alpha = 0.35f)
                                )
                            }
                            IconButton(
                                onClick = { goRelative(+1) },
                                enabled = hasNext
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "下一个",
                                    tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f)
                                )
                            }
                        }
                        // 视频全屏：顶栏常显
                        if (currentItem?.mediaType == MediaType.VIDEO) {
                            IconButton(onClick = { isFullscreen = true }) {
                                Icon(
                                    Icons.Default.Fullscreen,
                                    contentDescription = "全屏",
                                    tint = Color.White
                                )
                            }
                        }
                        val item = currentItem
                        if (item != null) {
                            IconButton(onClick = {
                                ShareHelper.shareUriString(
                                    context = context,
                                    uriString = item.uri,
                                    mimeType = item.mimeType,
                                    title = "分享"
                                )
                            }) {
                                Icon(Icons.Default.Share, contentDescription = "分享", tint = Color.White)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Black,
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    )
                )
            }
        },
        containerColor = Color.Black
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isFullscreen) Modifier else Modifier.padding(padding)
                )
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            when {
                items.isEmpty() && !loadError -> CircularProgressIndicator(color = Primary)
                loadError || items.isEmpty() -> {
                    Text("无法加载媒体", color = Color.White)
                }
                else -> {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        // 照片未放大时可左右滑；视频靠边缘热区/按钮切换
                        userScrollEnabled = canPageSwipe && currentItem?.mediaType == MediaType.PHOTO,
                        beyondViewportPageCount = 1,
                        key = { page -> items.getOrNull(page)?.id ?: page }
                    ) { page ->
                        val item = items[page]
                        val isCurrent = page == pagerState.currentPage
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            when (item.mediaType) {
                                MediaType.PHOTO -> ZoomableImage(
                                    uri = item.uri,
                                    enabled = isCurrent,
                                    onScaleChange = { scale ->
                                        if (isCurrent) photoScale = scale
                                    },
                                    // 照片未放大时支持上下滑切换
                                    onVerticalSwipe = if (isCurrent && canPageSwipe) {
                                        { dy ->
                                            when {
                                                dy < 0 -> goRelative(+1) // 上滑 → 下一条
                                                dy > 0 -> goRelative(-1) // 下滑 → 上一条
                                            }
                                        }
                                    } else {
                                        null
                                    }
                                )
                                MediaType.VIDEO, MediaType.AUDIO -> {
                                    if (isCurrent) {
                                        MediaPlayerBox(
                                            uri = item.uri,
                                            isAudio = item.mediaType == MediaType.AUDIO,
                                            isFullscreen = isFullscreen,
                                            onToggleFullscreen = {
                                                isFullscreen = !isFullscreen
                                            }
                                        )
                                    } else {
                                        PreviewPlaceholder(item)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 边缘热区必须是外层 Box 的直接子节点，才能用 align，并盖住 PlayerView
            if (items.isNotEmpty() && canPageSwipe) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(56.dp)
                        .edgeSwipe(horizontal = true) { goRelative(-1) }
                )
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(56.dp)
                        .edgeSwipe(horizontal = true) { goRelative(+1) }
                )
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(56.dp)
                        .edgeSwipe(horizontal = false) { goRelative(-1) }
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(56.dp)
                        .edgeSwipe(horizontal = false) { goRelative(+1) }
                )
            }

            // 视频常驻：上一个/下一个 + 全屏，避免手势被播放器吞掉
            if (items.isNotEmpty() && (currentItem?.mediaType == MediaType.VIDEO || isFullscreen)) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (isFullscreen) 28.dp else 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (items.size > 1 && !isFullscreen) {
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            CircleActionButton(
                                enabled = hasPrev,
                                onClick = { goRelative(-1) }
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowUp,
                                    contentDescription = "上一个",
                                    tint = Color.White
                                )
                            }
                            CircleActionButton(
                                enabled = hasNext,
                                onClick = { goRelative(+1) }
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    contentDescription = "下一个",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                    if (currentItem?.mediaType == MediaType.VIDEO) {
                        CircleActionButton(
                            enabled = true,
                            onClick = { isFullscreen = !isFullscreen },
                            background = Primary.copy(alpha = 0.92f)
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) {
                                    Icons.Default.FullscreenExit
                                } else {
                                    Icons.Default.Fullscreen
                                },
                                contentDescription = if (isFullscreen) "退出全屏" else "全屏",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            if (isFullscreen) {
                IconButton(
                    onClick = { isFullscreen = false },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FullscreenExit,
                        contentDescription = "退出全屏",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun CircleActionButton(
    enabled: Boolean,
    onClick: () -> Unit,
    background: Color = Color.Black.copy(alpha = 0.45f),
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (enabled) background else background.copy(alpha = 0.2f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * 边缘热区滑动：水平热区识别左右滑，垂直热区识别上下滑。
 * 盖在 PlayerView 上时仍可切换，不依赖 Pager 是否收到手势。
 */
private fun Modifier.edgeSwipe(
    horizontal: Boolean,
    onSwipe: () -> Unit
): Modifier = pointerInput(horizontal) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var totalX = 0f
        var totalY = 0f
        var triggered = false
        do {
            val event = awaitPointerEvent()
            event.changes.forEach { change ->
                if (change.pressed) {
                    totalX += change.positionChange().x
                    totalY += change.positionChange().y
                    // 方向明确后消费，避免和底层控件打架
                    val dominantHorizontal = abs(totalX) > abs(totalY)
                    if (horizontal && dominantHorizontal && abs(totalX) > 36f) {
                        change.consume()
                    } else if (!horizontal && !dominantHorizontal && abs(totalY) > 36f) {
                        change.consume()
                    }
                }
            }
            if (!triggered) {
                if (horizontal && abs(totalX) > 72f && abs(totalX) > abs(totalY)) {
                    triggered = true
                    onSwipe()
                } else if (!horizontal && abs(totalY) > 72f && abs(totalY) > abs(totalX)) {
                    triggered = true
                    onSwipe()
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
private fun PreviewPlaceholder(item: MediaItem) {
    when (item.mediaType) {
        MediaType.AUDIO -> {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MediaTypeIcon(
                    mediaType = MediaType.AUDIO,
                    modifier = Modifier.size(72.dp),
                    contentDescription = "音频"
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text("音频", color = Color.White.copy(alpha = 0.7f))
            }
        }
        else -> {
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun ZoomableImage(
    uri: String,
    enabled: Boolean,
    onScaleChange: (Float) -> Unit,
    onVerticalSwipe: ((Float) -> Unit)? = null
) {
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offsetX by remember(uri) { mutableFloatStateOf(0f) }
    var offsetY by remember(uri) { mutableFloatStateOf(0f) }

    LaunchedEffect(enabled) {
        if (!enabled) {
            scale = 1f
            offsetX = 0f
            offsetY = 0f
            onScaleChange(1f)
        }
    }

    AsyncImage(
        model = uri,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            // 未放大时：单指上下滑切换；双指/放大后走缩放平移
            .pointerInput(uri, enabled, scale) {
                if (!enabled) return@pointerInput
                if (scale <= 1.05f && onVerticalSwipe != null) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var totalX = 0f
                        var totalY = 0f
                        var multiTouch = false
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                multiTouch = true
                            }
                            event.changes.forEach { change ->
                                if (change.pressed) {
                                    totalX += change.positionChange().x
                                    totalY += change.positionChange().y
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        // 单指、纵向为主 → 切换
                        if (!multiTouch && abs(totalY) > 90f && abs(totalY) > abs(totalX) * 1.2f) {
                            onVerticalSwipe(totalY)
                        }
                    }
                }
            }
            .pointerInput(uri, enabled) {
                if (!enabled) return@pointerInput
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                    // 未放大且几乎无 zoom 时，不抢水平滑动（交给 Pager/边缘热区）
                    if (scale <= 1.05f && newScale <= 1.05f && abs(zoom - 1f) < 0.01f) {
                        return@detectTransformGestures
                    }
                    scale = newScale
                    onScaleChange(newScale)
                    if (newScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offsetX
                translationY = offsetY
            }
    )
}

@Composable
private fun MediaPlayerBox(
    uri: String,
    isAudio: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerViewRef = remember { arrayOfNulls<PlayerView>(1) }
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoMediaItem.fromUri(Uri.parse(uri)))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> Unit
                Lifecycle.Event.ON_STOP -> player.pause()
                Lifecycle.Event.ON_DESTROY -> {
                    playerViewRef[0]?.player = null
                    player.release()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerViewRef[0]?.let { view ->
                view.player = null
                playerViewRef[0] = null
            }
            player.pause()
            player.clearMediaItems()
            player.release()
        }
    }

    if (isAudio) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MediaTypeIcon(
                mediaType = MediaType.AUDIO,
                modifier = Modifier.size(96.dp),
                contentDescription = "音频"
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text("音频播放中", color = Color.White)
            Spacer(modifier = Modifier.height(16.dp))
            AndroidView(
                factory = { ctx ->
                    createPlayerView(ctx, player).also { playerViewRef[0] = it }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                    playerViewRef[0] = view
                    view.resizeMode = if (isFullscreen) {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                onRelease = { view ->
                    if (playerViewRef[0] === view) playerViewRef[0] = null
                    view.player = null
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            )
        }
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    createPlayerView(ctx, player).also { playerViewRef[0] = it }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                    playerViewRef[0] = view
                    // 全屏时铺满可用区域
                    view.layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                onRelease = { view ->
                    if (playerViewRef[0] === view) playerViewRef[0] = null
                    view.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
            // 右下角常驻全屏按钮（不依赖 Exo 控制条）
            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
            ) {
                Icon(
                    imageVector = if (isFullscreen) {
                        Icons.Default.FullscreenExit
                    } else {
                        Icons.Default.Fullscreen
                    },
                    contentDescription = if (isFullscreen) "退出全屏" else "全屏",
                    tint = Color.White
                )
            }
        }
    }
}

/** 使用 texture_view 布局，避免 SurfaceView 独立图层在返回导航时残留最后一帧 */
private fun createPlayerView(
    context: Context,
    player: ExoPlayer
): PlayerView {
    return (android.view.LayoutInflater.from(context)
        .inflate(com.shiguang.baby.R.layout.player_view, null) as PlayerView).apply {
        this.player = player
        useController = true
        controllerShowTimeoutMs = 3000
        controllerHideOnTouch = true
        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        setShutterBackgroundColor(android.graphics.Color.BLACK)
        setKeepContentOnPlayerReset(false)
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
