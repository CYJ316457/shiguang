package com.shiguang.baby.ui.preview

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.shiguang.baby.R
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
                                MediaType.PHOTO -> ZoomableImage(
                                    uri = item.uri,
                                    enabled = isCurrent,
                                    pageSwipeEnabled = canPageSwipe && isCurrent,
                                    onScaleChange = { scale ->
                                        if (isCurrent) photoScale = scale
                                    },
                                    onPagePrev = { goRelative(-1) },
                                    onPageNext = { goRelative(+1) }
                                )
                                MediaType.VIDEO, MediaType.AUDIO -> {
                                    if (isCurrent) {
                                        MediaPlayerBox(
                                            uri = item.uri,
                                            isAudio = item.mediaType == MediaType.AUDIO,
                                            isFullscreen = isFullscreen,
                                            onFullscreenChange = { isFullscreen = it }
                                        )
                                    } else {
                                        PreviewPlaceholder(item)
                                    }
                                }
                            }
                        }
                    }

                    // 视频/音频：透明覆盖层接收上下滑（PlayerView 会吞手势）
                    // 底部控制条区域留空，方便点进度条/播放
                    if (
                        canPageSwipe &&
                        (currentItem?.mediaType == MediaType.VIDEO ||
                            currentItem?.mediaType == MediaType.AUDIO)
                    ) {
                        val bottomPad =
                            if (currentItem?.mediaType == MediaType.VIDEO) 88.dp else 0.dp
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = bottomPad)
                                .verticalPageSwipe(
                                    onPrev = { goRelative(-1) }, // 下滑 → 上一条
                                    onNext = { goRelative(+1) }  // 上滑 → 下一条
                                )
                        )
                    }
                }
            }
        }
    }
}

/** 上下滑翻页（用于视频覆盖层，避免 PlayerView 吞手势） */
private fun Modifier.verticalPageSwipe(
    onPrev: () -> Unit,
    onNext: () -> Unit
): Modifier = pointerInput(onPrev, onNext) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var totalX = 0f
        var totalY = 0f
        do {
            val event = awaitPointerEvent()
            event.changes.forEach { change ->
                if (change.pressed) {
                    totalX += change.positionChange().x
                    totalY += change.positionChange().y
                    if (abs(totalY) > abs(totalX) && abs(totalY) > 24f) {
                        change.consume()
                    }
                }
            }
        } while (event.changes.any { it.pressed })
        if (abs(totalY) > 90f && abs(totalY) > abs(totalX) * 1.15f) {
            if (totalY < 0) onNext() else onPrev()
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
    isAudio: Boolean,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit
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
                        showVideoExtras = false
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
                        showVideoExtras = false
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
                    showVideoExtras = true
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
                    showVideoExtras = true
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
    showVideoExtras: Boolean
): PlayerView {
    return (android.view.LayoutInflater.from(context)
        .inflate(R.layout.player_view, null) as PlayerView).apply {
        this.player = player
        useController = true
        // 商用控制条：3 秒无操作渐隐
        controllerShowTimeoutMs = 3000
        controllerHideOnTouch = true
        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        setShutterBackgroundColor(android.graphics.Color.BLACK)
        setKeepContentOnPlayerReset(false)
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        showController()
        bindPlayerControls(
            playerView = this,
            player = player,
            isFullscreen = isFullscreen,
            onFullscreenChange = onFullscreenChange,
            showVideoExtras = showVideoExtras
        )
    }
}

private const val TAG_PLAYER_LISTENER = 0x51A60001
private const val TAG_FULLSCREEN_CB = 0x51A60002

private fun bindPlayerControls(
    playerView: PlayerView,
    player: ExoPlayer,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    showVideoExtras: Boolean
) {
    val playPauseBtn = playerView.findViewById<ImageButton?>(R.id.btn_play_pause)
    val muteBtn = playerView.findViewById<ImageButton?>(R.id.btn_mute)
    val fullscreenBtn = playerView.findViewById<ImageButton?>(R.id.btn_fullscreen)

    // 音频预览隐藏静音/全屏
    muteBtn?.visibility =
        if (showVideoExtras) android.view.View.VISIBLE else android.view.View.GONE
    fullscreenBtn?.visibility =
        if (showVideoExtras) android.view.View.VISIBLE else android.view.View.GONE

    playPauseBtn?.setOnClickListener {
        if (player.isPlaying) {
            player.pause()
            player.playWhenReady = false
        } else {
            player.play()
        }
        playerView.showController()
        updatePlayPauseIcons(playerView, player.isPlaying || player.playWhenReady)
    }

    muteBtn?.setOnClickListener {
        val muted = player.volume > 0f
        player.volume = if (muted) 0f else 1f
        updateMuteIcon(muteBtn, player.volume <= 0f)
        playerView.showController()
    }

    // 用 tag 保存最新回调，避免重复 setOnClickListener 时闭包陈旧，同时不堆监听器
    playerView.setTag(TAG_FULLSCREEN_CB, onFullscreenChange)
    fullscreenBtn?.setOnClickListener {
        val current = playerView.getTag(TAG_FULLSCREEN_CB) as? ((Boolean) -> Unit)
        // tag=true 表示当前已全屏
        val entering = fullscreenBtn.tag != true
        current?.invoke(entering)
        playerView.showController()
    }
    // 同步全屏图标；tag=true 表示当前已全屏
    fullscreenBtn?.tag = isFullscreen
    updateFullscreenIcon(fullscreenBtn, isFullscreen)
    updateMuteIcon(muteBtn, player.volume <= 0f)
    updatePlayPauseIcons(playerView, player.isPlaying || player.playWhenReady)

    // 只挂一次 Player.Listener，避免 update 重复 addListener
    @Suppress("UNCHECKED_CAST")
    var listener = playerView.getTag(TAG_PLAYER_LISTENER) as? Player.Listener
    if (listener == null) {
        listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayPauseIcons(playerView, isPlaying || player.playWhenReady)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updatePlayPauseIcons(playerView, player.isPlaying || player.playWhenReady)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updatePlayPauseIcons(playerView, player.isPlaying || playWhenReady)
            }

            override fun onVolumeChanged(volume: Float) {
                val btn = playerView.findViewById<ImageButton?>(R.id.btn_mute)
                updateMuteIcon(btn, volume <= 0f)
            }
        }
        player.addListener(listener)
        playerView.setTag(TAG_PLAYER_LISTENER, listener)
    }
}

private fun unbindPlayerControls(playerView: PlayerView, player: ExoPlayer) {
    @Suppress("UNCHECKED_CAST")
    val listener = playerView.getTag(TAG_PLAYER_LISTENER) as? Player.Listener
    if (listener != null) {
        player.removeListener(listener)
        playerView.setTag(TAG_PLAYER_LISTENER, null)
    }
    playerView.setTag(TAG_FULLSCREEN_CB, null)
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

private fun updatePlayPauseIcons(playerView: PlayerView, playing: Boolean) {
    val bottom = playerView.findViewById<ImageButton?>(R.id.btn_play_pause)
    val center = playerView.findViewById<ImageButton?>(androidx.media3.ui.R.id.exo_play_pause)
    val icon = if (playing) R.drawable.ic_player_pause else R.drawable.ic_player_play
    val desc = if (playing) "暂停" else "播放"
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
