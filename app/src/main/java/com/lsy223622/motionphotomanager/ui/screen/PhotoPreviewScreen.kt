package com.lsy223622.motionphotomanager.ui.screen

import android.app.Activity
import android.media.MediaPlayer
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.ui.components.CircleCheckState
import com.lsy223622.motionphotomanager.ui.components.CircularSelectionCheckbox
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
internal fun MotionPhotoPreviewScreen(
    photos: List<MotionPhoto>,
    currentPhoto: MotionPhoto?,
    selectedIds: Set<Long>,
    previewVideoPath: String?,
    isLoading: Boolean,
    sharedCornerRadius: Dp,
    onDismiss: () -> Unit,
    onToggleSelection: (Long) -> Unit,
    onPhotoChanged: (MotionPhoto) -> Unit,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope
) {
    val photo = currentPhoto ?: return
    if (photos.isEmpty()) return

    // 预览页面状态栏颜色控制
    val view = LocalView.current
    val darkTheme = isSystemInDarkTheme()
    val window = remember { (view.context as Activity).window }
    val insetsController = remember { WindowCompat.getInsetsController(window, view) }
    
    // 进入预览时设置浅色图标（白色，在黑色背景上可见）
    LaunchedEffect(Unit) {
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false
    }
    
    // 监听退出动画：当 AnimatedVisibility 开始退出动画时立即恢复状态栏颜色
    val isExiting = animatedVisibilityScope.transition.targetState != EnterExitState.Visible
    LaunchedEffect(isExiting) {
        if (isExiting) {
            // 退出动画开始时立即恢复状态栏颜色
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val scrimAlpha by animatedVisibilityScope.transition.animateFloat(
        transitionSpec = {
            val duration = if (targetState == EnterExitState.Visible) {
                PREVIEW_FADE_IN_DURATION_MS
            } else {
                PREVIEW_FADE_OUT_DURATION_MS
            }
            tween(durationMillis = duration, easing = FastOutSlowInEasing)
        },
        label = "PreviewScrimAlpha"
    ) { state ->
        if (state == EnterExitState.Visible) 1f else 0f
    }

    val chromeAlpha by animatedVisibilityScope.transition.animateFloat(
        transitionSpec = {
            val duration = if (targetState == EnterExitState.Visible) {
                PREVIEW_FADE_IN_DURATION_MS
            } else {
                PREVIEW_FADE_OUT_DURATION_MS
            }
            tween(durationMillis = duration, easing = FastOutSlowInEasing)
        },
        label = "PreviewChromeAlpha"
    ) { state ->
        if (state == EnterExitState.Visible) 1f else 0f
    }

    val initialIndex = photos.indexOfFirst { it.id == photo.id }.coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = initialIndex) { photos.size }

    var togglePlay by remember(currentPhoto.id) { mutableStateOf(false) }
    var pressPlay by remember(currentPhoto.id) { mutableStateOf(false) }
    var isMuted by remember(currentPhoto.id) { mutableStateOf(true) }
    var isPlayerReady by remember(currentPhoto.id) { mutableStateOf(false) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var activeSurface by remember(currentPhoto.id) { mutableStateOf<Surface?>(null) }
    val shouldPlay = togglePlay || pressPlay

    // 监听过渡动画状态
    val isTransitionRunning = animatedVisibilityScope.transition.isRunning
    var isDraggingToDismiss by remember(currentPhoto.id) { mutableStateOf(false) }
    var isActivePageZoomed by remember(currentPhoto.id) { mutableStateOf(false) }
    val dragOffsetX = remember(currentPhoto.id) { Animatable(0f) }
    val dragOffsetY = remember(currentPhoto.id) { Animatable(0f) }
    val density = LocalDensity.current
    val dismissDistancePx = with(density) { 260.dp.toPx() }
    val dismissThresholdPx = with(density) { 100.dp.toPx() }
    val dismissProgress = if (dragOffsetY.value > 0f) {
        (dragOffsetY.value / dismissDistancePx).coerceIn(0f, 1f)
    } else {
        0f
    }
    val dragScale = 1f - 0.28f * dismissProgress
    val effectiveScrimAlpha = scrimAlpha * (1f - dismissProgress * 0.85f)
    val effectiveChromeAlpha = chromeAlpha * (1f - dismissProgress * 2.5f).coerceIn(0f, 1f)

    BackHandler(enabled = !isExiting) {
        togglePlay = false
        isDraggingToDismiss = false
        onDismiss()
    }

    LaunchedEffect(currentPhoto.id, photos) {
        togglePlay = false
        val target = photos.indexOfFirst { it.id == currentPhoto.id }
        if (target >= 0 && pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    LaunchedEffect(pagerState.currentPage, photos) {
        val current = photos.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        if (current.id != currentPhoto.id) {
            onPhotoChanged(current)
        }
    }

    LaunchedEffect(isMuted, isPlayerReady) {
        if (isPlayerReady) {
            val volume = if (isMuted) 0f else 1f
            runCatching { mediaPlayerRef?.setVolume(volume, volume) }
        }
    }

    val canShowVideo = shouldPlay && isPlayerReady && !isExiting && !isDraggingToDismiss && !isTransitionRunning

    DisposableEffect(photo.id, previewVideoPath, activeSurface) {
        val surface = activeSurface
        val videoPath = previewVideoPath
        if (surface == null || videoPath == null) {
            isPlayerReady = false
            mediaPlayerRef = null
            return@DisposableEffect onDispose {}
        }

        val player = MediaPlayer()
        mediaPlayerRef = player
        isPlayerReady = false

        runCatching {
            player.setDataSource(videoPath)
            player.setSurface(surface)
            player.isLooping = true
            player.setOnPreparedListener { preparedPlayer ->
                isPlayerReady = true
                val volume = if (isMuted) 0f else 1f
                runCatching { preparedPlayer.setVolume(volume, volume) }
                if (canShowVideo) {
                    runCatching { preparedPlayer.start() }
                }
            }
            player.prepareAsync()
        }.onFailure {
            isPlayerReady = false
            runCatching { player.release() }
            if (mediaPlayerRef === player) {
                mediaPlayerRef = null
            }
        }

        onDispose {
            isPlayerReady = false
            if (mediaPlayerRef === player) {
                mediaPlayerRef = null
            }
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(canShowVideo) {
        val player = mediaPlayerRef ?: return@LaunchedEffect
        if (canShowVideo) {
            if (!player.isPlaying) {
                runCatching { player.start() }
            }
        } else {
            if (player.isPlaying) {
                runCatching {
                    player.pause()
                    player.seekTo(0)
                }
            }
        }
    }

    val activePhoto = photos.getOrNull(pagerState.currentPage) ?: currentPhoto
    val isSelected = selectedIds.contains(activePhoto.id)

    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = effectiveScrimAlpha))
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            // 禁用过渡动画、下拉关闭及放大期间的手势翻页，避免手势冲突
            userScrollEnabled = !isTransitionRunning && !isExiting && !isDraggingToDismiss && !isActivePageZoomed
        ) { page ->
            val pagePhoto = photos[page]
            val isActivePage = pagePhoto.id == currentPhoto.id

            // 根据图片实际宽高计算真实比例
            val photoAspectRatio = remember(pagePhoto.width, pagePhoto.height) {
                if (pagePhoto.width > 0 && pagePhoto.height > 0) {
                    pagePhoto.width.toFloat() / pagePhoto.height.toFloat()
                } else 1f
            }

            // 使用 Animatable 实现平滑的缩放/位移动画
            val scale = remember(pagePhoto.id) { Animatable(1f) }
            val offsetX = remember(pagePhoto.id) { Animatable(0f) }
            val offsetY = remember(pagePhoto.id) { Animatable(0f) }
            var containerSize by remember { mutableStateOf(IntSize.Zero) }

            val coroutineScope = rememberCoroutineScope()

            LaunchedEffect(isExiting, isActivePage) {
                if (isExiting && isActivePage && scale.value != 1f) {
                    launch { scale.animateTo(1f, tween(150)) }
                    launch { offsetX.animateTo(0f, tween(150)) }
                    launch { offsetY.animateTo(0f, tween(150)) }
                }
            }

            val visualModifier = Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                translationX = offsetX.value
                translationY = offsetY.value
            }

            val gestureModifier = Modifier
                .pointerInput(pagePhoto.id, isActivePage, isTransitionRunning, isExiting) {
                    if (isTransitionRunning || isExiting) return@pointerInput

                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var totalDx = 0f
                        var totalDy = 0f
                        var dragMode = PreviewDragMode.None

                        do {
                            val event = awaitPointerEvent()
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()

                            val isMultiTouch = event.changes.size > 1
                            val isZoomedIn = scale.value > 1.01f

                            if (isMultiTouch || isZoomedIn || dragMode == PreviewDragMode.ZoomPan) {
                                if (event.changes.any { it.isConsumed }) continue
                                dragMode = PreviewDragMode.ZoomPan
                                if (isDraggingToDismiss) {
                                    isDraggingToDismiss = false
                                }
                                val newScale = (scale.value * zoom).coerceIn(1f, 4f)
                                val maxOffsetX = ((containerSize.width * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                                val maxOffsetY = ((containerSize.height * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                                val targetX = if (newScale <= 1.01f) 0f else (offsetX.value + pan.x).coerceIn(-maxOffsetX, maxOffsetX)
                                val targetY = if (newScale <= 1.01f) 0f else (offsetY.value + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                if (isActivePage) {
                                    isActivePageZoomed = newScale > 1.01f
                                }
                                coroutineScope.launch {
                                    scale.snapTo(newScale)
                                    offsetX.snapTo(targetX)
                                    offsetY.snapTo(targetY)
                                }
                                event.changes.forEach { it.consume() }
                            } else if (isActivePage && dragMode != PreviewDragMode.Horizontal) {
                                val change = event.changes.firstOrNull() ?: continue
                                if (change.isConsumed) continue
                                val delta = change.positionChange()
                                if (dragMode == PreviewDragMode.None) {
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (totalDy > touchSlop && abs(totalDy) > abs(totalDx) * 1.2f) {
                                        dragMode = PreviewDragMode.Dismiss
                                        isDraggingToDismiss = true
                                        togglePlay = false
                                        pressPlay = false
                                        change.consume()
                                        coroutineScope.launch {
                                            dragOffsetX.snapTo(totalDx)
                                            dragOffsetY.snapTo(totalDy.coerceAtLeast(0f))
                                        }
                                    } else if (abs(totalDx) > touchSlop) {
                                        dragMode = PreviewDragMode.Horizontal
                                    }
                                } else if (dragMode == PreviewDragMode.Dismiss) {
                                    change.consume()
                                    coroutineScope.launch {
                                        dragOffsetX.snapTo(dragOffsetX.value + delta.x)
                                        dragOffsetY.snapTo((dragOffsetY.value + delta.y).coerceAtLeast(0f))
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (dragMode == PreviewDragMode.Dismiss) {
                            isDraggingToDismiss = false
                            if (dragOffsetY.value > dismissThresholdPx) {
                                onDismiss()
                            } else {
                                coroutineScope.launch {
                                    launch { dragOffsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                    launch { dragOffsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                }
                            }
                        } else if (scale.value < 1.05f) {
                            if (isActivePage) {
                                isActivePageZoomed = false
                            }
                            coroutineScope.launch {
                                launch { scale.animateTo(1f, tween(150)) }
                                launch { offsetX.animateTo(0f, tween(150)) }
                                launch { offsetY.animateTo(0f, tween(150)) }
                            }
                        }
                    }
                }
                .pointerInput(isActivePage, previewVideoPath, isTransitionRunning, isExiting) {
                    if (isTransitionRunning || isExiting) return@pointerInput

                    detectTapGestures(
                        onDoubleTap = {
                            coroutineScope.launch {
                                if (scale.value > 1.1f) {
                                    if (isActivePage) isActivePageZoomed = false
                                    launch { scale.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                    launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                    launch { offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                } else {
                                    if (isActivePage) isActivePageZoomed = true
                                    scale.animateTo(2.5f, spring(stiffness = Spring.StiffnessMediumLow))
                                }
                            }
                        },
                        onPress = {
                            if (isActivePage && previewVideoPath != null) {
                                val releasedBeforeThreshold = withTimeoutOrNull(180L) {
                                    tryAwaitRelease()
                                } != null

                                if (!releasedBeforeThreshold && !isDraggingToDismiss) {
                                    try {
                                        pressPlay = true
                                        tryAwaitRelease()
                                    } finally {
                                        pressPlay = false
                                    }
                                }
                            }
                        }
                    )
                }

            val contentDismissModifier = if (isActivePage) {
                Modifier
                    .offset { IntOffset(dragOffsetX.value.roundToInt(), dragOffsetY.value.roundToInt()) }
                    .fillMaxSize(dragScale)
            } else {
                Modifier.fillMaxSize()
            }

            // 最外层容器
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSize = it }
                    .offset(y = (-18).dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = contentDismissModifier,
                    contentAlignment = Alignment.Center
                ) {
                    // 视频层
                    if (isActivePage && previewVideoPath != null) {
                        AndroidEmbeddedExternalSurface(
                            modifier = Modifier
                                .then(visualModifier)
                                .aspectRatio(photoAspectRatio)
                                .clip(ContinuousRoundedRectangle(sharedCornerRadius))
                                .alpha(if (canShowVideo) 1f else 0f),
                            isOpaque = false
                        ) {
                            onSurface { surface, _, _ ->
                                activeSurface = surface
                                surface.onDestroyed {
                                    if (activeSurface === surface) {
                                        activeSurface = null
                                    }
                                }
                            }
                        }
                    }

                    // 静态图片层
                    val showStaticImage = !isActivePage || !canShowVideo
                    PreviewSharedImage(
                        photo = pagePhoto,
                        photoAspectRatio = photoAspectRatio,
                        isActivePage = isActivePage,
                        sharedCornerRadius = sharedCornerRadius,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        visualModifier = visualModifier,
                        alpha = if (showStaticImage) 1f else 0f
                    )
                }

                // 手势拦截层
                if (!isExiting) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(gestureModifier)
                    )
                }
            }
        }

        if (isLoading && !isExiting) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .graphicsLayer { alpha = effectiveChromeAlpha }
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activePhoto.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${photos.size}",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    IconButton(
                        onClick = {
                            if (previewVideoPath != null && activePhoto.id == currentPhoto.id) {
                                togglePlay = !togglePlay
                            }
                        },
                        enabled = !isExiting,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = if (shouldPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (shouldPlay) "Stop video" else "Play video",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = { isMuted = !isMuted },
                        enabled = !isExiting,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isMuted) "Unmute video" else "Mute video",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(
                        modifier = Modifier.size(38.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularSelectionCheckbox(
                            state = if (isSelected) CircleCheckState.Checked else CircleCheckState.Unchecked,
                            onClick = { if (!isExiting) onToggleSelection(activePhoto.id) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun PreviewSharedImage(
    photo: MotionPhoto,
    photoAspectRatio: Float,
    isActivePage: Boolean,
    sharedCornerRadius: Dp,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    visualModifier: Modifier,
    alpha: Float
) {
    val imgContext = LocalContext.current
    val imageRequest = remember(photo.uri, photo.id) {
        ImageRequest.Builder(imgContext)
            .data(photo.uri)
            .memoryCacheKey("photo_cache_${photo.id}")
            .placeholderMemoryCacheKey("photo_cache_${photo.id}")
            .build()
    }

    with(sharedTransitionScope) {
        Box(
            modifier = Modifier
                .then(visualModifier)
                .aspectRatio(photoAspectRatio)
                .alpha(alpha)
        ) {
            AsyncImage(
                model = imageRequest,
                contentDescription = photo.name,
                modifier = Modifier
                    .then(
                        if (isActivePage) {
                            Modifier.sharedElement(
                                sharedContentState = rememberSharedContentState(key = "photo_${photo.id}"),
                                animatedVisibilityScope = animatedVisibilityScope,
                                boundsTransform = PhotoSharedBoundsTransform,
                                clipInOverlayDuringTransition = OverlayClip(ContinuousRoundedRectangle(sharedCornerRadius))
                            )
                        } else {
                            Modifier
                        }
                    )
                    .fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

private enum class PreviewDragMode {
    None,
    Horizontal,
    Dismiss,
    ZoomPan
}
