package com.lsy223622.motionphotomanager.ui.components

import android.content.Context
import android.content.Intent
import android.location.Address
import android.location.Geocoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.R
import com.lsy223622.motionphotomanager.core.MotionPhotoFormat
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.data.MotionPhotoProcessingMode
import com.lsy223622.motionphotomanager.ui.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class ConsoleMode {
    Idle,
    Selecting,
    Confirming,
    Processing,
    Stopping
}

private enum class LeftLabelMode {
    Idle,
    Selecting,
    Processing
}

private enum class PrimaryButtonLabelMode {
    Action,
    Confirm,
    Stop
}

private const val BYTES_PER_MB = 1024.0 * 1024.0

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun BottomFloatingConsole(
    uiState: UiState,
    onStartProcessing: () -> Unit,
    onStopProcessing: () -> Unit,
    onSetConfirming: (Boolean) -> Unit,
    onClearSelection: () -> Unit = {},
    onPreviewPhoto: (MotionPhoto) -> Unit,
    isImmersiveInPreview: Boolean = false,
    detailsProgressInPreview: Float = 0f,
    previewBackProgress: Float = 0f,
    backdropLayer: GraphicsLayer? = null,
    backdropInvalidationKey: () -> Int = { 0 },
    onDragDetails: (Float) -> Unit = {},
    onSettleDetails: (Float) -> Unit = {},
    onExpandedDetailsHeightChanged: (totalHeightPx: Int, travelHeightPx: Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var showClearSelectionDialog by remember { mutableStateOf(false) }
    val isSelecting = uiState.selectedIds.isNotEmpty() && !uiState.isProcessing
    val showExpandedConsole = isSelecting || uiState.isProcessing
    val previewPhotoId = uiState.previewPhoto?.id
    val isInPreview = previewPhotoId != null
    val effectiveDetailsProgress = if (isInPreview) detailsProgressInPreview.coerceIn(0f, 1f) else 0f
    val isDetailsVisible = effectiveDetailsProgress > 0.005f
    val isZeroSelectionDetails = isInPreview && !showExpandedConsole && isDetailsVisible
    val isHiddenInPreview = isInPreview && (!showExpandedConsole || isImmersiveInPreview)
    val isFilmstripMode = isInPreview && (showExpandedConsole || isDetailsVisible)
    val density = LocalDensity.current
    val thumbItemWidthPx = with(density) { 44.dp.roundToPx() }
    val navBarBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    var surfaceCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val currentOnDragDetails by rememberUpdatedState(onDragDetails)
    val currentOnSettleDetails by rememberUpdatedState(onSettleDetails)
    val extraDetailsCache = remember { mutableStateMapOf<Long, PhotoExtraDetails>() }
    val detailsContentHeight = 360.dp
    val detailsExtraHeight = detailsContentHeight + if (showExpandedConsole) 0.dp else navBarBottom
    val targetExpandedDetailsHeightPx = with(density) {
        ((if (showExpandedConsole) 68.dp else 0.dp) + detailsContentHeight + navBarBottom).roundToPx()
    }
    val detailsTravelPx = with(density) { detailsExtraHeight.roundToPx().coerceAtLeast(1) }
    LaunchedEffect(targetExpandedDetailsHeightPx, detailsTravelPx) {
        onExpandedDetailsHeightChanged(targetExpandedDetailsHeightPx, detailsTravelPx)
    }
    val morphSpringDp = spring<Dp>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    val morphSpringFloat = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    val bottomActionPadding = 16.dp
    val collapsedConsoleHeight = 80.dp
    val cancelActionButtonWidth = 92.dp
    val confirmActionButtonWidth = 100.dp
    val consoleMode = when {
        uiState.isProcessing && uiState.isStopRequested -> ConsoleMode.Stopping
        uiState.isProcessing -> ConsoleMode.Processing
        uiState.isConfirming && isSelecting -> ConsoleMode.Confirming
        isSelecting -> ConsoleMode.Selecting
        else -> ConsoleMode.Idle
    }
    val confirmBackScope = rememberCoroutineScope()
    val confirmBackProgress = remember { Animatable(0f) }
    var confirmBackReboundJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(consoleMode) {
        if (consoleMode != ConsoleMode.Confirming) {
            confirmBackReboundJob?.cancel()
            confirmBackReboundJob = null
            confirmBackProgress.snapTo(0f)
        }
    }

    PredictiveBackHandler(
        enabled = !isInPreview && consoleMode == ConsoleMode.Confirming && !showClearSelectionDialog
    ) { backEvents ->
        confirmBackReboundJob?.cancel()
        confirmBackReboundJob = null
        try {
            backEvents.collect { event ->
                confirmBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            onSetConfirming(false)
        } catch (_: CancellationException) {
            confirmBackReboundJob = confirmBackScope.launch {
                confirmBackProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }
    val consoleTransition = updateTransition(
        targetState = consoleMode,
        label = "BottomConsoleTransition"
    )
    val outerHorizontalPadding by animateDpAsState(
        targetValue = if (isFilmstripMode) 0.dp else 16.dp,
        animationSpec = morphSpringDp,
        label = "ConsoleOuterHorizontalPadding"
    )
    val outerBottomPadding by animateDpAsState(
        targetValue = if (isFilmstripMode) 0.dp else 32.dp,
        animationSpec = morphSpringDp,
        label = "ConsoleOuterBottomPadding"
    )
    val baseTopCornerRadius by animateDpAsState(
        targetValue = if (isFilmstripMode) 20.dp else 40.dp,
        animationSpec = morphSpringDp,
        label = "ConsoleBaseTopCornerRadius"
    )
    val baseBottomCornerRadius by animateDpAsState(
        targetValue = if (isFilmstripMode) 0.dp else 40.dp,
        animationSpec = morphSpringDp,
        label = "ConsoleBaseBottomCornerRadius"
    )
    val consoleElevation by animateDpAsState(
        targetValue = if (isFilmstripMode) 0.dp else 8.dp,
        animationSpec = morphSpringDp,
        label = "ConsoleElevation"
    )
    val resolvedOuterHorizontalPadding = if (isZeroSelectionDetails) 0.dp else outerHorizontalPadding
    val resolvedOuterBottomPadding = if (isZeroSelectionDetails) 0.dp else outerBottomPadding
    val resolvedConsoleElevation = if (isZeroSelectionDetails) 0.dp else consoleElevation
    val resolvedTopCorner = if (isZeroSelectionDetails) 20.dp else baseTopCornerRadius
    val resolvedBottomCorner = if (isZeroSelectionDetails) 0.dp else baseBottomCornerRadius
    val resolvedSurfaceColor = Color.Transparent
    val consoleShape = ContinuousRoundedRectangle(
        topStart = resolvedTopCorner,
        topEnd = resolvedTopCorner,
        bottomEnd = resolvedBottomCorner,
        bottomStart = resolvedBottomCorner
    )
    val baseConsoleHeight by animateDpAsState(
        targetValue = when {
            isInPreview && showExpandedConsole -> 68.dp + navBarBottom
            consoleMode == ConsoleMode.Idle -> collapsedConsoleHeight
            else -> 140.dp
        },
        animationSpec = morphSpringDp,
        label = "ConsoleHeight"
    )
    val resolvedConsoleHeight = when {
        isInPreview && !showExpandedConsole && isDetailsVisible -> detailsExtraHeight * effectiveDetailsProgress
        isInPreview -> baseConsoleHeight + detailsExtraHeight * effectiveDetailsProgress
        else -> baseConsoleHeight
    }
    val consoleTranslationY by animateDpAsState(
        targetValue = if (isHiddenInPreview) 140.dp else 0.dp,
        animationSpec = morphSpringDp,
        label = "ConsoleTranslationY"
    )
    val consoleAlpha by animateFloatAsState(
        targetValue = if (isHiddenInPreview) 0f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "ConsoleAlpha"
    )
    val effectivePreviewBack = if (isInPreview) previewBackProgress.coerceIn(0f, 1f) else 0f
    val resolvedConsoleTranslationY = (if (isInPreview && !showExpandedConsole && isDetailsVisible) {
        0.dp
    } else {
        consoleTranslationY
    }) + (20.dp * effectivePreviewBack)
    val resolvedConsoleAlpha = (if (isInPreview && !showExpandedConsole && isDetailsVisible) {
        if (isImmersiveInPreview) 0f else effectiveDetailsProgress
    } else {
        consoleAlpha
    }) * (1f - effectivePreviewBack * 2.2f).coerceIn(0f, 1f)
    val bottomActionRowAlpha by animateFloatAsState(
        targetValue = if (isFilmstripMode) 0f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "BottomActionRowAlpha"
    )
    val resolvedBottomActionRowAlpha = if (isZeroSelectionDetails) 0f else bottomActionRowAlpha
    val bottomActionRowTranslationY by animateDpAsState(
        targetValue = if (isFilmstripMode) 72.dp else 0.dp,
        animationSpec = morphSpringDp,
        label = "BottomActionRowTranslationY"
    )
    val summaryLine1Color by animateColorAsState(
        targetValue = if (isFilmstripMode) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 200),
        label = "SummaryLine1Color"
    )
    val summaryLine2Color by animateColorAsState(
        targetValue = if (isFilmstripMode) Color.White else MaterialTheme.colorScheme.primary,
        animationSpec = tween(durationMillis = 200),
        label = "SummaryLine2Color"
    )
    val resolvedOverflowEdgeColor = Color.Transparent
    val selectedBadgeProgress by animateFloatAsState(
        targetValue = if (isInPreview && showExpandedConsole) 1f else 0f,
        animationSpec = morphSpringFloat,
        label = "SelectedBadgeProgress"
    )
    val filmstripHorizontalPadding by animateDpAsState(
        targetValue = if (isFilmstripMode) 16.dp else 24.dp,
        animationSpec = morphSpringDp,
        label = "FilmstripHorizontalPadding"
    )
    val filmstripTopPadding by animateDpAsState(
        targetValue = if (isFilmstripMode) 8.dp else 14.dp,
        animationSpec = morphSpringDp,
        label = "FilmstripTopPadding"
    )
    val thumbnailListState = rememberLazyListState()
    var previousDisplayPhotoIds by remember { mutableStateOf<List<Long>>(emptyList()) }

    val displayPhotos = remember(uiState.photos, uiState.selectedIds, uiState.processingPhotoIds, uiState.isProcessing) {
        val photoById = uiState.photos.associateBy { it.id }
        if (uiState.isProcessing) {
            uiState.processingPhotoIds.mapNotNull(photoById::get)
        } else {
            uiState.photos.filter { it.id in uiState.selectedIds }
        }
    }
    var renderedDisplayPhotos by remember { mutableStateOf(displayPhotos) }
    if (displayPhotos.isNotEmpty()) {
        renderedDisplayPhotos = displayPhotos
    }
    val highlightedPhotoId = if (uiState.isProcessing) uiState.currentProcessingPhotoId else null
    val selectionPhotoBytes = displayPhotos.sumOf { calculatePhotoBytes(it) }
    val selectionVideoBytes = displayPhotos.sumOf { calculateVideoBytes(it) }
    val selectionOriginalBytes = displayPhotos.sumOf { it.totalAssetBytes }
    val selectionConvertedBytes = displayPhotos.sumOf { calculateConvertedBytes(it, uiState.processingMode) }
    val context = LocalContext.current
    val summaryLine1Text = if (uiState.processingMode == MotionPhotoProcessingMode.SPLIT_BOTH) {
        val photoMb = if (uiState.isProcessing) {
            uiState.processedPhotoBytes.toDouble() / BYTES_PER_MB
        } else {
            selectionPhotoBytes.toDouble() / BYTES_PER_MB
        }
        stringResource(R.string.photo_file_mb, photoMb)
    } else {
        val originalMb = if (uiState.isProcessing) {
            uiState.processedOriginalBytes.toDouble() / BYTES_PER_MB
        } else {
            selectionOriginalBytes.toDouble() / BYTES_PER_MB
        }
        stringResource(R.string.original_file_mb, originalMb)
    }
    val summaryLine2Text = if (uiState.processingMode == MotionPhotoProcessingMode.SPLIT_BOTH) {
        val videoMb = if (uiState.isProcessing) {
            uiState.processedVideoBytes.toDouble() / BYTES_PER_MB
        } else {
            selectionVideoBytes.toDouble() / BYTES_PER_MB
        }
        stringResource(R.string.video_file_mb, videoMb)
    } else {
        val convertedMb = if (uiState.isProcessing) {
            uiState.processedConvertedBytes.toDouble() / BYTES_PER_MB
        } else {
            selectionConvertedBytes.toDouble() / BYTES_PER_MB
        }
        stringResource(R.string.converted_file_mb, convertedMb)
    }
    val primaryActionText = when (uiState.processingMode) {
        MotionPhotoProcessingMode.PHOTO_ONLY -> stringResource(R.string.action_remove_motion)
        MotionPhotoProcessingMode.VIDEO_ONLY -> stringResource(R.string.action_extract_motion)
        MotionPhotoProcessingMode.SPLIT_BOTH -> stringResource(R.string.action_split_motion)
        MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD,
        MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO -> stringResource(R.string.action_convert_motion)
    }
    val processingThumbnailIndicatorColor = MaterialTheme.colorScheme.primary

    val primaryButtonContainerColor by consoleTransition.animateColor(
        transitionSpec = { tween(durationMillis = 220) },
        label = "PrimaryButtonContainerColor"
    ) { mode ->
        when (mode) {
            ConsoleMode.Stopping -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
            ConsoleMode.Processing -> MaterialTheme.colorScheme.error
            ConsoleMode.Selecting, ConsoleMode.Confirming -> MaterialTheme.colorScheme.primary
            ConsoleMode.Idle -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
        }
    }
    val primaryButtonContentColor by consoleTransition.animateColor(
        transitionSpec = { tween(durationMillis = 220) },
        label = "PrimaryButtonContentColor"
    ) { mode ->
        when (mode) {
            ConsoleMode.Processing, ConsoleMode.Stopping -> MaterialTheme.colorScheme.onError
            ConsoleMode.Selecting, ConsoleMode.Confirming -> MaterialTheme.colorScheme.onPrimary
            ConsoleMode.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    val cancelButtonWidth by consoleTransition.animateDp(
        transitionSpec = {
            spring<Dp>(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "CancelButtonWidth"
    ) { mode ->
        if (mode == ConsoleMode.Confirming) cancelActionButtonWidth else 0.dp
    }
    val confirmButtonWidth by consoleTransition.animateDp(
        transitionSpec = {
            spring<Dp>(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "ConfirmButtonWidth"
    ) { mode ->
        when (mode) {
            ConsoleMode.Confirming, ConsoleMode.Processing, ConsoleMode.Stopping -> confirmActionButtonWidth
            ConsoleMode.Idle, ConsoleMode.Selecting -> 160.dp
        }
    }
    val actionButtonsGap by consoleTransition.animateDp(
        transitionSpec = {
            spring<Dp>(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "ActionButtonsGap"
    ) { mode ->
        if (mode == ConsoleMode.Confirming) 8.dp else 0.dp
    }
    val cancelButtonAlpha by consoleTransition.animateFloat(
        transitionSpec = { tween(durationMillis = 180) },
        label = "CancelButtonAlpha"
    ) { mode ->
        if (mode == ConsoleMode.Confirming) 1f else 0f
    }

    val leftLabelMode = when (consoleMode) {
        ConsoleMode.Processing, ConsoleMode.Stopping -> LeftLabelMode.Processing
        ConsoleMode.Selecting, ConsoleMode.Confirming -> LeftLabelMode.Selecting
        ConsoleMode.Idle -> LeftLabelMode.Idle
    }
    val primaryLabelMode = when (consoleMode) {
        ConsoleMode.Processing, ConsoleMode.Stopping -> PrimaryButtonLabelMode.Stop
        ConsoleMode.Confirming -> PrimaryButtonLabelMode.Confirm
        ConsoleMode.Idle, ConsoleMode.Selecting -> PrimaryButtonLabelMode.Action
    }

    LaunchedEffect(displayPhotos) {
        val currentDisplayPhotoIds = displayPhotos.map { it.id }
        val addedPhotoId = currentDisplayPhotoIds.firstOrNull { it !in previousDisplayPhotoIds }
        val scrollTargetIndex = if (addedPhotoId != null) currentDisplayPhotoIds.indexOf(addedPhotoId) else -1
        previousDisplayPhotoIds = currentDisplayPhotoIds

        if (scrollTargetIndex >= 0 && displayPhotos.isNotEmpty()) {
            val targetIndex = scrollTargetIndex.coerceAtMost(displayPhotos.lastIndex)
            withFrameNanos { }
            val layoutInfo = thumbnailListState.layoutInfo
            val targetItemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
            val isFullyVisible = targetItemInfo != null &&
                targetItemInfo.offset >= layoutInfo.viewportStartOffset &&
                targetItemInfo.offset + targetItemInfo.size <= layoutInfo.viewportEndOffset

            if (!isFullyVisible) {
                thumbnailListState.animateScrollToItem(index = targetIndex)
            }
        }
    }

    LaunchedEffect(previewPhotoId, renderedDisplayPhotos) {
        val previewId = previewPhotoId ?: return@LaunchedEffect
        val targetIndex = renderedDisplayPhotos.indexOfFirst { it.id == previewId }
        if (targetIndex < 0) return@LaunchedEffect

        withFrameNanos { }
        val layoutInfo = thumbnailListState.layoutInfo
        val viewportWidth = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
        val centerOffset = if (viewportWidth > 0) {
            -((viewportWidth - thumbItemWidthPx) / 2).coerceAtLeast(0)
        } else {
            0
        }
        thumbnailListState.animateScrollToItem(index = targetIndex, scrollOffset = centerOffset)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = resolvedOuterHorizontalPadding,
                end = resolvedOuterHorizontalPadding,
                bottom = resolvedOuterBottomPadding
            )
            .height(resolvedConsoleHeight)
            .onGloballyPositioned { surfaceCoords = it }
            .graphicsLayer {
                translationY = resolvedConsoleTranslationY.toPx()
                alpha = resolvedConsoleAlpha
            }
            .then(
                if (isInPreview && !isImmersiveInPreview) {
                    Modifier.pointerInput(isInPreview, isImmersiveInPreview) {
                        val touchSlop = viewConfiguration.touchSlop
                        fun toRoot(localPos: Offset): Offset {
                            return surfaceCoords?.takeIf { it.isAttached }?.localToRoot(localPos) ?: localPos
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var lastRootPos = toRoot(down.position)
                            var totalDx = 0f
                            var totalDy = 0f
                            var isVerticalDrag = false
                            var isHorizontalLocked = false
                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, lastRootPos)

                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: continue
                                if (change.isConsumed) continue
                                val rootPos = toRoot(change.position)
                                val delta = rootPos - lastRootPos
                                lastRootPos = rootPos

                                if (!isVerticalDrag && !isHorizontalLocked) {
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                        isVerticalDrag = true
                                        currentOnDragDetails(totalDy)
                                        velocityTracker.addPosition(change.uptimeMillis, rootPos)
                                        change.consume()
                                    } else if (abs(totalDx) > touchSlop) {
                                        isHorizontalLocked = true
                                    }
                                } else if (isVerticalDrag) {
                                    currentOnDragDetails(delta.y)
                                    velocityTracker.addPosition(change.uptimeMillis, rootPos)
                                    change.consume()
                                }
                            } while (event.changes.any { it.pressed })

                            if (isVerticalDrag) {
                                currentOnSettleDetails(velocityTracker.calculateVelocity().y)
                            }
                        }
                    }
                } else {
                    Modifier
                }
            ),
        shape = consoleShape,
        color = resolvedSurfaceColor,
        tonalElevation = 0.dp,
        shadowElevation = resolvedConsoleElevation
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val frostedOverlayColor = if (isFilmstripMode) {
                lerp(
                    Color.Black.copy(alpha = 0.44f),
                    Color(0xFF141416).copy(alpha = 0.84f),
                    effectiveDetailsProgress
                )
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
            }
            val frostedFallbackColor = if (isFilmstripMode) {
                lerp(
                    Color.Black.copy(alpha = 0.72f),
                    Color(0xFF161618).copy(alpha = 0.94f),
                    effectiveDetailsProgress
                )
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f)
            }
            FrostedBackdrop(
                backdropLayer = backdropLayer,
                shape = consoleShape,
                overlayColor = frostedOverlayColor,
                fallbackOverlayColor = frostedFallbackColor,
                blurRadius = 24.dp,
                invalidationKey = {
                    backdropInvalidationKey() * 31 +
                        resolvedConsoleTranslationY.value.roundToInt() * 7 +
                        resolvedConsoleHeight.value.roundToInt() * 3 +
                        (if (isInPreview) 1 else 0)
                },
                modifier = Modifier.matchParentSize()
            )
            AnimatedVisibility(
                visible = showExpandedConsole,
                enter = slideInVertically(
                    initialOffsetY = { it / 2 },
                    animationSpec = spring<IntOffset>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                exit = slideOutVertically(
                    targetOffsetY = { it / 2 },
                    animationSpec = spring<IntOffset>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) + fadeOut(animationSpec = tween(durationMillis = 160)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                val hasLeftOverflow by remember(renderedDisplayPhotos) {
                    derivedStateOf {
                        val info = thumbnailListState.layoutInfo
                        info.visibleItemsInfo.firstOrNull()?.let { item ->
                            item.index > 0 || item.offset < info.viewportStartOffset
                        } == true
                    }
                }
                val hasRightOverflow by remember(renderedDisplayPhotos) {
                    derivedStateOf {
                        val info = thumbnailListState.layoutInfo
                        info.visibleItemsInfo.lastOrNull()?.let { item ->
                            item.index < renderedDisplayPhotos.lastIndex ||
                                item.offset + item.size > info.viewportEndOffset
                        } == true
                    }
                }
                val leftOverflowAlpha by animateFloatAsState(
                    targetValue = if (hasLeftOverflow) 1f else 0f,
                    animationSpec = tween(durationMillis = 160),
                    label = "LeftOverflowAlpha"
                )
                val rightOverflowAlpha by animateFloatAsState(
                    targetValue = if (hasRightOverflow) 1f else 0f,
                    animationSpec = tween(durationMillis = 160),
                    label = "RightOverflowAlpha"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = filmstripHorizontalPadding,
                            top = filmstripTopPadding,
                            end = filmstripHorizontalPadding,
                            bottom = 8.dp
                        ),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SubcomposeLayout(modifier = Modifier.fillMaxWidth()) { constraints ->
                        val spacingPx = 8.dp.roundToPx()
                        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)

                        val summaryPlaceables = subcompose("summary") {
                            Column(horizontalAlignment = Alignment.Start) {
                                Text(
                                    text = summaryLine1Text,
                                    color = summaryLine1Color,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = summaryLine2Text,
                                    color = summaryLine2Color,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }.map { it.measure(looseConstraints) }

                        val badgePlaceables = subcompose("selectedBadge") {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = summaryLine1Color,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${uiState.selectedIds.size}",
                                    color = summaryLine2Color,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }.map { it.measure(looseConstraints) }

                        val badgeProgress = selectedBadgeProgress.coerceIn(0f, 1f)
                        val badgeWidth = badgePlaceables.maxOfOrNull { it.width } ?: 0
                        val badgeGapPx = 10.dp.roundToPx()
                        val occupiedBadgeWidth = ((badgeWidth + badgeGapPx) * badgeProgress).roundToInt()

                        val summaryWidth = summaryPlaceables.maxOfOrNull { it.width } ?: 0
                        val summaryHeight = summaryPlaceables.maxOfOrNull { it.height } ?: 0
                        val listMaxWidth = (constraints.maxWidth - summaryWidth - spacingPx - occupiedBadgeWidth).coerceAtLeast(0)

                        val listPlaceables = subcompose("thumbnails") {
                            Box(modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                LazyRow(
                                    state = thumbnailListState,
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    contentPadding = PaddingValues(end = 16.dp)
                                ) {
                                    items(renderedDisplayPhotos, key = { it.id }) { photo ->
                                        val imageRequest = remember(photo.uri, photo.id) {
                                            ImageRequest.Builder(context)
                                                .data(photo.uri)
                                                .memoryCacheKey("photo_cache_${photo.id}")
                                                .placeholderMemoryCacheKey("photo_cache_${photo.id}")
                                                .crossfade(false)
                                                .build()
                                        }
                                        val shape = ContinuousRoundedRectangle(8.dp)
                                        val isHighlighted = photo.id == highlightedPhotoId
                                        val isActivePreviewThumb = isInPreview && photo.id == previewPhotoId
                                        val activeBorderAlpha by animateFloatAsState(
                                            targetValue = if (isActivePreviewThumb) 1f else 0f,
                                            animationSpec = tween(durationMillis = 200),
                                            label = "ActivePreviewBorderAlpha"
                                        )
                                        val thumbScale by animateFloatAsState(
                                            targetValue = if (isFilmstripMode && !isActivePreviewThumb) 0.93f else 1f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            ),
                                            label = "ActivePreviewThumbScale"
                                        )
                                        val thumbAlpha by animateFloatAsState(
                                            targetValue = if (isFilmstripMode && !isActivePreviewThumb) 0.78f else 1f,
                                            animationSpec = tween(durationMillis = 200),
                                            label = "ActivePreviewThumbAlpha"
                                        )
                                        Box(
                                            modifier = Modifier
                                                .animateItem(
                                                    fadeInSpec = tween(durationMillis = 180),
                                                    placementSpec = spring(
                                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                                        stiffness = Spring.StiffnessMediumLow
                                                    ),
                                                    fadeOutSpec = tween(durationMillis = 140)
                                                )
                                                .width(44.dp)
                                                .height(50.dp),
                                            contentAlignment = Alignment.TopCenter
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .graphicsLayer {
                                                        scaleX = thumbScale
                                                        scaleY = thumbScale
                                                        alpha = thumbAlpha
                                                    }
                                                    .clip(shape)
                                                    .then(
                                                        if (activeBorderAlpha > 0.01f) {
                                                            Modifier.border(
                                                                2.dp,
                                                                Color.White.copy(alpha = activeBorderAlpha),
                                                                shape
                                                            )
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .clickable(enabled = !isHiddenInPreview) { onPreviewPhoto(photo) }
                                            ) {
                                                AsyncImage(
                                                    model = imageRequest,
                                                    contentDescription = null,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .clip(shape),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }

                                            androidx.compose.animation.AnimatedVisibility(
                                                visible = isHighlighted,
                                                enter = fadeIn(tween(160)) + scaleIn(
                                                    initialScale = 0.6f,
                                                    animationSpec = tween(160)
                                                ),
                                                exit = fadeOut(tween(120)) + scaleOut(
                                                    targetScale = 0.6f,
                                                    animationSpec = tween(120)
                                                ),
                                                modifier = Modifier.align(Alignment.BottomCenter)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(22.dp)
                                                        .height(3.dp)
                                                        .clip(ContinuousRoundedRectangle(2.dp))
                                                        .background(processingThumbnailIndicatorColor)
                                                )
                                            }
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .width(8.dp)
                                        .fillMaxHeight()
                                        .graphicsLayer { alpha = leftOverflowAlpha }
                                        .background(
                                            Brush.horizontalGradient(
                                                colors = listOf(
                                                    resolvedOverflowEdgeColor,
                                                    resolvedOverflowEdgeColor.copy(alpha = 0f)
                                                )
                                            )
                                        )
                                )

                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(8.dp)
                                        .fillMaxHeight()
                                        .graphicsLayer { alpha = rightOverflowAlpha }
                                        .background(
                                            Brush.horizontalGradient(
                                                colors = listOf(
                                                    resolvedOverflowEdgeColor.copy(alpha = 0f),
                                                    resolvedOverflowEdgeColor
                                                )
                                            )
                                        )
                                )
                            }
                        }.map {
                            it.measure(looseConstraints.copy(minWidth = listMaxWidth, maxWidth = listMaxWidth))
                        }

                        val listHeight = listPlaceables.maxOfOrNull { it.height } ?: 0
                        val layoutHeight = maxOf(summaryHeight, listHeight)
                        val thumbnailHeightPx = 44.dp.roundToPx()
                        val listTop = (layoutHeight - listHeight) / 2
                        layout(constraints.maxWidth, layoutHeight) {
                            badgePlaceables.forEach {
                                if (badgeProgress > 0.01f) {
                                    it.placeRelativeWithLayer(
                                        x = 0,
                                        y = listTop + (thumbnailHeightPx - it.height) / 2
                                    ) {
                                        alpha = badgeProgress
                                        translationX = (1f - badgeProgress) * (badgeWidth + badgeGapPx).toFloat()
                                    }
                                }
                            }
                            listPlaceables.forEach {
                                it.placeRelative(occupiedBadgeWidth, (layoutHeight - it.height) / 2)
                            }
                            summaryPlaceables.forEach {
                                it.placeRelative(
                                    x = constraints.maxWidth - it.width,
                                    y = listTop + (thumbnailHeightPx - it.height) / 2
                                )
                            }
                        }
                    }
                }
            }

            if (isDetailsVisible) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (showExpandedConsole) 68.dp else 0.dp)
                        .graphicsLayer { alpha = effectiveDetailsProgress }
                ) {
                    uiState.previewPhoto?.let { photo ->
                        PhotoDetailsContent(
                            photo = photo,
                            previewVideoPath = uiState.previewVideoPath,
                            extraDetailsCache = extraDetailsCache,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = navBarBottom + 12.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = bottomActionRowTranslationY.toPx()
                        alpha = resolvedBottomActionRowAlpha
                    }
                    .padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = bottomActionPadding),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedContent(
                    targetState = leftLabelMode,
                    transitionSpec = {
                        fadeIn(tween(durationMillis = 150)) togetherWith fadeOut(tween(durationMillis = 90))
                    },
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .combinedClickable(
                            enabled = !isInPreview && leftLabelMode == LeftLabelMode.Selecting,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showClearSelectionDialog = true
                            }
                        ),
                    contentAlignment = Alignment.CenterStart,
                    label = "ConsoleLeftLabel"
                ) { mode ->
                    when (mode) {
                        LeftLabelMode.Idle -> Text(
                            text = stringResource(R.string.select_photos),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LeftLabelMode.Selecting -> Text(
                            text = stringResource(R.string.selected_count, uiState.selectedIds.size),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                        LeftLabelMode.Processing -> Text(
                            text = stringResource(R.string.progress_fraction, uiState.progress, uiState.totalToProcess),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                val confirmBackP = if (consoleMode == ConsoleMode.Confirming) {
                    confirmBackProgress.value.coerceIn(0f, 1f)
                } else {
                    0f
                }
                val effectiveCancelWidth = cancelButtonWidth * (1f - 0.35f * confirmBackP)
                val effectiveCancelAlpha = (cancelButtonAlpha * (1f - 0.70f * confirmBackP)).coerceIn(0f, 1f)
                val effectiveButtonsGap = actionButtonsGap * (1f - 0.35f * confirmBackP)

                Row(
                    modifier = Modifier.height(48.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.width(effectiveCancelWidth).fillMaxHeight()
                    ) {
                        if (effectiveCancelWidth > 0.dp) {
                            Button(
                                onClick = { onSetConfirming(false) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val s = 1f - 0.10f * confirmBackP
                                        scaleX = s
                                        scaleY = s
                                    }
                                    .alpha(effectiveCancelAlpha),
                                shape = ContinuousRoundedRectangle(25.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.cancel),
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(effectiveButtonsGap))

                    Box(
                        modifier = Modifier.width(confirmButtonWidth).fillMaxHeight()
                    ) {
                        Button(
                            onClick = {
                                when {
                                    uiState.isProcessing -> onStopProcessing()
                                    uiState.isConfirming -> onStartProcessing()
                                    isSelecting -> onSetConfirming(true)
                                }
                            },
                            enabled = !isInPreview && (!uiState.isProcessing || !uiState.isStopRequested),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryButtonContainerColor,
                                contentColor = primaryButtonContentColor,
                                disabledContainerColor = primaryButtonContainerColor,
                                disabledContentColor = primaryButtonContentColor
                            ),
                            modifier = Modifier.fillMaxSize(),
                            shape = ContinuousRoundedRectangle(25.dp),
                            contentPadding = if (uiState.isConfirming || uiState.isProcessing) {
                                PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            } else {
                                PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                            }
                        ) {
                            AnimatedContent(
                                targetState = primaryLabelMode,
                                transitionSpec = {
                                    fadeIn(tween(durationMillis = 150)) togetherWith fadeOut(tween(durationMillis = 90))
                                },
                                contentAlignment = Alignment.Center,
                                label = "PrimaryButtonLabel"
                            ) { mode ->
                                when (mode) {
                                    PrimaryButtonLabelMode.Action -> Text(
                                        text = primaryActionText,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    PrimaryButtonLabelMode.Confirm -> Text(
                                        text = stringResource(R.string.confirm),
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip
                                    )
                                    PrimaryButtonLabelMode.Stop -> Text(
                                        text = stringResource(R.string.stop),
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearSelectionDialog && uiState.selectedIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showClearSelectionDialog = false },
            title = { Text(stringResource(R.string.clear_selection_title)) },
            text = { Text(stringResource(R.string.clear_selection_message, uiState.selectedIds.size)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearSelectionDialog = false
                        onClearSelection()
                    }
                ) {
                    Text(stringResource(R.string.clear_selection_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearSelectionDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

private fun calculateConvertedBytes(
    photo: MotionPhoto,
    mode: MotionPhotoProcessingMode
): Long {
    val videoBytes = calculateVideoBytes(photo)
    val photoBytes = calculatePhotoBytes(photo)
    return when (mode) {
        MotionPhotoProcessingMode.PHOTO_ONLY -> photoBytes
        MotionPhotoProcessingMode.VIDEO_ONLY -> videoBytes
        MotionPhotoProcessingMode.SPLIT_BOTH,
        MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD,
        MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO -> photoBytes + videoBytes
    }
}

private fun calculatePhotoBytes(photo: MotionPhoto): Long {
    return photo.effectivePhotoBytes
}

private fun calculateVideoBytes(photo: MotionPhoto): Long {
    return photo.effectiveVideoBytes
}

private data class PhotoExtraDetails(
    val videoDurationMs: Long? = null,
    val deviceName: String? = null,
    val cameraParams: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationName: String? = null
)

@Composable
private fun PhotoDetailsContent(
    photo: MotionPhoto,
    previewVideoPath: String?,
    extraDetailsCache: MutableMap<Long, PhotoExtraDetails>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dateFormatPattern = stringResource(R.string.detail_date_format)
    val unknownText = stringResource(R.string.detail_unknown)
    val extraDetails = extraDetailsCache[photo.id] ?: PhotoExtraDetails()
    var showOpenMapDialog by remember(photo.id) { mutableStateOf(false) }

    LaunchedEffect(photo.id, previewVideoPath) {
        val cached = extraDetailsCache[photo.id]
        if (cached != null && (cached.videoDurationMs != null || previewVideoPath == null)) {
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            val durationMs = cached?.videoDurationMs ?: previewVideoPath?.let { path ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(path)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }

            if (cached != null) {
                return@withContext cached.copy(videoDurationMs = durationMs)
            }

            var deviceName: String? = null
            var cameraParams: String? = null
            var latitude: Double? = null
            var longitude: Double? = null
            runCatching {
                val originalUri = runCatching { MediaStore.setRequireOriginal(photo.uri) }
                    .getOrDefault(photo.uri)
                val stream = runCatching { context.contentResolver.openInputStream(originalUri) }
                    .getOrNull()
                    ?: context.contentResolver.openInputStream(photo.uri)
                stream?.use { inputStream ->
                    val exif = ExifInterface(inputStream)
                    val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                    val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                    deviceName = when {
                        model.isNotEmpty() && make.isNotEmpty() && model.startsWith(make, ignoreCase = true) -> model
                        model.isNotEmpty() && make.isNotEmpty() -> "$make $model"
                        model.isNotEmpty() -> model
                        make.isNotEmpty() -> make
                        else -> null
                    }

                    val parts = buildList {
                        val focal35 = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
                        if (focal35 > 0) {
                            add("${focal35}mm")
                        } else {
                            val focalRaw = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
                            if (focalRaw > 0.0) {
                                add(String.format(Locale.getDefault(), "%.1fmm", focalRaw))
                            }
                        }

                        val fNumber = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
                        if (fNumber > 0.0) {
                            val formattedF = if (fNumber % 1.0 == 0.0) {
                                String.format(Locale.getDefault(), "f/%.0f", fNumber)
                            } else {
                                String.format(Locale.getDefault(), "f/%.1f", fNumber)
                            }
                            add(formattedF)
                        }

                        val exposureSec = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
                        if (exposureSec > 0.0) {
                            val formattedShutter = if (exposureSec < 0.5) {
                                val denom = (1.0 / exposureSec).roundToInt().coerceAtLeast(1)
                                "1/${denom}s"
                            } else {
                                String.format(Locale.getDefault(), "%.1fs", exposureSec)
                            }
                            add(formattedShutter)
                        }

                        val iso = (exif.getAttribute("PhotographicSensitivity")
                            ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS))?.trim()
                        if (!iso.isNullOrEmpty()) {
                            add("ISO $iso")
                        }
                    }
                    if (parts.isNotEmpty()) {
                        cameraParams = parts.joinToString(" · ")
                    }

                    @Suppress("DEPRECATION")
                    val latLong = FloatArray(2)
                    @Suppress("DEPRECATION")
                    if (exif.getLatLong(latLong) && (abs(latLong[0]) > 0.0001f || abs(latLong[1]) > 0.0001f)) {
                        latitude = latLong[0].toDouble()
                        longitude = latLong[1].toDouble()
                    }
                }
            }

            val locationName = if (latitude != null && longitude != null) {
                reverseGeocodeLocation(context, latitude, longitude)
            } else {
                null
            }

            PhotoExtraDetails(
                videoDurationMs = durationMs,
                deviceName = deviceName,
                cameraParams = cameraParams,
                latitude = latitude,
                longitude = longitude,
                locationName = locationName
            )
        }
        extraDetailsCache[photo.id] = loaded
    }

    val formattedDate = remember(photo.id, photo.dateTaken, photo.dateModified, dateFormatPattern) {
        val timestamp = when {
            photo.dateTaken > 0L -> photo.dateTaken
            photo.dateModified > 0L -> photo.dateModified * 1000L
            else -> 0L
        }
        if (timestamp > 0L) {
            SimpleDateFormat(dateFormatPattern, Locale.getDefault()).format(Date(timestamp))
        } else {
            unknownText
        }
    }
    val resolutionText = remember(photo.width, photo.height, unknownText) {
        if (photo.width > 0 && photo.height > 0) {
            "${photo.width} × ${photo.height}"
        } else {
            unknownText
        }
    }
    val locationText = remember(photo.relativePath, unknownText) {
        photo.relativePath.trimEnd('/').ifEmpty { unknownText }
    }
    val durationText = extraDetails.videoDurationMs?.takeIf { it > 0L }?.let { ms ->
        stringResource(R.string.detail_video_duration_seconds, ms / 1000.0)
    }.orEmpty()
    val coordinatesText = if (extraDetails.latitude != null && extraDetails.longitude != null) {
        formatCoordinates(extraDetails.latitude, extraDetails.longitude)
    } else {
        null
    }
    val shootLocationDisplay = extraDetails.locationName ?: coordinatesText
    val formatBaseLabel = when (photo.format) {
        MotionPhotoFormat.GOOGLE_MOTION_PHOTO_V1 -> stringResource(R.string.format_google_motion_photo_v1)
        MotionPhotoFormat.GOOGLE_MICRO_VIDEO_V1 -> stringResource(R.string.format_google_micro_video_v1)
        MotionPhotoFormat.XIAOMI_MOTION_PHOTO_JPEG -> stringResource(R.string.format_xiaomi_motion_photo_jpeg)
        MotionPhotoFormat.XIAOMI_MICRO_VIDEO_JPEG -> stringResource(R.string.format_xiaomi_micro_video_jpeg)
        MotionPhotoFormat.SAMSUNG_SEF_JPEG -> stringResource(R.string.format_samsung_sef_jpeg)
        MotionPhotoFormat.SAMSUNG_HEIC -> stringResource(R.string.format_samsung_heic)
        MotionPhotoFormat.OPPO_OLIVE_JPEG -> stringResource(R.string.format_oppo_olive_jpeg)
        MotionPhotoFormat.VIVO_SINGLE_JPEG -> stringResource(R.string.format_vivo_single_jpeg)
        MotionPhotoFormat.VIVO_PAIRED -> stringResource(R.string.format_vivo_paired)
        MotionPhotoFormat.HUAWEI_LIVE_JPEG -> stringResource(R.string.format_huawei_live_jpeg)
        MotionPhotoFormat.HONOR_LIVE_JPEG -> stringResource(R.string.format_honor_live_jpeg)
        MotionPhotoFormat.MEIZU_LEGACY_JPEG -> stringResource(R.string.format_meizu_legacy_jpeg)
        MotionPhotoFormat.APPLE_PAIRED -> stringResource(R.string.format_apple_paired)
    }
    val formatDisplayText = if (photo.hasGainMap) "$formatBaseLabel · Ultra HDR" else formatBaseLabel

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 6.dp)
                .width(32.dp)
                .height(4.dp)
                .clip(ContinuousRoundedRectangle(2.dp))
                .background(Color.White.copy(alpha = 0.22f))
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ContinuousRoundedRectangle(14.dp))
                .background(Color.White.copy(alpha = 0.07f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DetailSizeStatItem(
                label = stringResource(R.string.detail_total_size),
                value = formatDetailBytes(photo.totalAssetBytes),
                modifier = Modifier.weight(1f)
            )
            DetailSizeStatItem(
                label = stringResource(R.string.detail_still_photo),
                value = formatDetailBytes(calculatePhotoBytes(photo)),
                modifier = Modifier.weight(1f)
            )
            DetailSizeStatItem(
                label = stringResource(R.string.detail_motion_video),
                value = formatDetailBytes(calculateVideoBytes(photo)),
                modifier = Modifier.weight(1f)
            )
        }

        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            DetailMetadataRow(
                label = stringResource(R.string.detail_file_name),
                value = photo.name,
                maxLines = 2
            )
            DetailMetadataRow(
                label = stringResource(R.string.detail_format),
                value = formatDisplayText
            )
            DetailMetadataRow(
                label = stringResource(R.string.detail_date_taken),
                value = formattedDate
            )
            DetailMetadataRow(
                label = stringResource(R.string.detail_resolution),
                value = resolutionText
            )
            DetailMetadataRow(
                label = stringResource(R.string.detail_video_duration),
                value = durationText
            )
            DetailMetadataRow(
                label = stringResource(R.string.detail_camera_device),
                value = extraDetails.deviceName.orEmpty()
            )
            DetailMetadataRow(
                label = stringResource(R.string.detail_camera_params),
                value = extraDetails.cameraParams.orEmpty()
            )
            DetailMetadataRow(
                label = stringResource(R.string.detail_storage_path),
                value = locationText
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (shootLocationDisplay != null) {
                            Modifier.clickable { showOpenMapDialog = true }
                        } else {
                            Modifier
                        }
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.detail_shoot_location),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.58f),
                    modifier = Modifier.padding(end = 12.dp)
                )
                if (shootLocationDisplay != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Place,
                            contentDescription = null,
                            tint = Color(0xFF90CAF9),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = shootLocationDisplay,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = Color(0xFF90CAF9),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = "",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    if (showOpenMapDialog && extraDetails.latitude != null && extraDetails.longitude != null) {
        val lat = extraDetails.latitude
        val lng = extraDetails.longitude
        val dialogMessage = buildString {
            extraDetails.locationName?.let {
                append(it)
                append('\n')
            }
            append(formatCoordinates(lat, lng))
        }
        AlertDialog(
            onDismissRequest = { showOpenMapDialog = false },
            title = { Text(stringResource(R.string.open_in_maps_title)) },
            text = { Text(dialogMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOpenMapDialog = false
                        val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(photo.name)})")
                        val mapIntent = Intent(Intent.ACTION_VIEW, geoUri)
                        runCatching {
                            context.startActivity(mapIntent)
                        }.onFailure {
                            Toast.makeText(context, R.string.open_in_maps_no_app, Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text(stringResource(R.string.open_in_maps_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showOpenMapDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

private suspend fun reverseGeocodeLocation(
    context: Context,
    latitude: Double,
    longitude: Double
): String? {
    if (!Geocoder.isPresent()) return null
    val geocoder = Geocoder(context, Locale.getDefault())
    val address: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        withTimeoutOrNull(4000L) {
            suspendCancellableCoroutine { continuation ->
                geocoder.getFromLocation(
                    latitude,
                    longitude,
                    1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (continuation.isActive) {
                                continuation.resume(addresses.firstOrNull())
                            }
                        }

                        override fun onError(errorMessage: String?) {
                            if (continuation.isActive) {
                                continuation.resume(null)
                            }
                        }
                    }
                )
            }
        }
    } else {
        @Suppress("DEPRECATION")
        runCatching { geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull() }.getOrNull()
    }
    return address?.let(::formatGeocodedAddress)
}

private fun formatGeocodedAddress(address: Address): String? {
    val parts = listOfNotNull(
        address.adminArea?.trim()?.takeIf { it.isNotEmpty() },
        address.locality?.trim()?.takeIf { it.isNotEmpty() },
        address.subLocality?.trim()?.takeIf { it.isNotEmpty() },
        address.thoroughfare?.trim()?.takeIf { it.isNotEmpty() },
        address.featureName?.trim()?.takeIf { it.isNotEmpty() }
    ).distinct()
    if (parts.isNotEmpty()) {
        return parts.joinToString(" ")
    }
    return address.getAddressLine(0)?.trim()?.takeIf { it.isNotEmpty() }
}

private fun formatCoordinates(latitude: Double, longitude: Double): String {
    val latHemisphere = if (latitude >= 0) "N" else "S"
    val lngHemisphere = if (longitude >= 0) "E" else "W"
    return String.format(
        Locale.getDefault(),
        "%.4f°%s, %.4f°%s",
        abs(latitude),
        latHemisphere,
        abs(longitude),
        lngHemisphere
    )
}

@Composable
private fun DetailSizeStatItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.62f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DetailMetadataRow(
    label: String,
    value: String,
    maxLines: Int = 1
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.58f),
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = Color.White.copy(alpha = 0.92f),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

private fun formatDetailBytes(bytes: Long): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    return if (safeBytes >= 1024L * 1024L) {
        String.format(Locale.getDefault(), "%.2f MB", safeBytes / BYTES_PER_MB)
    } else {
        String.format(Locale.getDefault(), "%.0f KB", safeBytes / 1024.0)
    }
}
