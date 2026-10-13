@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.shiguang.baby.ui.preview

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.MotionEvent
import android.net.Uri
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.shiguang.baby.R
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.playback.MotionPhotoDataSource
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MotionPhotoParser
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.ui.components.MediaTypeIcon
import com.shiguang.baby.ui.theme.Primary
import com.shiguang.baby.util.ShareHelper
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    // 沉浸式全屏：隐藏顶栏 + 系统栏 + 横屏
    var isFullscreen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        items = ShiGuangApp.instance.mediaRepository.getAllMediaItemsOnce()
        loadError = items.isEmpty()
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
        isFullscreen = false
    }

    // 翻页后重置缩放；退出全屏避免串页
    LaunchedEffect(pagerState.currentPage) {
        photoScale = 1f
        isFullscreen = false
    }

    val currentItem = items.getOrNull(pagerState.currentPage)
    // 实况照片补救：导入时若未识别出内嵌视频（旧数据 / 解析失败），打开详情页时重新解析
    var recheckedMotionIds by remember { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(currentItem?.id) {
        val item = currentItem ?: return@LaunchedEffect
        if (item.mediaType != MediaType.PHOTO || item.motionVideoOffset != null) return@LaunchedEffect
        if (item.id in recheckedMotionIds) return@LaunchedEffect
        recheckedMotionIds = recheckedMotionIds + item.id
        val parsed = withContext(Dispatchers.IO) {
            val file = MediaFileHelper.resolveFile(context, Uri.parse(item.uri))
            if (file != null) runCatching { MotionPhotoParser.parse(file, item.mimeType) }.getOrNull() else null
        }
        if (parsed != null) {
            items = items.map {
                if (it.id == item.id) it.copy(motionVideoOffset = parsed.offset, motionVideoLength = parsed.length) else it
            }
            withContext(Dispatchers.IO) {
                ShiGuangApp.instance.mediaRepository.updateMotionOffset(item.id, parsed.offset, parsed.length)
            }
        }
    }
    // 仅上下滑；照片放大或全屏时禁用
    val canPageSwipe = photoScale <= 1.05f && items.size > 1 && !isFullscreen

    fun goRelative(delta: Int) {
        if (!canPageSwipe || items.isEmpty()) return
        val target = (pagerState.currentPage + delta).coerceIn(0, items.lastIndex)
        if (target != pagerState.currentPage) {
            scope.launch { pagerState.animateScrollToPage(target) }
        }
    }

    val activity = context.findActivity()
    val insetsController = activity?.window?.let { window ->
        WindowCompat.getInsetsController(window, view)
    }

    // 全屏状态只负责切换方向和系统栏；不能把它作为 DisposableEffect key，
    // 否则每次进入全屏都会先执行旧 effect 的竖屏清理，造成方向请求互相竞争。
    LaunchedEffect(activity, isFullscreen) {
        applyFullscreenChrome(activity, insetsController, isFullscreen)
    }

    // 仅在真正离开预览页时恢复界面，横竖屏配置变化不会触发这一清理。
    DisposableEffect(activity, view) {
        onDispose {
            applyFullscreenChrome(activity, insetsController, fullscreen = false)
        }
    }

    // 返回键：全屏先退出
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
                .then(if (isFullscreen) Modifier else Modifier.padding(padding))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            when {
                items.isEmpty() && !loadError -> CircularProgressIndicator(color = Primary)
                loadError || items.isEmpty() -> {
                    Text("无法加载媒体", color = Color.White)
                }
                else -> {
                    // 只做上下滑切换，无左右、无箭头按钮
                    VerticalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        // 翻页统一走 goRelative，避免与缩放/播放器抢手势
                        userScrollEnabled = false,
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
                                MediaType.PHOTO -> {
                                    if (item.motionVideoOffset != null) {
                                        LivePhotoView(
                                            uri = item.uri,
                                            offset = item.motionVideoOffset,
                                            length = item.motionVideoLength,
                                            thumbnailUri = item.thumbnailUri,
                                            enabled = isCurrent,
                                            pageSwipeEnabled = canPageSwipe && isCurrent,
                                            onPagePrev = { goRelative(-1) },
                                            onPageNext = { goRelative(+1) }
                                        )
                                    } else {
                                        ZoomableImage(
                                            uri = item.uri,
                                            enabled = isCurrent,
                                            pageSwipeEnabled = canPageSwipe && isCurrent,
                                            onScaleChange = { scale ->
                                                if (isCurrent) photoScale = scale
                                            },
                                            onPagePrev = { goRelative(-1) },
                                            onPageNext = { goRelative(+1) }
                                        )
                                    }
                                }
                                MediaType.VIDEO, MediaType.AUDIO -> {
                                    if (isCurrent) {
                                        MediaPlayerBox(
                                            uri = item.uri,
                                            mimeType = item.mimeType,
                                            isAudio = item.mediaType == MediaType.AUDIO,
                                            isFullscreen = isFullscreen,
                                            onFullscreenChange = { isFullscreen = it },
                                            pageSwipeEnabled = canPageSwipe && isCurrent,
                                            onPagePrev = { goRelative(-1) },
                                            onPageNext = { goRelative(+1) }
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

            // 底部备注字幕：纯展示不拦截手势，视频横屏沉浸模式下隐藏
            val note = currentItem?.note?.trim().orEmpty()
            if (note.isNotEmpty() && !isFullscreen) {
                NoteCaption(
                    note = note,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            }
        }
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
private fun NoteCaption(
    note: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                )
            )
            .padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 12.dp)
    ) {
        Text(
            text = note,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ZoomableImage(
    uri: String,
    enabled: Boolean,
    pageSwipeEnabled: Boolean,
    onScaleChange: (Float) -> Unit,
    onPagePrev: () -> Unit,
    onPageNext: () -> Unit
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
            .pointerInput(uri, enabled, pageSwipeEnabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var totalX = 0f
                    var totalY = 0f
                    var handledAsZoom = false
                    do {
                        val event = awaitPointerEvent()
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val pointerCount = event.changes.count { it.pressed }
                        val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                        val isPinch = pointerCount >= 2 && abs(zoomChange - 1f) > 0.01f
                        val isZoomed = scale > 1.05f || newScale > 1.05f

                        if (isZoomed || isPinch) {
                            handledAsZoom = true
                            scale = newScale
                            onScaleChange(newScale)
                            if (newScale > 1f) {
                                offsetX += panChange.x
                                offsetY += panChange.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                            event.changes.fastForEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } else {
                            // 未放大单指：累计位移，抬手后触发上下翻页
                            event.changes.forEach { change ->
                                if (change.pressed) {
                                    totalX += change.positionChange().x
                                    totalY += change.positionChange().y
                                }
                            }
                        }
                    } while (event.changes.fastAny { it.pressed })

                    if (
                        !handledAsZoom &&
                        pageSwipeEnabled &&
                        scale <= 1.05f &&
                        abs(totalY) > 90f &&
                        abs(totalY) > abs(totalX) * 1.15f
                    ) {
                        if (totalY < 0) onPageNext() else onPagePrev()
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
    mimeType: String,
    isAudio: Boolean,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    pageSwipeEnabled: Boolean,
    onPagePrev: () -> Unit,
    onPageNext: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerViewRef = remember { arrayOfNulls<PlayerView>(1) }
    val playbackUri = remember(uri) { MediaFileHelper.readableUri(context, uri) }
    val player = remember(playbackUri, mimeType) {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(
                if (isAudio) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE
            )
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                val mediaItem = ExoMediaItem.Builder()
                    .setUri(playbackUri)
                    .apply {
                        if (mimeType.isNotBlank()) setMimeType(mimeType)
                    }
                    .build()
                setMediaItem(mediaItem)
                prepare()
                playWhenReady = true
            }
    }

    DisposableEffect(lifecycleOwner, player) {
        var resumeAfterLifecyclePause = false
        var released = false
        fun releaseOnce() {
            if (released) return
            released = true
            playerViewRef[0]?.let { view ->
                unbindPlayerControls(view, player)
                view.player = null
                playerViewRef[0] = null
            }
            try {
                player.pause()
                player.clearMediaItems()
                player.release()
            } catch (_: Exception) {
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    // 仅系统切后台时记录续播；用户已暂停则回前台保持暂停
                    resumeAfterLifecyclePause = player.isPlaying || player.playWhenReady
                    if (!player.isPlaying && !player.playWhenReady) {
                        resumeAfterLifecyclePause = false
                    }
                    player.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (resumeAfterLifecyclePause && !released) {
                        player.play()
                        resumeAfterLifecyclePause = false
                    }
                }
                Lifecycle.Event.ON_DESTROY -> releaseOnce()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            releaseOnce()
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
                    createPlayerView(
                        context = ctx,
                        player = player,
                        isFullscreen = isFullscreen,
                        onFullscreenChange = onFullscreenChange,
                        showVideoExtras = false,
                        pageSwipeEnabled = pageSwipeEnabled,
                        onPagePrev = onPagePrev,
                        onPageNext = onPageNext
                    ).also { playerViewRef[0] = it }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                    playerViewRef[0] = view
                    bindPlayerControls(
                        playerView = view,
                        player = player,
                        isFullscreen = isFullscreen,
                        onFullscreenChange = onFullscreenChange,
                        showVideoExtras = false,
                        pageSwipeEnabled = pageSwipeEnabled,
                        onPagePrev = onPagePrev,
                        onPageNext = onPageNext
                    )
                },
                onRelease = { view ->
                    unbindPlayerControls(view, player)
                    if (playerViewRef[0] === view) playerViewRef[0] = null
                    view.player = null
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            )
        }
    } else {
        AndroidView(
            factory = { ctx ->
                createPlayerView(
                    context = ctx,
                    player = player,
                    isFullscreen = isFullscreen,
                    onFullscreenChange = onFullscreenChange,
                    showVideoExtras = true,
                    pageSwipeEnabled = pageSwipeEnabled,
                    onPagePrev = onPagePrev,
                    onPageNext = onPageNext
                ).also { playerViewRef[0] = it }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                playerViewRef[0] = view
                view.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                bindPlayerControls(
                    playerView = view,
                    player = player,
                    isFullscreen = isFullscreen,
                    onFullscreenChange = onFullscreenChange,
                    showVideoExtras = true,
                    pageSwipeEnabled = pageSwipeEnabled,
                    onPagePrev = onPagePrev,
                    onPageNext = onPageNext
                )
            },
            onRelease = { view ->
                unbindPlayerControls(view, player)
                if (playerViewRef[0] === view) playerViewRef[0] = null
                view.player = null
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** 使用 texture_view 布局，避免 SurfaceView 独立图层在返回导航时残留最后一帧 */
private fun createPlayerView(
    context: Context,
    player: ExoPlayer,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    showVideoExtras: Boolean,
    pageSwipeEnabled: Boolean,
    onPagePrev: () -> Unit,
    onPageNext: () -> Unit
): PlayerView {
    return (android.view.LayoutInflater.from(context)
        .inflate(R.layout.player_view, null) as PlayerView).apply {
        this.player = player
        useController = true
        // 控制条显隐/超时统一由 bindPlayerControls 按方向设置；
        // 这里不能先 showController()，已可见时后续 show 不会重置隐藏定时器
        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        setShutterBackgroundColor(android.graphics.Color.BLACK)
        setKeepContentOnPlayerReset(false)
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        bindPlayerControls(
            playerView = this,
            player = player,
            isFullscreen = isFullscreen,
            onFullscreenChange = onFullscreenChange,
            showVideoExtras = showVideoExtras,
            pageSwipeEnabled = pageSwipeEnabled,
            onPagePrev = onPagePrev,
            onPageNext = onPageNext
        )
    }
}

private const val TAG_PLAYER_LISTENER = 0x51A60001
private const val TAG_CONTROL_CALLBACKS = 0x51A60002
private const val TAG_TOUCH_LISTENER_BOUND = 0x51A60003
private const val TAG_BOUND_PLAYER = 0x51A60004

private data class PlayerControlCallbacks(
    val onFullscreenChange: (Boolean) -> Unit,
    val pageSwipeEnabled: Boolean,
    val onPagePrev: () -> Unit,
    val onPageNext: () -> Unit,
    val tapTogglesPlayback: Boolean
)

@SuppressLint("ClickableViewAccessibility")
private fun bindPlayerControls(
    playerView: PlayerView,
    player: ExoPlayer,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    showVideoExtras: Boolean,
    pageSwipeEnabled: Boolean,
    onPagePrev: () -> Unit,
    onPageNext: () -> Unit
) {
    @Suppress("UNCHECKED_CAST")
    val boundPlayer = playerView.getTag(TAG_BOUND_PLAYER) as? ExoPlayer
    if (boundPlayer !== player) {
        if (boundPlayer != null) unbindPlayerControls(playerView, boundPlayer)
        playerView.setTag(TAG_BOUND_PLAYER, player)
    }

    val playPauseBtn = playerView.findViewById<ImageButton?>(R.id.btn_play_pause)
    val muteBtn = playerView.findViewById<ImageButton?>(R.id.btn_mute)
    val fullscreenBtn = playerView.findViewById<ImageButton?>(R.id.btn_fullscreen)

    // 竖屏走抖音式：无播放/静音按钮、轻触播放/暂停、控制条常驻；横屏保留完整按钮和渐隐
    val immersiveTouchControls = !isFullscreen
    playPauseBtn?.visibility =
        if (immersiveTouchControls) android.view.View.GONE else android.view.View.VISIBLE
    // 音频预览隐藏静音/全屏
    muteBtn?.visibility =
        if (showVideoExtras && !immersiveTouchControls) android.view.View.VISIBLE
        else android.view.View.GONE
    fullscreenBtn?.visibility =
        if (showVideoExtras) android.view.View.VISIBLE else android.view.View.GONE
    // 竖屏时间文字与底部备注字幕同位冲突，抖音式也不展示，一并隐藏
    val timeViews = listOfNotNull(
        playerView.findViewById<android.view.View?>(androidx.media3.ui.R.id.exo_position),
        playerView.findViewById<android.view.View?>(R.id.time_separator),
        playerView.findViewById<android.view.View?>(androidx.media3.ui.R.id.exo_duration)
    )
    timeViews.forEach {
        it.visibility =
            if (immersiveTouchControls) android.view.View.GONE else android.view.View.VISIBLE
    }

    // Media3 中 0 不是"常驻"而是立即隐藏，用超大值让控制条竖屏常驻
    playerView.controllerShowTimeoutMs =
        if (immersiveTouchControls) Int.MAX_VALUE else 3000
    playerView.controllerHideOnTouch = !immersiveTouchControls
    playerView.showController()

    playPauseBtn?.setOnClickListener {
        togglePlayback(player, playerView)
        playerView.showController()
    }

    muteBtn?.setOnClickListener {
        val muted = player.volume > 0f
        player.volume = if (muted) 0f else 1f
        updateMuteIcon(muteBtn, player.volume <= 0f)
        playerView.showController()
    }

    playerView.setTag(
        TAG_CONTROL_CALLBACKS,
        PlayerControlCallbacks(
            onFullscreenChange = onFullscreenChange,
            pageSwipeEnabled = pageSwipeEnabled,
            onPagePrev = onPagePrev,
            onPageNext = onPageNext,
            tapTogglesPlayback = immersiveTouchControls
        )
    )
    fullscreenBtn?.setOnClickListener {
        val callbacks = playerView.getTag(TAG_CONTROL_CALLBACKS) as? PlayerControlCallbacks
        val entering = fullscreenBtn.tag != true
        callbacks?.onFullscreenChange?.invoke(entering)
        playerView.showController()
    }
    fullscreenBtn?.tag = isFullscreen
    updateFullscreenIcon(fullscreenBtn, isFullscreen)
    updateMuteIcon(muteBtn, player.volume <= 0f)
    updatePlayPauseIcons(playerView, player)

    if (playerView.getTag(TAG_TOUCH_LISTENER_BOUND) != true) {
        var downX = 0f
        var downY = 0f
        var multiTouch = false
        val tapSlop = ViewConfiguration.get(playerView.context).scaledTouchSlop.toFloat()
        playerView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    multiTouch = false
                    false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // 多指是缩放等其他手势，不算轻触
                    multiTouch = true
                    false
                }
                MotionEvent.ACTION_UP -> {
                    val callbacks =
                        playerView.getTag(TAG_CONTROL_CALLBACKS) as? PlayerControlCallbacks
                    val totalX = event.x - downX
                    val totalY = event.y - downY
                    val delta = MediaPlaybackPolicy.verticalPageDelta(
                        totalX = totalX,
                        totalY = totalY
                    )
                    if (callbacks?.pageSwipeEnabled == true && delta != 0) {
                        if (delta < 0) callbacks.onPagePrev() else callbacks.onPageNext()
                        true
                    } else if (
                        callbacks?.tapTogglesPlayback == true &&
                        MediaPlaybackPolicy.isTap(
                            totalX = totalX,
                            totalY = totalY,
                            slop = tapSlop,
                            multiTouch = multiTouch
                        )
                    ) {
                        // 抖音式轻触：切换播放/暂停；消费事件避免 Media3 切换控制条
                        val boundPlayer = playerView.getTag(TAG_BOUND_PLAYER) as? ExoPlayer
                        if (boundPlayer != null) {
                            togglePlayback(boundPlayer, playerView)
                            true
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
        playerView.setTag(TAG_TOUCH_LISTENER_BOUND, true)
    }

    // 只挂一次 Player.Listener，避免 update 重复 addListener
    @Suppress("UNCHECKED_CAST")
    var listener = playerView.getTag(TAG_PLAYER_LISTENER) as? Player.Listener
    if (listener == null) {
        listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playerView.keepScreenOn = isPlaying
                updatePlayPauseIcons(playerView, player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY) {
                    playerView.setCustomErrorMessage(null)
                }
                updatePlayPauseIcons(playerView, player)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updatePlayPauseIcons(playerView, player)
            }

            override fun onPlayerError(error: PlaybackException) {
                playerView.setCustomErrorMessage("媒体无法播放")
                updatePlayPauseIcons(playerView, player)
            }

            override fun onVolumeChanged(volume: Float) {
                val btn = playerView.findViewById<ImageButton?>(R.id.btn_mute)
                updateMuteIcon(btn, volume <= 0f)
            }
        }
        player.addListener(listener)
        playerView.setTag(TAG_PLAYER_LISTENER, listener)
    }
    playerView.keepScreenOn = player.isPlaying
}

private fun unbindPlayerControls(playerView: PlayerView, player: ExoPlayer) {
    @Suppress("UNCHECKED_CAST")
    val listener = playerView.getTag(TAG_PLAYER_LISTENER) as? Player.Listener
    @Suppress("UNCHECKED_CAST")
    val boundPlayer = playerView.getTag(TAG_BOUND_PLAYER) as? ExoPlayer
    if (listener != null) {
        (boundPlayer ?: player).removeListener(listener)
        playerView.setTag(TAG_PLAYER_LISTENER, null)
    }
    playerView.setTag(TAG_BOUND_PLAYER, null)
    playerView.keepScreenOn = false
    playerView.setOnTouchListener(null)
    playerView.setTag(TAG_CONTROL_CALLBACKS, null)
    playerView.setTag(TAG_TOUCH_LISTENER_BOUND, null)
}

private fun applyFullscreenChrome(
    activity: Activity?,
    insetsController: WindowInsetsControllerCompat?,
    fullscreen: Boolean
) {
    if (activity == null) return
    if (fullscreen) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        insetsController?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    } else {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        insetsController?.show(WindowInsetsCompat.Type.systemBars())
    }
}

private fun togglePlayback(player: ExoPlayer, playerView: PlayerView) {
    when {
        player.playerError != null -> {
            player.prepare()
            player.play()
        }
        MediaPlaybackPolicy.shouldRestart(player.playbackState) -> {
            player.seekToDefaultPosition()
            player.play()
        }
        MediaPlaybackPolicy.shouldPauseOnToggle(
            playbackState = player.playbackState,
            playWhenReady = player.playWhenReady
        ) -> player.pause()
        else -> player.play()
    }
    updatePlayPauseIcons(playerView, player)
}

private fun updatePlayPauseIcons(playerView: PlayerView, player: Player) {
    val bottom = playerView.findViewById<ImageButton?>(R.id.btn_play_pause)
    val center = playerView.findViewById<ImageButton?>(androidx.media3.ui.R.id.exo_play_pause)
    val showPause = MediaPlaybackPolicy.shouldShowPauseIcon(
        playbackState = player.playbackState,
        playWhenReady = player.playWhenReady,
        playbackSuppressionReason = player.playbackSuppressionReason
    )
    val icon = if (showPause) R.drawable.ic_player_pause else R.drawable.ic_player_play
    val desc = if (showPause) "暂停" else "播放"
    bottom?.setImageResource(icon)
    bottom?.contentDescription = desc
    // 中心按钮尽量同步（Media3 也会自己更新，这里兜底）
    center?.setImageResource(icon)
    center?.contentDescription = desc
}

private fun updateMuteIcon(button: ImageButton?, muted: Boolean) {
    if (button == null) return
    button.setImageResource(
        if (muted) R.drawable.ic_player_volume_off else R.drawable.ic_player_volume_on
    )
    button.contentDescription = if (muted) "取消静音" else "静音"
}

private fun updateFullscreenIcon(button: ImageButton?, fullscreen: Boolean) {
    if (button == null) return
    button.setImageResource(
        if (fullscreen) R.drawable.ic_player_fullscreen_exit else R.drawable.ic_player_fullscreen
    )
    button.contentDescription = if (fullscreen) "退出全屏" else "全屏"
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * 实况照片视图：默认显示静帧封面，长按播放内嵌短视频，松手停。
 * 内嵌 MP4 通过 [MotionPhotoDataSource] 按字节区间从主文件读取，
 * ExoPlayer 包装在 DefaultDataSource（可处理 content:// URI）之上。
 */
@Composable
private fun LivePhotoView(
    uri: String,
    offset: Long,
    length: Long?,
    thumbnailUri: String?,
    enabled: Boolean,
    pageSwipeEnabled: Boolean,
    onPagePrev: () -> Unit,
    onPageNext: () -> Unit
) {
    val context = LocalContext.current
    var isPlaying by remember(uri) { mutableStateOf(false) }
    val playerRef = remember(uri) { arrayOfNulls<ExoPlayer>(1) }
    var playError by remember(uri) { mutableStateOf<String?>(null) }

    fun ensurePlayer() {
        if (playerRef[0] != null) return
        val videoLen = length ?: C.LENGTH_UNSET.toLong()
        val dsFactory = MotionPhotoDataSource.Factory(
            DefaultDataSource.Factory(context),
            offset,
            videoLen
        )
        // 优先用 file:// 直接读文件：FileDataSource 支持真随机定位（lseek），
        // 避免 content:// + DefaultDataSource 对几 MB 偏移做 skip 不可靠导致 ExoPlayer 读不到 MP4。
        val resolvedFile = MediaFileHelper.resolveFile(context, Uri.parse(uri))
        val playbackUri = if (resolvedFile != null) Uri.fromFile(resolvedFile) else Uri.parse(uri)
        playerRef[0] = ExoPlayer.Builder(context)
            .setMediaSourceFactory(ProgressiveMediaSource.Factory(dsFactory))
            .build()
            .apply {
                setMediaItem(ExoMediaItem.Builder().setUri(playbackUri).build())
                prepare()
                volume = 0f
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        val msg = error.message ?: error.toString()
                        playError = msg
                        android.widget.Toast.makeText(context, "实况播放失败：$msg", android.widget.Toast.LENGTH_LONG).show()
                        android.util.Log.e("LivePhoto", "playback failed", error)
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        val name = when (state) {
                            Player.STATE_IDLE -> "IDLE"
                            Player.STATE_BUFFERING -> "BUFFERING"
                            Player.STATE_READY -> "READY"
                            Player.STATE_ENDED -> "ENDED"
                            else -> "?$state"
                        }
                        android.widget.Toast.makeText(context, "实况：$name", android.widget.Toast.LENGTH_SHORT).show()
                        if (state == Player.STATE_ENDED) {
                            playerRef[0]?.playWhenReady = false
                            isPlaying = false
                        }
                    }
                })
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(uri, enabled) {
                if (!enabled) return@pointerInput
                // 长按播放：detectTapGestures 内部用定时器驱动 onLongPress，不依赖 MOVE 事件。
                // 原 do-while 靠 awaitPointerEvent 推进，手指静止时无 MOVE → 阻塞 → 400ms 超时只在
                // 松手 UP 事件才检查 → 触发后立刻被松手逻辑重置 → 视频没机会播（真机症状）。
                detectTapGestures(
                    onLongPress = {
                        ensurePlayer()
                        playerRef[0]?.let {
                            it.seekTo(0)
                            it.playWhenReady = true
                        }
                        isPlaying = true
                    }
                )
            }
            .pointerInput(uri, pageSwipeEnabled) {
                if (!pageSwipeEnabled) return@pointerInput
                var totalY = 0f
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount -> totalY += dragAmount },
                    onDragEnd = {
                        if (abs(totalY) > 90f) {
                            if (totalY < 0) onPageNext() else onPagePrev()
                        }
                        totalY = 0f
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // 静帧封面（始终在最底层）
        AsyncImage(
            model = thumbnailUri ?: uri,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        // 视频层（播放时叠加）
        if (isPlaying && enabled) {
            val p = playerRef[0]
            if (p != null) {
                AndroidView(
                    factory = { ctx ->
                        // 复用 player_view.xml（surface_type=texture_view）：SurfaceView 在 Compose
                        // AndroidView 里会打孔穿透，部分真机视频不渲染且盖住底部报错文字。
                        (android.view.LayoutInflater.from(ctx).inflate(R.layout.player_view, null) as PlayerView).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                            this.player = p
                        }
                    },
                    update = { it.player = p },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 底部提示：播放失败显示原因（无 logcat 也能定位），否则长按提示
        val bottomHint = when {
            playError != null -> "实况播放失败：$playError"
            !isPlaying -> "长按查看实况"
            else -> null
        }
        if (bottomHint != null) {
            Text(
                text = bottomHint,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp, start = 16.dp, end = 16.dp)
                    .background(Color.Black.copy(alpha = if (playError != null) 0.6f else 0.42f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }

    DisposableEffect(uri) {
        onDispose {
            playerRef[0]?.release()
            playerRef[0] = null
        }
    }
}
