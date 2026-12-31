package com.lsy223622.motionphotomanager.ui.screen

import android.app.Activity
import android.media.MediaPlayer
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.Surface
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.ui.components.CircleCheckState
import com.lsy223622.motionphotomanager.ui.components.CircularSelectionCheckbox
import com.lsy223622.motionphotomanager.ui.components.FrostedBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class PreviewPhase {
    Opening,
    InterruptDragging,
    Settled
}

private enum class PreviewDragMode {
    None,
    Horizontal,
    Dismiss,
    Details,
    ZoomPan
}

private data class PredictiveBackTransform(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val cornerDp: Float = 0f
)

private const val PREDICTIVE_BACK_FLIGHT_SEGMENT = 0.22f

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun MotionPhotoPreviewScreen(
    photos: List<MotionPhoto>,
    currentPhoto: MotionPhoto?,
    selectedIds: Set<Long>,
    previewVideoPaths: Map<Long, String>,
    isLoading: Boolean,
    boundsRegistry: PhotoBoundsRegistry,
    initialStartRect: Rect? = null,
    initialStartCornerDp: Float = GridThumbnailCornerRadius.value,
    initialStartScrimAlpha: Float = 0f,
    isImmersive: Boolean = false,
    isMuted: Boolean = true,
    detailsProgress: Float = 0f,
    detailsBottomClearancePx: Int = 0,
    backdropLayer: GraphicsLayer? = null,
    onUpdatePreviewWindow: (MotionPhoto, List<MotionPhoto>) -> Unit,
    onStartClosing: (ClosingPhotoFlight) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onPhotoChanged: (MotionPhoto) -> Unit,
    onToggleImmersive: () -> Unit = {},
    onToggleMute: () -> Unit = {},
    onDragDetails: (Float) -> Unit = {},
    onSettleDetails: (Float) -> Unit = {},
    onSetDetailsExpanded: (Boolean) -> Unit = {},
    onSnapDetailsProgress: (Float) -> Unit = {},
    onPredictiveBackProgressChanged: (Float) -> Unit = {}
) {
    val photo = currentPhoto ?: return
    if (photos.isEmpty()) return

    val view = LocalView.current
    val darkTheme = isSystemInDarkTheme()
    val window = remember { (view.context as Activity).window }
    val insetsController = remember { WindowCompat.getInsetsController(window, view) }
    val density = LocalDensity.current
    val verticalOffsetPx = with(density) { PreviewVerticalOffset.toPx() }
    val dismissDistancePx = with(density) { 280.dp.toPx() }
    val dismissThresholdPx = with(density) { 96.dp.toPx() }
    val velocityDismissDragMinPx = with(density) { 24.dp.toPx() }
    val maxClosingVelocityPx = with(density) { 1500.dp.toPx() }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false
        onDispose {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    LaunchedEffect(isImmersive) {
        if (isImmersive) {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    var viewportSize by remember { mutableStateOf(boundsRegistry.rootSize) }
    var phase by remember { mutableStateOf(PreviewPhase.Opening) }
    val transitionProgress = remember { Animatable(0f) }
    var openingJob by remember { mutableStateOf<Job?>(null) }
    var openingAnimationFinished by remember { mutableStateOf(false) }
    var isOpeningPointerDown by remember { mutableStateOf(false) }

    var heroPhoto by remember { mutableStateOf(photo) }
    var heroStartRect by remember {
        mutableStateOf(initialStartRect ?: boundsRegistry.getBounds(photo.id))
    }
    var heroEndRect by remember {
        mutableStateOf(
            if (boundsRegistry.rootSize.width > 0 && boundsRegistry.rootSize.height > 0) {
                computePreviewTargetRect(
                    viewportSize = boundsRegistry.rootSize,
                    photoAspectRatio = resolvePhotoAspectRatio(photo),
                    verticalOffsetPx = verticalOffsetPx
                )
            } else {
                null
            }
        )
    }
    var heroStartCornerDp by remember { mutableFloatStateOf(initialStartCornerDp) }
    var heroEndCornerDp by remember { mutableFloatStateOf(0f) }
    var heroStartScrimAlpha by remember { mutableFloatStateOf(initialStartScrimAlpha) }
    var heroEndScrimAlpha by remember { mutableFloatStateOf(1f) }
    var openingClippedBelowTopChrome by remember(photo.id) {
        val clipY = boundsRegistry.topChromeClipY
        val startTop = (initialStartRect ?: boundsRegistry.getBounds(photo.id))?.top ?: Float.MAX_VALUE
        mutableStateOf(clipY > 0f && startTop < clipY)
    }

    var interruptBaseRect by remember { mutableStateOf<Rect?>(null) }
    var interruptBaseCornerDp by remember { mutableFloatStateOf(0f) }
    var interruptBaseScrimAlpha by remember { mutableFloatStateOf(1f) }
    var interruptBaseChromeAlpha by remember { mutableFloatStateOf(1f) }
    var interruptDragX by remember { mutableFloatStateOf(0f) }
    var interruptDragY by remember { mutableFloatStateOf(0f) }

    val initialIndex = remember(photos) {
        photos.indexOfFirst { it.id == photo.id }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { photos.size }

    var togglePlay by remember(currentPhoto.id) { mutableStateOf(false) }
    var pressPlay by remember(currentPhoto.id) { mutableStateOf(false) }
    var isActivePagePlayerReady by remember(currentPhoto.id) { mutableStateOf(false) }
    val shouldPlay = togglePlay || pressPlay

    var isDraggingToDismiss by remember(currentPhoto.id) { mutableStateOf(false) }
    var isActivePageZoomed by remember(currentPhoto.id) { mutableStateOf(false) }
    var dragOffsetX by remember(currentPhoto.id) { mutableFloatStateOf(0f) }
    var dragOffsetY by remember(currentPhoto.id) { mutableFloatStateOf(0f) }
    var dismissResetJob by remember(currentPhoto.id) { mutableStateOf<Job?>(null) }

    var activeZoomScale by remember(currentPhoto.id) { mutableFloatStateOf(1f) }
    var activeZoomOffsetX by remember(currentPhoto.id) { mutableFloatStateOf(0f) }
    var activeZoomOffsetY by remember(currentPhoto.id) { mutableFloatStateOf(0f) }
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val isDetailsOpen = detailsProgress > 0.05f
    var isAllPhotosStripExpanded by remember { mutableStateOf(false) }
    val dismissBackProgress = remember { Animatable(0f) }
    var dismissBackReboundJob by remember { mutableStateOf<Job?>(null) }
    val allPhotosBackProgress = remember { Animatable(0f) }
    var allPhotosBackReboundJob by remember { mutableStateOf<Job?>(null) }
    val currentIsDetailsOpen by rememberUpdatedState(isDetailsOpen)
    val currentIsAllPhotosStripExpanded by rememberUpdatedState(isAllPhotosStripExpanded)
    val currentDetailsProgress by rememberUpdatedState(detailsProgress)
    val currentOnDragDetails by rememberUpdatedState(onDragDetails)
    val currentOnSettleDetails by rememberUpdatedState(onSettleDetails)
    val currentOnSetDetailsExpanded by rememberUpdatedState(onSetDetailsExpanded)
    val currentOnSnapDetailsProgress by rememberUpdatedState(onSnapDetailsProgress)
    val currentOnPredictiveBackProgressChanged by rememberUpdatedState(onPredictiveBackProgressChanged)
    val currentOnToggleImmersive by rememberUpdatedState(onToggleImmersive)

    LaunchedEffect(Unit) {
        snapshotFlow { dismissBackProgress.value }.collect { progress ->
            currentOnPredictiveBackProgressChanged(progress)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            currentOnPredictiveBackProgressChanged(0f)
        }
    }

    LaunchedEffect(isAllPhotosStripExpanded) {
        if (isAllPhotosStripExpanded) {
            allPhotosBackReboundJob?.cancel()
            allPhotosBackReboundJob = null
            allPhotosBackProgress.snapTo(0f)
        }
    }

    LaunchedEffect(isImmersive, isDetailsOpen) {
        if (isImmersive || isDetailsOpen) {
            isAllPhotosStripExpanded = false
        }
    }

    fun dismissProgress(): Float {
        return if (dragOffsetY > 0f) {
            (dragOffsetY / dismissDistancePx).coerceIn(0f, 1f)
        } else {
            0f
        }
    }

    fun interruptDismissProgress(): Float {
        return if (interruptDragY > 0f) {
            (interruptDragY / dismissDistancePx).coerceIn(0f, 1f)
        } else {
            0f
        }
    }

    fun currentInterruptRect(): Rect {
        val base = interruptBaseRect
            ?: heroEndRect
            ?: computePreviewTargetRect(
                viewportSize = if (viewportSize.width > 0 && viewportSize.height > 0) viewportSize else boundsRegistry.rootSize,
                photoAspectRatio = resolvePhotoAspectRatio(heroPhoto),
                verticalOffsetPx = verticalOffsetPx
            )
        val scale = 1f - 0.25f * interruptDismissProgress()
        val w = base.width * scale
        val h = base.height * scale
        val cx = base.center.x + interruptDragX
        val cy = base.center.y + interruptDragY
        return Rect(left = cx - w / 2f, top = cy - h / 2f, right = cx + w / 2f, bottom = cy + h / 2f)
    }

    fun computePredictiveBackTransform(
        targetPhoto: MotionPhoto,
        baseRect: Rect,
        progress: Float
    ): PredictiveBackTransform {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.001f) return PredictiveBackTransform()
        val t = p * PREDICTIVE_BACK_FLIGHT_SEGMENT
        val dest = boundsRegistry.getBounds(targetPhoto.id)
        val offsetX: Float
        val offsetY: Float
        val scale: Float
        if (dest != null && baseRect.width > 1f && baseRect.height > 1f) {
            offsetX = (dest.center.x - baseRect.center.x) * t
            offsetY = (dest.center.y - baseRect.center.y) * t
            val destScale = minOf(dest.width / baseRect.width, dest.height / baseRect.height)
                .coerceIn(0.15f, 0.70f)
            scale = lerpFloat(1f, destScale, t)
        } else {
            offsetX = 0f
            offsetY = 0f
            scale = lerpFloat(1f, 0.55f, t)
        }
        val cornerDp = lerpFloat(0f, GridThumbnailCornerRadius.value, p * 0.6f)
            .coerceIn(0f, GridThumbnailCornerRadius.value)
        return PredictiveBackTransform(
            offsetX = offsetX,
            offsetY = offsetY,
            scale = scale,
            cornerDp = cornerDp
        )
    }

    fun currentScrimAlpha(): Float {
        val base = when (phase) {
            PreviewPhase.Opening -> {
                lerpFloat(heroStartScrimAlpha, heroEndScrimAlpha, transitionProgress.value).coerceIn(0f, 1f)
            }
            PreviewPhase.InterruptDragging -> {
                (interruptBaseScrimAlpha * (1f - interruptDismissProgress() * 0.85f)).coerceIn(0f, 1f)
            }
            PreviewPhase.Settled -> {
                (1f - dismissProgress() * 0.85f).coerceIn(0f, 1f)
            }
        }
        val backFactor = 1f - dismissBackProgress.value.coerceIn(0f, 1f) * 0.45f
        return (base * backFactor).coerceIn(0f, 1f)
    }

    val immersiveChromeAlpha by animateFloatAsState(
        targetValue = if (isImmersive) 0f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "ImmersiveChromeAlpha"
    )

    fun currentChromeAlpha(): Float {
        val base = when (phase) {
            PreviewPhase.Opening -> transitionProgress.value.coerceIn(0f, 1f)
            PreviewPhase.InterruptDragging -> (interruptBaseChromeAlpha * (1f - interruptDismissProgress() * 2.5f)).coerceIn(0f, 1f)
            PreviewPhase.Settled -> (1f - dismissProgress() * 2.5f).coerceIn(0f, 1f)
        }
        val backFactor = (1f - dismissBackProgress.value.coerceIn(0f, 1f) * 2.2f).coerceIn(0f, 1f)
        return (base * immersiveChromeAlpha * backFactor).coerceIn(0f, 1f)
    }

    fun startClosing(
        targetPhoto: MotionPhoto,
        startRect: Rect,
        startCornerDp: Float,
        startScrimAlpha: Float,
        startChromeAlpha: Float,
        initialVelocity: Offset = Offset.Zero
    ) {
        openingJob?.cancel()
        openingJob = null
        togglePlay = false
        pressPlay = false
        isDraggingToDismiss = false
        isOpeningPointerDown = false
        isAllPhotosStripExpanded = false
        insetsController.show(WindowInsetsCompat.Type.systemBars())
        insetsController.isAppearanceLightStatusBars = !darkTheme
        insetsController.isAppearanceLightNavigationBars = !darkTheme

        val clampedVelocity = Offset(
            x = initialVelocity.x.coerceIn(-maxClosingVelocityPx, maxClosingVelocityPx),
            y = initialVelocity.y.coerceIn(-maxClosingVelocityPx, maxClosingVelocityPx)
        )
        val flight = ClosingPhotoFlight(
            id = System.nanoTime(),
            photo = targetPhoto,
            startRect = startRect,
            startCornerDp = startCornerDp,
            startScrimAlpha = startScrimAlpha,
            startChromeAlpha = startChromeAlpha,
            pageNumber = pagerState.currentPage + 1,
            totalCount = photos.size,
            isSelected = selectedIds.contains(targetPhoto.id),
            isMuted = isMuted,
            showSelectionControls = selectedIds.isNotEmpty(),
            initialVelocity = clampedVelocity
        )
        onStartClosing(flight)
    }

    fun launchOpeningAnimation(
        fromRect: Rect?,
        toRect: Rect,
        fromCornerDp: Float,
        fromScrimAlpha: Float
    ) {
        openingJob?.cancel()
        heroPhoto = photo
        heroStartRect = fromRect
        heroEndRect = toRect
        heroStartCornerDp = fromCornerDp
        heroEndCornerDp = 0f
        heroStartScrimAlpha = fromScrimAlpha
        heroEndScrimAlpha = 1f
        val clipY = boundsRegistry.topChromeClipY
        openingClippedBelowTopChrome = clipY > 0f && fromRect != null && fromRect.top < clipY
        openingAnimationFinished = false
        phase = PreviewPhase.Opening

        openingJob = scope.launch {
            transitionProgress.snapTo(0f)
            try {
                transitionProgress.animateTo(1f, previewSpring())
                openingAnimationFinished = true
                if (phase == PreviewPhase.Opening && !isOpeningPointerDown) {
                    phase = PreviewPhase.Settled
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    LaunchedEffect(Unit) {
        val resolvedSize = if (viewportSize.width > 0 && viewportSize.height > 0) {
            viewportSize
        } else {
            snapshotFlow { viewportSize }.first { it.width > 0 && it.height > 0 }
        }
        val targetRect = computePreviewTargetRect(
            viewportSize = resolvedSize,
            photoAspectRatio = resolvePhotoAspectRatio(photo),
            verticalOffsetPx = verticalOffsetPx
        )
        launchOpeningAnimation(
            fromRect = initialStartRect ?: boundsRegistry.getBounds(photo.id),
            toRect = targetRect,
            fromCornerDp = initialStartCornerDp,
            fromScrimAlpha = initialStartScrimAlpha
        )
    }

    val appContext = LocalContext.current
    LaunchedEffect(pagerState.currentPage, photos) {
        val current = photos.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        if (current.id != currentPhoto.id) {
            onPhotoChanged(current)
        }
        val neighbors = listOfNotNull(
            photos.getOrNull(pagerState.currentPage - 1),
            photos.getOrNull(pagerState.currentPage + 1)
        )
        onUpdatePreviewWindow(current, neighbors)
        neighbors.forEach { neighbor ->
            SingletonImageLoader.get(appContext).enqueue(
                ImageRequest.Builder(appContext)
                    .data(neighbor.uri)
                    .memoryCacheKey("photo_cache_${neighbor.id}")
                    .placeholderMemoryCacheKey("photo_cache_${neighbor.id}")
                    .build()
            )
        }
    }

    LaunchedEffect(currentPhoto.id, photos) {
        togglePlay = false
        val target = photos.indexOfFirst { it.id == currentPhoto.id }
        if (target >= 0 && pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    val activePhoto = photos.getOrNull(pagerState.currentPage) ?: currentPhoto
    val activeVideoPath = previewVideoPaths[activePhoto.id]
    val isSelected = selectedIds.contains(activePhoto.id)

    PredictiveBackHandler(enabled = !isAllPhotosStripExpanded && !isDetailsOpen) { backEvents ->
        dismissBackReboundJob?.cancel()
        dismissBackReboundJob = null
        togglePlay = false
        pressPlay = false
        try {
            backEvents.collect { event ->
                dismissBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            val resolvedSize = if (viewportSize.width > 0 && viewportSize.height > 0) {
                viewportSize
            } else {
                boundsRegistry.rootSize
            }
            val backP = dismissBackProgress.value.coerceIn(0f, 1f)
            when (phase) {
                PreviewPhase.Opening -> {
                    val t = transitionProgress.value
                    val start = heroStartRect
                    val end = heroEndRect ?: computePreviewTargetRect(
                        viewportSize = resolvedSize,
                        photoAspectRatio = resolvePhotoAspectRatio(heroPhoto),
                        verticalOffsetPx = verticalOffsetPx
                    )
                    val baseRect = if (start != null) lerpRect(start, end, t) else end
                    val backTransform = computePredictiveBackTransform(heroPhoto, baseRect, backP)
                    val w = baseRect.width * backTransform.scale
                    val h = baseRect.height * backTransform.scale
                    val cx = baseRect.center.x + backTransform.offsetX
                    val cy = baseRect.center.y + backTransform.offsetY
                    val currentRect = Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    startClosing(
                        targetPhoto = heroPhoto,
                        startRect = currentRect,
                        startCornerDp = maxOf(lerpFloat(heroStartCornerDp, heroEndCornerDp, t), backTransform.cornerDp),
                        startScrimAlpha = currentScrimAlpha(),
                        startChromeAlpha = currentChromeAlpha()
                    )
                }
                PreviewPhase.InterruptDragging -> {
                    val baseRect = currentInterruptRect()
                    val backTransform = computePredictiveBackTransform(heroPhoto, baseRect, backP)
                    val w = baseRect.width * backTransform.scale
                    val h = baseRect.height * backTransform.scale
                    val cx = baseRect.center.x + backTransform.offsetX
                    val cy = baseRect.center.y + backTransform.offsetY
                    val currentRect = Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    val corner = maxOf(
                        (interruptBaseCornerDp + interruptDismissProgress() * 5f).coerceIn(0f, GridThumbnailCornerRadius.value),
                        backTransform.cornerDp
                    )
                    startClosing(
                        targetPhoto = heroPhoto,
                        startRect = currentRect,
                        startCornerDp = corner,
                        startScrimAlpha = currentScrimAlpha(),
                        startChromeAlpha = currentChromeAlpha()
                    )
                }
                PreviewPhase.Settled -> {
                    val baseRect = computePreviewTargetRect(
                        viewportSize = resolvedSize,
                        photoAspectRatio = resolvePhotoAspectRatio(activePhoto),
                        verticalOffsetPx = verticalOffsetPx
                    )
                    val backTransform = computePredictiveBackTransform(activePhoto, baseRect, backP)
                    val progress = dismissProgress()
                    val dragScale = (1f - 0.30f * progress) * backTransform.scale
                    val currentScale = dragScale * activeZoomScale
                    val w = baseRect.width * currentScale
                    val h = baseRect.height * currentScale
                    val cx = baseRect.center.x + dragOffsetX + activeZoomOffsetX * dragScale + backTransform.offsetX
                    val cy = baseRect.center.y + dragOffsetY + activeZoomOffsetY * dragScale + backTransform.offsetY
                    val currentRect = Rect(
                        left = cx - w / 2f,
                        top = cy - h / 2f,
                        right = cx + w / 2f,
                        bottom = cy + h / 2f
                    )
                    startClosing(
                        targetPhoto = activePhoto,
                        startRect = currentRect,
                        startCornerDp = maxOf((progress * 5f).coerceIn(0f, 5f), backTransform.cornerDp),
                        startScrimAlpha = currentScrimAlpha(),
                        startChromeAlpha = currentChromeAlpha()
                    )
                }
            }
        } catch (_: CancellationException) {
            dismissBackReboundJob = scope.launch {
                dismissBackProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    PredictiveBackHandler(enabled = isDetailsOpen && !isAllPhotosStripExpanded) { backEvents ->
        val startProgress = currentDetailsProgress.coerceIn(0.05f, 1f)
        try {
            backEvents.collect { event ->
                val p = event.progress.coerceIn(0f, 1f)
                currentOnSnapDetailsProgress((startProgress * (1f - p * 0.55f)).coerceIn(0f, 1f))
            }
            currentOnSetDetailsExpanded(false)
        } catch (_: CancellationException) {
            currentOnSetDetailsExpanded(true)
        }
    }

    PredictiveBackHandler(enabled = isAllPhotosStripExpanded) { backEvents ->
        allPhotosBackReboundJob?.cancel()
        allPhotosBackReboundJob = null
        try {
            backEvents.collect { event ->
                allPhotosBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            isAllPhotosStripExpanded = false
        } catch (_: CancellationException) {
            allPhotosBackReboundJob = scope.launch {
                allPhotosBackProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdropLayer != null) {
                        backdropLayer.record {
                            drawRect(Color.Black)
                            this@drawWithContent.drawContent()
                        }
                    }
                    drawContent()
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .drawBehind {
                        drawRect(color = Color.Black, alpha = currentScrimAlpha())
                    }
            )

        if (phase == PreviewPhase.Settled) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                userScrollEnabled = !isDraggingToDismiss && !isActivePageZoomed
            ) { page ->
                val pagePhoto = photos[page]
                val isActivePage = pagePhoto.id == currentPhoto.id
                val pageVideoPath = previewVideoPaths[pagePhoto.id]
                var pageSurface by remember(pagePhoto.id) { mutableStateOf<Surface?>(null) }
                var pageMediaPlayer by remember(pagePhoto.id) { mutableStateOf<MediaPlayer?>(null) }
                var isPagePlayerReady by remember(pagePhoto.id, pageVideoPath, pageSurface) {
                    mutableStateOf(false)
                }
                var hasRenderedVideoFrame by remember(pagePhoto.id, pageVideoPath, pageSurface) {
                    mutableStateOf(false)
                }
                val shouldRunPagePlayer = isActivePage &&
                    phase == PreviewPhase.Settled &&
                    shouldPlay &&
                    isPagePlayerReady &&
                    !isDraggingToDismiss &&
                    dismissBackProgress.value <= 0.001f
                val canRevealPageVideo = shouldRunPagePlayer && hasRenderedVideoFrame

                LaunchedEffect(isActivePage, isPagePlayerReady) {
                    if (isActivePage) {
                        isActivePagePlayerReady = isPagePlayerReady
                    }
                }

                LaunchedEffect(isMuted, isPagePlayerReady, pageMediaPlayer) {
                    if (isPagePlayerReady) {
                        val volume = if (isMuted) 0f else 1f
                        runCatching { pageMediaPlayer?.setVolume(volume, volume) }
                    }
                }

                DisposableEffect(pagePhoto.id, pageVideoPath, pageSurface) {
                    val surface = pageSurface
                    val videoPath = pageVideoPath
                    if (surface == null || videoPath == null) {
                        isPagePlayerReady = false
                        hasRenderedVideoFrame = false
                        pageMediaPlayer = null
                        return@DisposableEffect onDispose {}
                    }

                    val player = MediaPlayer()
                    pageMediaPlayer = player
                    isPagePlayerReady = false
                    hasRenderedVideoFrame = false

                    runCatching {
                        player.setDataSource(videoPath)
                        player.setSurface(surface)
                        player.isLooping = true
                        player.setOnInfoListener { _, what, _ ->
                            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                hasRenderedVideoFrame = true
                            }
                            false
                        }
                        player.setOnPreparedListener { preparedPlayer ->
                            isPagePlayerReady = true
                            val volume = if (isMuted) 0f else 1f
                            runCatching { preparedPlayer.setVolume(volume, volume) }
                            if (shouldRunPagePlayer) {
                                runCatching { preparedPlayer.start() }
                            }
                        }
                        player.prepareAsync()
                    }.onFailure {
                        isPagePlayerReady = false
                        hasRenderedVideoFrame = false
                        runCatching { player.release() }
                        if (pageMediaPlayer === player) {
                            pageMediaPlayer = null
                        }
                    }

                    onDispose {
                        isPagePlayerReady = false
                        hasRenderedVideoFrame = false
                        if (pageMediaPlayer === player) {
                            pageMediaPlayer = null
                        }
                        runCatching {
                            if (player.isPlaying) player.stop()
                        }
                        runCatching { player.reset() }
                        runCatching { player.release() }
                    }
                }

                LaunchedEffect(shouldRunPagePlayer) {
                    val player = pageMediaPlayer ?: return@LaunchedEffect
                    if (shouldRunPagePlayer) {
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

                LaunchedEffect(shouldRunPagePlayer, hasRenderedVideoFrame) {
                    if (shouldRunPagePlayer && !hasRenderedVideoFrame) {
                        delay(250L)
                        hasRenderedVideoFrame = true
                    }
                }

                val photoAspectRatio = remember(pagePhoto.width, pagePhoto.height) {
                    resolvePhotoAspectRatio(pagePhoto)
                }

                val scale = remember(pagePhoto.id) { Animatable(1f) }
                val offsetX = remember(pagePhoto.id) { Animatable(0f) }
                val offsetY = remember(pagePhoto.id) { Animatable(0f) }
                var containerSize by remember { mutableStateOf(IntSize.Zero) }
                val coroutineScope = rememberCoroutineScope()

                val visualModifier = Modifier.graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    translationX = offsetX.value
                    translationY = offsetY.value
                }

                val dragTransformModifier = if (isActivePage) {
                    Modifier.graphicsLayer {
                        val progress = dismissProgress()
                        val backP = dismissBackProgress.value.coerceIn(0f, 1f)
                        val resolvedSize = if (viewportSize.width > 0 && viewportSize.height > 0) {
                            viewportSize
                        } else {
                            boundsRegistry.rootSize
                        }
                        val backTransform = if (backP > 0.001f && resolvedSize.width > 0 && resolvedSize.height > 0) {
                            val baseRect = computePreviewTargetRect(
                                viewportSize = resolvedSize,
                                photoAspectRatio = photoAspectRatio,
                                verticalOffsetPx = verticalOffsetPx
                            )
                            computePredictiveBackTransform(pagePhoto, baseRect, backP)
                        } else {
                            PredictiveBackTransform()
                        }
                        val dragScale = (1f - 0.30f * progress) * backTransform.scale
                        val dragCornerDp = maxOf(
                            (progress * 5f).coerceIn(0f, 5f),
                            backTransform.cornerDp
                        )
                        translationX = dragOffsetX + backTransform.offsetX
                        translationY = dragOffsetY + backTransform.offsetY
                        scaleX = dragScale
                        scaleY = dragScale
                        if (dragCornerDp > 0.1f) {
                            shape = ContinuousRoundedRectangle(dragCornerDp.dp)
                            clip = true
                        }
                    }
                } else {
                    Modifier
                }

                val detailsTransformModifier = Modifier.graphicsLayer {
                    if (detailsProgress > 0.001f && viewportSize.width > 0 && viewportSize.height > 0) {
                        val baseRect = computePreviewTargetRect(
                            viewportSize = viewportSize,
                            photoAspectRatio = photoAspectRatio,
                            verticalOffsetPx = 0f
                        )
                        val availableHeight = (viewportSize.height - topBarHeightPx - detailsBottomClearancePx)
                            .toFloat()
                            .coerceAtLeast(1f)
                        val availableCenterY = topBarHeightPx + availableHeight / 2f
                        val targetScale = if (baseRect.height > availableHeight) {
                            (availableHeight / baseRect.height).coerceIn(0.35f, 1f)
                        } else {
                            1f
                        }
                        val targetTranslationY = availableCenterY - viewportSize.height / 2f
                        val currentScale = lerpFloat(1f, targetScale, detailsProgress)
                        scaleX = currentScale
                        scaleY = currentScale
                        translationY = lerpFloat(0f, targetTranslationY, detailsProgress)
                    }
                }

                val gestureModifier = Modifier
                    .pointerInput(pagePhoto.id, isActivePage) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var totalDx = 0f
                            var totalDy = 0f
                            var dragMode = PreviewDragMode.None
                            val velocityTracker = VelocityTracker()

                            do {
                                val event = awaitPointerEvent()
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()

                                val isMultiTouch = event.changes.size > 1
                                val isZoomedIn = scale.value > 1.01f

                                // When already zoomed in with a single finger, wait until movement
                                // exceeds touchSlop before entering ZoomPan so taps & double-taps
                                // are never consumed or cancelled.
                                var shouldRunZoomPan = isMultiTouch || dragMode == PreviewDragMode.ZoomPan
                                if (!shouldRunZoomPan && isZoomedIn) {
                                    val change = event.changes.firstOrNull()
                                    if (change != null && !change.isConsumed && change.pressed) {
                                        val delta = change.positionChange()
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        if (hypot(totalDx, totalDy) > touchSlop) {
                                            shouldRunZoomPan = true
                                        }
                                    }
                                }

                                if (shouldRunZoomPan) {
                                    if (event.changes.any { it.isConsumed }) continue
                                    dragMode = PreviewDragMode.ZoomPan
                                    if (isDraggingToDismiss) {
                                        isDraggingToDismiss = false
                                    }
                                    val oldScale = scale.value
                                    val newScale = (oldScale * zoom).coerceIn(1f, 4f)
                                    val scaleRatio = if (oldScale > 0f) newScale / oldScale else 1f
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    val (maxOffsetX, maxOffsetY) = computeZoomBounds(
                                        containerSize = containerSize,
                                        photoAspectRatio = photoAspectRatio,
                                        targetScale = newScale
                                    )
                                    val (targetX, targetY) = if (newScale <= 1.01f) {
                                        0f to 0f
                                    } else if (centroid != Offset.Unspecified && containerSize.width > 0 && containerSize.height > 0) {
                                        val relX = centroid.x - containerSize.width / 2f
                                        val relY = centroid.y - containerSize.height / 2f
                                        val rawX = relX - (relX - offsetX.value) * scaleRatio + pan.x
                                        val rawY = relY - (relY - offsetY.value) * scaleRatio + pan.y
                                        rawX.coerceIn(-maxOffsetX, maxOffsetX) to rawY.coerceIn(-maxOffsetY, maxOffsetY)
                                    } else {
                                        (offsetX.value + pan.x).coerceIn(-maxOffsetX, maxOffsetX) to
                                            (offsetY.value + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                    }
                                    if (isActivePage) {
                                        isActivePageZoomed = newScale > 1.01f
                                        activeZoomScale = newScale
                                        activeZoomOffsetX = targetX
                                        activeZoomOffsetY = targetY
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
                                        if (totalDy < -touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                            dragMode = PreviewDragMode.Details
                                            isAllPhotosStripExpanded = false
                                            currentOnDragDetails(totalDy)
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            change.consume()
                                        } else if (totalDy > touchSlop && abs(totalDy) > abs(totalDx) * 1.2f) {
                                            if (currentIsDetailsOpen) {
                                                dragMode = PreviewDragMode.Details
                                                currentOnDragDetails(totalDy)
                                            } else {
                                                dragMode = PreviewDragMode.Dismiss
                                                dismissResetJob?.cancel()
                                                dismissResetJob = null
                                                isAllPhotosStripExpanded = false
                                                isDraggingToDismiss = true
                                                togglePlay = false
                                                pressPlay = false
                                                dragOffsetX += totalDx
                                                dragOffsetY = (dragOffsetY + totalDy).coerceAtLeast(0f)
                                            }
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            change.consume()
                                        } else if (abs(totalDx) > touchSlop) {
                                            dragMode = PreviewDragMode.Horizontal
                                        }
                                    } else if (dragMode == PreviewDragMode.Dismiss) {
                                        dragOffsetX += delta.x
                                        dragOffsetY = (dragOffsetY + delta.y).coerceAtLeast(0f)
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        change.consume()
                                    } else if (dragMode == PreviewDragMode.Details) {
                                        currentOnDragDetails(delta.y)
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        change.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            if (dragMode == PreviewDragMode.Details) {
                                currentOnSettleDetails(velocityTracker.calculateVelocity().y)
                            } else if (dragMode == PreviewDragMode.Dismiss) {
                                val velocity = velocityTracker.calculateVelocity()
                                val velocityY = velocity.y
                                val shouldDismiss = dragOffsetY > dismissThresholdPx ||
                                    (velocityY > 1100f && dragOffsetY > velocityDismissDragMinPx)

                                if (shouldDismiss && viewportSize.width > 0 && viewportSize.height > 0) {
                                    val progress = dismissProgress()
                                    val dragScale = 1f - 0.30f * progress
                                    val dragCornerDp = (progress * 5f).coerceIn(0f, 5f)
                                    val baseRect = computePreviewTargetRect(
                                        viewportSize = viewportSize,
                                        photoAspectRatio = photoAspectRatio,
                                        verticalOffsetPx = verticalOffsetPx
                                    )
                                    val w = baseRect.width * dragScale
                                    val h = baseRect.height * dragScale
                                    val cx = baseRect.center.x + dragOffsetX
                                    val cy = baseRect.center.y + dragOffsetY
                                    val releaseRect = Rect(
                                        left = cx - w / 2f,
                                        top = cy - h / 2f,
                                        right = cx + w / 2f,
                                        bottom = cy + h / 2f
                                    )
                                    startClosing(
                                        targetPhoto = pagePhoto,
                                        startRect = releaseRect,
                                        startCornerDp = dragCornerDp,
                                        startScrimAlpha = currentScrimAlpha(),
                                        startChromeAlpha = currentChromeAlpha(),
                                        initialVelocity = Offset(velocity.x, velocity.y)
                                    )
                                } else {
                                    isDraggingToDismiss = false
                                    val startX = dragOffsetX
                                    val startY = dragOffsetY
                                    dismissResetJob?.cancel()
                                    dismissResetJob = coroutineScope.launch {
                                        launch {
                                            animate(
                                                initialValue = startX,
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            ) { value, _ -> dragOffsetX = value }
                                        }
                                        launch {
                                            animate(
                                                initialValue = startY,
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            ) { value, _ -> dragOffsetY = value }
                                        }
                                    }
                                }
                            } else if (dragMode == PreviewDragMode.ZoomPan && scale.value < 1.05f) {
                                if (isActivePage) {
                                    isActivePageZoomed = false
                                    activeZoomScale = 1f
                                    activeZoomOffsetX = 0f
                                    activeZoomOffsetY = 0f
                                }
                                coroutineScope.launch {
                                    launch { scale.animateTo(1f, tween(150)) }
                                    launch { offsetX.animateTo(0f, tween(150)) }
                                    launch { offsetY.animateTo(0f, tween(150)) }
                                }
                            }
                        }
                    }
                    .pointerInput(isActivePage, pageVideoPath) {
                        var suppressTapForCurrentCycle = false
                        fun handleSingleTap() {
                            if (phase == PreviewPhase.Settled && !isDraggingToDismiss) {
                                when {
                                    currentIsAllPhotosStripExpanded -> isAllPhotosStripExpanded = false
                                    currentIsDetailsOpen -> currentOnSetDetailsExpanded(false)
                                    else -> currentOnToggleImmersive()
                                }
                            }
                        }
                        detectTapGestures(
                            onTap = {
                                if (suppressTapForCurrentCycle) {
                                    suppressTapForCurrentCycle = false
                                } else {
                                    handleSingleTap()
                                }
                            },
                            onDoubleTap = { tapOffset ->
                                if (suppressTapForCurrentCycle) {
                                    suppressTapForCurrentCycle = false
                                    handleSingleTap()
                                    return@detectTapGestures
                                }
                                coroutineScope.launch {
                                    val zoomSpring = spring<Float>(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                    if (scale.value > 1.1f) {
                                        if (isActivePage) {
                                            isActivePageZoomed = false
                                            activeZoomScale = 1f
                                            activeZoomOffsetX = 0f
                                            activeZoomOffsetY = 0f
                                        }
                                        launch { scale.animateTo(1f, zoomSpring) }
                                        launch { offsetX.animateTo(0f, zoomSpring) }
                                        launch { offsetY.animateTo(0f, zoomSpring) }
                                    } else {
                                        val targetScale = 2.5f
                                        val (maxOffsetX, maxOffsetY) = computeZoomBounds(
                                            containerSize = containerSize,
                                            photoAspectRatio = photoAspectRatio,
                                            targetScale = targetScale
                                        )
                                        val (targetX, targetY) = if (containerSize.width > 0 && containerSize.height > 0) {
                                            val relX = tapOffset.x - containerSize.width / 2f
                                            val relY = tapOffset.y - containerSize.height / 2f
                                            (relX * (1f - targetScale)).coerceIn(-maxOffsetX, maxOffsetX) to
                                                (relY * (1f - targetScale)).coerceIn(-maxOffsetY, maxOffsetY)
                                        } else {
                                            0f to 0f
                                        }
                                        if (isActivePage) {
                                            isActivePageZoomed = true
                                            activeZoomScale = targetScale
                                            activeZoomOffsetX = targetX
                                            activeZoomOffsetY = targetY
                                        }
                                        launch { scale.animateTo(targetScale, zoomSpring) }
                                        launch { offsetX.animateTo(targetX, zoomSpring) }
                                        launch { offsetY.animateTo(targetY, zoomSpring) }
                                    }
                                }
                            },
                            onPress = {
                                if (isActivePage && (pageVideoPath != null || isLoading)) {
                                    val releasedBeforeThreshold = withTimeoutOrNull(180L) {
                                        tryAwaitRelease()
                                    } != null

                                    if (!releasedBeforeThreshold && !isDraggingToDismiss) {
                                        suppressTapForCurrentCycle = true
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        var releasedCleanly = false
                                        try {
                                            pressPlay = true
                                            releasedCleanly = tryAwaitRelease()
                                        } finally {
                                            pressPlay = false
                                            if (!releasedCleanly) {
                                                suppressTapForCurrentCycle = false
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { containerSize = it }
                        .offset(y = PreviewVerticalOffset),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = dragTransformModifier.then(detailsTransformModifier),
                        contentAlignment = Alignment.Center
                    ) {
                        PreviewStaticImage(
                            photo = pagePhoto,
                            photoAspectRatio = photoAspectRatio,
                            modifier = Modifier
                                .then(visualModifier)
                                .alpha(if (canRevealPageVideo) 0f else 1f)
                        )

                        if (pageVideoPath != null) {
                            AndroidEmbeddedExternalSurface(
                                modifier = Modifier
                                    .then(visualModifier)
                                    .aspectRatio(photoAspectRatio)
                                    .alpha(if (canRevealPageVideo) 1f else 0f),
                                isOpaque = false
                            ) {
                                onSurface { surface, _, _ ->
                                    pageSurface = surface
                                    surface.onDestroyed {
                                        if (pageSurface === surface) {
                                            pageSurface = null
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(gestureModifier)
                    )
                }
            }
        } else {
            FlyingHeroPhoto(
                photo = heroPhoto,
                startRect = heroStartRect,
                endRect = heroEndRect,
                startCornerDp = heroStartCornerDp,
                endCornerDp = heroEndCornerDp,
                isClosing = false,
                progressProvider = { transitionProgress.value },
                liveRectProvider = if (phase == PreviewPhase.InterruptDragging) {
                    { currentInterruptRect() }
                } else {
                    null
                },
                liveCornerDpProvider = if (phase == PreviewPhase.InterruptDragging) {
                    { (interruptBaseCornerDp + interruptDismissProgress() * 5f).coerceIn(0f, GridThumbnailCornerRadius.value) }
                } else {
                    null
                },
                topChromeClipYProvider = { boundsRegistry.topChromeClipY },
                topChromeClipEnabledProvider = { openingClippedBelowTopChrome },
                topChromeSliceAlphaProvider = { currentScrimAlpha() },
                isSelected = selectedIds.contains(heroPhoto.id),
                showSelectionControls = selectedIds.isNotEmpty(),
                selectionOverlayAlphaProvider = { computeSelectionOverlayAlpha(currentScrimAlpha()) },
                onRectUpdated = { rect ->
                    val clipY = boundsRegistry.topChromeClipY
                    if (openingClippedBelowTopChrome && clipY > 0f && rect.top >= clipY) {
                        openingClippedBelowTopChrome = false
                    }
                }
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            isOpeningPointerDown = true
                            var totalDx = 0f
                            var totalDy = 0f
                            var isDraggingDown = false
                            val velocityTracker = VelocityTracker()

                            try {
                                do {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull() ?: continue
                                    if (change.isConsumed) continue
                                    val delta = change.positionChange()

                                    if (!isDraggingDown) {
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        if (totalDy > touchSlop && abs(totalDy) > abs(totalDx) * 1.2f) {
                                            val t = transitionProgress.value.coerceIn(0f, 1f)
                                            val resolvedSize = if (viewportSize.width > 0 && viewportSize.height > 0) {
                                                viewportSize
                                            } else {
                                                boundsRegistry.rootSize
                                            }
                                            val fallbackEnd = heroEndRect ?: computePreviewTargetRect(
                                                viewportSize = resolvedSize,
                                                photoAspectRatio = resolvePhotoAspectRatio(heroPhoto),
                                                verticalOffsetPx = verticalOffsetPx
                                            )
                                            val start = heroStartRect
                                            val capturedRect = if (start != null) lerpRect(start, fallbackEnd, t) else fallbackEnd
                                            val capturedCorner = lerpFloat(heroStartCornerDp, heroEndCornerDp, t)
                                            val capturedScrim = lerpFloat(heroStartScrimAlpha, heroEndScrimAlpha, t).coerceIn(0f, 1f)
                                            val capturedChrome = t.coerceIn(0f, 1f)

                                            openingJob?.cancel()
                                            openingJob = null
                                            interruptBaseRect = capturedRect
                                            interruptBaseCornerDp = capturedCorner
                                            interruptBaseScrimAlpha = capturedScrim
                                            interruptBaseChromeAlpha = capturedChrome
                                            interruptDragX = totalDx
                                            interruptDragY = totalDy.coerceAtLeast(0f)
                                            phase = PreviewPhase.InterruptDragging
                                            isDraggingDown = true
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            change.consume()
                                        }
                                    } else {
                                        interruptDragX += delta.x
                                        interruptDragY = (interruptDragY + delta.y).coerceAtLeast(0f)
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        change.consume()
                                    }
                                } while (event.changes.any { it.pressed })
                            } finally {
                                isOpeningPointerDown = false
                            }

                            if (isDraggingDown) {
                                val velocity = velocityTracker.calculateVelocity()
                                val velocityY = velocity.y
                                val releaseRect = currentInterruptRect()
                                val releaseCorner = (interruptBaseCornerDp + interruptDismissProgress() * 5f)
                                    .coerceIn(0f, GridThumbnailCornerRadius.value)
                                val releaseScrim = currentScrimAlpha()
                                val releaseChrome = currentChromeAlpha()
                                val shouldDismiss = interruptDragY > dismissThresholdPx ||
                                    (velocityY > 1100f && interruptDragY > velocityDismissDragMinPx)

                                if (shouldDismiss) {
                                    startClosing(
                                        targetPhoto = heroPhoto,
                                        startRect = releaseRect,
                                        startCornerDp = releaseCorner,
                                        startScrimAlpha = releaseScrim,
                                        startChromeAlpha = releaseChrome,
                                        initialVelocity = Offset(velocity.x, velocity.y)
                                    )
                                } else {
                                    val resolvedSize = if (viewportSize.width > 0 && viewportSize.height > 0) {
                                        viewportSize
                                    } else {
                                        boundsRegistry.rootSize
                                    }
                                    val targetRect = computePreviewTargetRect(
                                        viewportSize = resolvedSize,
                                        photoAspectRatio = resolvePhotoAspectRatio(heroPhoto),
                                        verticalOffsetPx = verticalOffsetPx
                                    )
                                    launchOpeningAnimation(
                                        fromRect = releaseRect,
                                        toRect = targetRect,
                                        fromCornerDp = releaseCorner,
                                        fromScrimAlpha = releaseScrim
                                    )
                                }
                            } else if (openingAnimationFinished && phase == PreviewPhase.Opening) {
                                phase = PreviewPhase.Settled
                            }
                        }
                    }
            )
        }

        if (shouldPlay && (isLoading || (activeVideoPath != null && !isActivePagePlayerReady)) && phase == PreviewPhase.Settled && !isDraggingToDismiss) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        } // End recorded preview content layer

        val controlsEnabled = phase == PreviewPhase.Settled && !isDraggingToDismiss && !isImmersive
        val previewTopBarBrush = remember {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Black.copy(alpha = 0.92f),
                    0.35f to Color.Black.copy(alpha = 0.72f),
                    1.0f to Color.Black.copy(alpha = 0.36f)
                )
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .graphicsLayer { alpha = currentChromeAlpha() }
        ) {
            FrostedBackdrop(
                backdropLayer = backdropLayer,
                shape = RectangleShape,
                overlayColor = Color.Black.copy(alpha = 0.44f),
                overlayBrush = previewTopBarBrush,
                fallbackOverlayColor = Color.Black.copy(alpha = 0.68f),
                blurRadius = 22.dp,
                modifier = Modifier.matchParentSize()
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                PreviewTopBar(
                    photoName = activePhoto.name,
                    pageIndicator = "${pagerState.currentPage + 1} / ${photos.size}",
                    shouldPlay = shouldPlay,
                    isMuted = isMuted,
                    isSelected = isSelected,
                    isAllPhotosExpanded = isAllPhotosStripExpanded,
                    controlsEnabled = controlsEnabled,
                    interactive = !isImmersive,
                    alphaProvider = { 1f },
                    onTogglePlay = {
                        if (activePhoto.id == currentPhoto.id && (activeVideoPath != null || isLoading)) {
                            togglePlay = !togglePlay
                        }
                    },
                    onToggleMute = onToggleMute,
                    onToggleSelection = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onToggleSelection(activePhoto.id)
                    },
                    onToggleAllPhotos = { isAllPhotosStripExpanded = !isAllPhotosStripExpanded },
                    modifier = Modifier.onSizeChanged { topBarHeightPx = it.height }
                )

                AnimatedVisibility(
                    visible = isAllPhotosStripExpanded && controlsEnabled,
                    enter = expandVertically(
                        expandFrom = Alignment.Top,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeIn(tween(180)),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + fadeOut(tween(140))
                ) {
                    AllPhotosStrip(
                        photos = photos,
                        activePhotoId = activePhoto.id,
                        selectedIds = selectedIds,
                        onSelectPhoto = { targetPhoto ->
                            onPhotoChanged(targetPhoto)
                        },
                        modifier = Modifier.graphicsLayer {
                            val p = allPhotosBackProgress.value.coerceIn(0f, 1f)
                            scaleX = 1f - 0.04f * p
                            scaleY = 1f - 0.18f * p
                            alpha = (1f - 0.65f * p).coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun ClosingPhotoBackdropItem(
    playback: ClosingFlightPlayback,
    boundsRegistry: PhotoBoundsRegistry
) {
    val flight = playback.flight
    val context = LocalContext.current
    val requestWidth = flight.startRect.width.roundToInt().coerceAtLeast(1)
    val requestHeight = flight.startRect.height.roundToInt().coerceAtLeast(1)
    val imageRequest = remember(flight.photo.uri, flight.photo.id, requestWidth, requestHeight) {
        ImageRequest.Builder(context)
            .data(flight.photo.uri)
            .memoryCacheKey("photo_cache_${flight.photo.id}")
            .placeholderMemoryCacheKey("photo_cache_${flight.photo.id}")
            .crossfade(false)
            .size(requestWidth, requestHeight)
            .build()
    }
    val tintColor = MaterialTheme.colorScheme.primary
    val overlayAlphaProvider = {
        if (!playback.hasLiveDest) {
            0f
        } else {
            computeSelectionOverlayAlpha((flight.startScrimAlpha * (1f - playback.progress.value)).coerceIn(0f, 1f))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val t = playback.progress.value.coerceIn(0f, 1f)
                val rect = playback.computeRect(boundsRegistry, constraints.maxWidth, constraints.maxHeight)
                val cornerDp = lerpFloat(flight.startCornerDp, GridThumbnailCornerRadius.value, t)
                val targetWidth = rect.width.roundToInt().coerceAtLeast(1)
                val targetHeight = rect.height.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(targetWidth, targetHeight))

                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeWithLayer(
                        x = rect.left.roundToInt(),
                        y = rect.top.roundToInt()
                    ) {
                        if (!playback.hasLiveDest) {
                            alpha = 0f
                        }
                        if (cornerDp > 0.1f) {
                            shape = ContinuousRoundedRectangle(cornerDp.dp)
                            clip = true
                        }
                    }
                }
            }
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (flight.isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val overlayAlpha = overlayAlphaProvider()
                        if (overlayAlpha > 0.004f) {
                            drawRect(tintColor.copy(alpha = 0.28f * overlayAlpha))
                        }
                    }
            )
        }
        if (flight.showSelectionControls) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .graphicsLayer { alpha = overlayAlphaProvider() }
            ) {
                CircularSelectionCheckbox(
                    state = if (flight.isSelected) CircleCheckState.Checked else CircleCheckState.Unchecked,
                    onClick = null,
                    uncheckedColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
                )
            }
        }
    }
}

@Composable
internal fun ClosingPhotoOverlay(
    playback: ClosingFlightPlayback,
    boundsRegistry: PhotoBoundsRegistry,
    onFinished: () -> Unit
) {
    val flight = playback.flight
    val progress = playback.progress
    val momentumOffsetX = playback.momentumOffsetX
    val momentumOffsetY = playback.momentumOffsetY
    var clippedBelowTopChrome by remember(flight.id) {
        val initialClipY = boundsRegistry.topChromeClipY
        mutableStateOf(initialClipY > 0f && flight.startRect.top >= initialClipY)
    }
    var destPartiallyCoveredByTopChrome by remember(flight.id) {
        val initialClipY = boundsRegistry.topChromeClipY
        val initialDestTop = boundsRegistry.getBounds(flight.photo.id)?.top ?: Float.MAX_VALUE
        mutableStateOf(initialClipY > 0f && initialDestTop < initialClipY)
    }

    LaunchedEffect(flight.id) {
        progress.snapTo(0f)
        momentumOffsetX.snapTo(0f)
        momentumOffsetY.snapTo(0f)
        try {
            coroutineScope {
                launch { progress.animateTo(1f, previewSpring()) }
                if (abs(flight.initialVelocity.x) > 1f) {
                    launch {
                        momentumOffsetX.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 420f,
                                visibilityThreshold = 0.5f
                            ),
                            initialVelocity = flight.initialVelocity.x
                        )
                    }
                }
                if (abs(flight.initialVelocity.y) > 1f) {
                    launch {
                        momentumOffsetY.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 420f,
                                visibilityThreshold = 0.5f
                            ),
                            initialVelocity = flight.initialVelocity.y
                        )
                    }
                }
            }
        } finally {
            onFinished()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val scrimAlpha = (flight.startScrimAlpha * (1f - progress.value)).coerceIn(0f, 1f)
                    if (scrimAlpha > 0.002f) {
                        drawRect(color = Color.Black, alpha = scrimAlpha)
                    }
                }
        )

        val context = LocalContext.current
        val requestWidth = flight.startRect.width.roundToInt().coerceAtLeast(1)
        val requestHeight = flight.startRect.height.roundToInt().coerceAtLeast(1)
        val imageRequest = remember(flight.photo.uri, flight.photo.id, requestWidth, requestHeight) {
            ImageRequest.Builder(context)
                .data(flight.photo.uri)
                .memoryCacheKey("photo_cache_${flight.photo.id}")
                .placeholderMemoryCacheKey("photo_cache_${flight.photo.id}")
                .crossfade(false)
                .size(requestWidth, requestHeight)
                .build()
        }

        val tintColor = MaterialTheme.colorScheme.primary
        val closingOverlayAlphaProvider = {
            if (!playback.hasLiveDest) {
                0f
            } else {
                computeSelectionOverlayAlpha((flight.startScrimAlpha * (1f - progress.value)).coerceIn(0f, 1f))
            }
        }
        TopChromeClippedLayer(
            clipTopProvider = { boundsRegistry.topChromeClipY },
            enabledProvider = { clippedBelowTopChrome || destPartiallyCoveredByTopChrome },
            topSliceAlphaProvider = {
                if (clippedBelowTopChrome) {
                    0f
                } else {
                    (1f - progress.value * 1.4f).coerceIn(0f, 1f)
                }
            }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layout { measurable, constraints ->
                        val t = progress.value.coerceIn(0f, 1f)
                        val rect = playback.computeRect(boundsRegistry, constraints.maxWidth, constraints.maxHeight)
                        val liveDest = boundsRegistry.getBounds(flight.photo.id)
                        val topChromeClipY = boundsRegistry.topChromeClipY
                        if (liveDest != null) {
                            destPartiallyCoveredByTopChrome = topChromeClipY > 0f && liveDest.top < topChromeClipY
                        }
                        if (!clippedBelowTopChrome && topChromeClipY > 0f && rect.top >= topChromeClipY) {
                            clippedBelowTopChrome = true
                        }
                        val cornerDp = lerpFloat(flight.startCornerDp, GridThumbnailCornerRadius.value, t)
                        val scrimAlpha = (flight.startScrimAlpha * (1f - t)).coerceIn(0f, 1f)

                        flight.liveState.currentRect = rect
                        flight.liveState.currentCornerDp = cornerDp
                        flight.liveState.currentScrimAlpha = scrimAlpha

                        val targetWidth = rect.width.roundToInt().coerceAtLeast(1)
                        val targetHeight = rect.height.roundToInt().coerceAtLeast(1)
                        val placeable = measurable.measure(Constraints.fixed(targetWidth, targetHeight))

                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.placeWithLayer(
                                x = rect.left.roundToInt(),
                                y = rect.top.roundToInt()
                            ) {
                                if (liveDest == null) {
                                    alpha = (1f - t).coerceIn(0f, 1f)
                                }
                                if (cornerDp > 0.1f) {
                                    shape = ContinuousRoundedRectangle(cornerDp.dp)
                                    clip = true
                                }
                            }
                        }
                    }
            ) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = flight.photo.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (flight.isSelected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawBehind {
                                val overlayAlpha = closingOverlayAlphaProvider()
                                if (overlayAlpha > 0.004f) {
                                    drawRect(tintColor.copy(alpha = 0.28f * overlayAlpha))
                                }
                            }
                    )
                }
                if (flight.showSelectionControls) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .graphicsLayer { alpha = closingOverlayAlphaProvider() }
                    ) {
                        CircularSelectionCheckbox(
                            state = if (flight.isSelected) CircleCheckState.Checked else CircleCheckState.Unchecked,
                            onClick = null,
                            uncheckedColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
                        )
                    }
                }
            }
        }

        if (flight.startChromeAlpha > 0.01f) {
            PreviewTopBar(
                photoName = flight.photo.name,
                pageIndicator = "${flight.pageNumber} / ${flight.totalCount}",
                shouldPlay = false,
                isMuted = flight.isMuted,
                isSelected = flight.isSelected,
                controlsEnabled = false,
                interactive = false,
                alphaProvider = {
                    (flight.startChromeAlpha * (1f - progress.value * 2.2f)).coerceIn(0f, 1f)
                },
                backgroundColor = Color.Black.copy(alpha = 0.44f),
                onTogglePlay = {},
                onToggleMute = {},
                onToggleSelection = {},
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewTopBar(
    photoName: String,
    pageIndicator: String,
    shouldPlay: Boolean,
    isMuted: Boolean,
    isSelected: Boolean,
    isAllPhotosExpanded: Boolean = false,
    controlsEnabled: Boolean,
    interactive: Boolean,
    alphaProvider: () -> Float,
    backgroundColor: Color = Color.Transparent,
    onTogglePlay: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSelection: () -> Unit,
    onToggleAllPhotos: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val arrowRotation by animateFloatAsState(
        targetValue = if (isAllPhotosExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "AllPhotosChevronRotation"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = alphaProvider() }
            .background(backgroundColor)
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        enabled = controlsEnabled && interactive,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggleAllPhotos
                    )
            ) {
                Text(
                    text = photoName,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = pageIndicator,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall
                    )
                    if (interactive) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier
                                .size(14.dp)
                                .graphicsLayer { rotationZ = arrowRotation }
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                if (interactive) {
                    IconButton(
                        onClick = onTogglePlay,
                        enabled = controlsEnabled,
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
                        onClick = onToggleMute,
                        enabled = controlsEnabled,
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
                            onClick = { if (controlsEnabled) onToggleSelection() },
                            uncheckedColor = Color.White.copy(alpha = 0.22f)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.size(38.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (shouldPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(
                        modifier = Modifier.size(38.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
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
                            onClick = null,
                            uncheckedColor = Color.White.copy(alpha = 0.22f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AllPhotosStrip(
    photos: List<MotionPhoto>,
    activePhotoId: Long,
    selectedIds: Set<Long>,
    onSelectPhoto: (MotionPhoto) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val itemWidthPx = with(density) { 48.dp.roundToPx() }

    LaunchedEffect(activePhotoId, photos) {
        val targetIndex = photos.indexOfFirst { it.id == activePhotoId }
        if (targetIndex < 0) return@LaunchedEffect

        withFrameNanos { }
        val layoutInfo = listState.layoutInfo
        val viewportWidth = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
        val centerOffset = if (viewportWidth > 0) {
            -((viewportWidth - itemWidthPx) / 2).coerceAtLeast(0)
        } else {
            0
        }
        listState.animateScrollToItem(index = targetIndex, scrollOffset = centerOffset)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(vertical = 8.dp)
    ) {
        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(horizontal = 12.dp)
        ) {
            items(photos, key = { it.id }) { photo ->
                val isActive = photo.id == activePhotoId
                val isPhotoSelected = photo.id in selectedIds
                val shape = ContinuousRoundedRectangle(8.dp)
                val borderAlpha by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0f,
                    animationSpec = tween(durationMillis = 180),
                    label = "AllPhotosStripBorderAlpha"
                )
                val itemScale by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.93f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "AllPhotosStripScale"
                )
                val itemAlpha by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.78f,
                    animationSpec = tween(durationMillis = 180),
                    label = "AllPhotosStripAlpha"
                )
                val imageRequest = remember(photo.uri, photo.id) {
                    ImageRequest.Builder(context)
                        .data(photo.uri)
                        .memoryCacheKey("photo_cache_${photo.id}")
                        .placeholderMemoryCacheKey("photo_cache_${photo.id}")
                        .crossfade(false)
                        .build()
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .graphicsLayer {
                            scaleX = itemScale
                            scaleY = itemScale
                            alpha = itemAlpha
                        }
                        .clip(shape)
                        .then(
                            if (borderAlpha > 0.01f) {
                                Modifier.border(2.dp, Color.White.copy(alpha = borderAlpha), shape)
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onSelectPhoto(photo) }
                ) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = photo.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (isPhotoSelected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(3.dp)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewStaticImage(
    photo: MotionPhoto,
    photoAspectRatio: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageRequest = remember(photo.uri, photo.id) {
        ImageRequest.Builder(context)
            .data(photo.uri)
            .memoryCacheKey("photo_cache_${photo.id}")
            .placeholderMemoryCacheKey("photo_cache_${photo.id}")
            .crossfade(false)
            .build()
    }

    AsyncImage(
        model = imageRequest,
        contentDescription = photo.name,
        modifier = modifier.aspectRatio(photoAspectRatio),
        contentScale = ContentScale.Crop
    )
}

@Composable
private fun TopChromeClippedLayer(
    clipTopProvider: () -> Float,
    enabledProvider: () -> Boolean,
    topSliceAlphaProvider: () -> Float,
    content: @Composable () -> Unit
) {
    val topSlicePaint = remember { Paint() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                val clipTop = clipTopProvider()
                if (enabledProvider() && clipTop > 0f) {
                    clipRect(top = clipTop) {
                        this@drawWithContent.drawContent()
                    }
                    val topAlpha = topSliceAlphaProvider().coerceIn(0f, 1f)
                    if (topAlpha > 0.004f) {
                        clipRect(bottom = clipTop) {
                            if (topAlpha >= 0.996f) {
                                this@drawWithContent.drawContent()
                            } else {
                                topSlicePaint.alpha = topAlpha
                                drawContext.canvas.saveLayer(
                                    Rect(0f, 0f, size.width, clipTop),
                                    topSlicePaint
                                )
                                this@drawWithContent.drawContent()
                                drawContext.canvas.restore()
                            }
                        }
                    }
                } else {
                    drawContent()
                }
            }
    ) {
        content()
    }
}

@Composable
private fun FlyingHeroPhoto(
    photo: MotionPhoto,
    startRect: Rect?,
    endRect: Rect?,
    startCornerDp: Float,
    endCornerDp: Float,
    isClosing: Boolean,
    progressProvider: () -> Float,
    liveRectProvider: (() -> Rect)? = null,
    liveCornerDpProvider: (() -> Float)? = null,
    topChromeClipYProvider: () -> Float = { 0f },
    topChromeClipEnabledProvider: () -> Boolean = { false },
    topChromeSliceAlphaProvider: () -> Float = { 1f },
    isSelected: Boolean = false,
    showSelectionControls: Boolean = false,
    selectionOverlayAlphaProvider: () -> Float = { 0f },
    onRectUpdated: (Rect) -> Unit = {}
) {
    val context = LocalContext.current
    val tintColor = MaterialTheme.colorScheme.primary
    val requestRect = endRect ?: startRect
    val requestWidth = requestRect?.width?.roundToInt()?.coerceAtLeast(1)
    val requestHeight = requestRect?.height?.roundToInt()?.coerceAtLeast(1)
    val imageRequest = remember(photo.uri, photo.id, requestWidth, requestHeight) {
        ImageRequest.Builder(context)
            .data(photo.uri)
            .memoryCacheKey("photo_cache_${photo.id}")
            .placeholderMemoryCacheKey("photo_cache_${photo.id}")
            .crossfade(false)
            .apply {
                if (requestWidth != null && requestHeight != null) {
                    size(requestWidth, requestHeight)
                }
            }
            .build()
    }

    TopChromeClippedLayer(
        clipTopProvider = topChromeClipYProvider,
        enabledProvider = topChromeClipEnabledProvider,
        topSliceAlphaProvider = topChromeSliceAlphaProvider
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val t = progressProvider().coerceIn(0f, 1f)
                    val cornerDp = liveCornerDpProvider?.invoke() ?: lerpFloat(startCornerDp, endCornerDp, t)
                    val fallbackRect = startRect ?: endRect ?: Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    val rect = liveRectProvider?.invoke() ?: if (startRect != null && endRect != null) {
                        lerpRect(startRect, endRect, t)
                    } else {
                        fallbackRect
                    }
                    onRectUpdated(rect)
                    val targetWidth = rect.width.roundToInt().coerceAtLeast(1)
                    val targetHeight = rect.height.roundToInt().coerceAtLeast(1)
                    val placeable = measurable.measure(Constraints.fixed(targetWidth, targetHeight))

                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.placeWithLayer(
                            x = rect.left.roundToInt(),
                            y = rect.top.roundToInt()
                        ) {
                            if (liveRectProvider == null && (startRect == null || endRect == null)) {
                                val fadeFactor = if (isClosing) (1f - t) else t
                                alpha = fadeFactor.coerceIn(0f, 1f)
                                val fallbackScale = if (isClosing) lerpFloat(1f, 0.85f, t) else lerpFloat(0.85f, 1f, t)
                                scaleX = fallbackScale
                                scaleY = fallbackScale
                            }
                            if (cornerDp > 0.1f) {
                                shape = ContinuousRoundedRectangle(cornerDp.dp)
                                clip = true
                            }
                        }
                    }
                }
        ) {
            AsyncImage(
                model = imageRequest,
                contentDescription = photo.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val overlayAlpha = selectionOverlayAlphaProvider()
                            if (overlayAlpha > 0.004f) {
                                drawRect(tintColor.copy(alpha = 0.28f * overlayAlpha))
                            }
                        }
                )
            }
            if (showSelectionControls) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .graphicsLayer { alpha = selectionOverlayAlphaProvider() }
                ) {
                    CircularSelectionCheckbox(
                        state = if (isSelected) CircleCheckState.Checked else CircleCheckState.Unchecked,
                        onClick = null
                    )
                }
            }
        }
    }
}

private fun computeSelectionOverlayAlpha(scrimAlpha: Float): Float {
    return (((1f - scrimAlpha) - 0.65f) / 0.35f).coerceIn(0f, 1f)
}

private fun computeZoomBounds(
    containerSize: IntSize,
    photoAspectRatio: Float,
    targetScale: Float
): Pair<Float, Float> {
    if (containerSize.width <= 0 || containerSize.height <= 0 || targetScale <= 1f) {
        return 0f to 0f
    }
    val renderedRect = computePreviewTargetRect(
        viewportSize = containerSize,
        photoAspectRatio = photoAspectRatio,
        verticalOffsetPx = 0f
    )
    val maxOffsetX = ((renderedRect.width * targetScale - containerSize.width) / 2f).coerceAtLeast(0f)
    val maxOffsetY = ((renderedRect.height * targetScale - containerSize.height) / 2f).coerceAtLeast(0f)
    return maxOffsetX to maxOffsetY
}

private fun resolvePhotoAspectRatio(photo: MotionPhoto): Float {
    return if (photo.width > 0 && photo.height > 0) {
        photo.width.toFloat() / photo.height.toFloat()
    } else {
        1f
    }
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
    return start + (stop - start) * fraction
}
