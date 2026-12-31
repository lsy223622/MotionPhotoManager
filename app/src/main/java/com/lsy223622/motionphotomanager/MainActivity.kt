package com.lsy223622.motionphotomanager

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.data.MotionPhotoProcessingMode
import com.lsy223622.motionphotomanager.data.MotionPhotoWorkMode
import com.lsy223622.motionphotomanager.ui.MotionPhotoViewModel
import com.lsy223622.motionphotomanager.ui.PhotoSortMode
import com.lsy223622.motionphotomanager.ui.components.BottomFloatingConsole
import com.lsy223622.motionphotomanager.ui.components.FrostedBackdrop
import com.lsy223622.motionphotomanager.ui.screen.ClosingFlightPlayback
import com.lsy223622.motionphotomanager.ui.screen.ClosingPhotoBackdropItem
import com.lsy223622.motionphotomanager.ui.screen.ClosingPhotoFlight
import com.lsy223622.motionphotomanager.ui.screen.ClosingPhotoOverlay
import com.lsy223622.motionphotomanager.ui.screen.DateGroupHeader
import com.lsy223622.motionphotomanager.ui.screen.FlightLiveState
import com.lsy223622.motionphotomanager.ui.screen.GridThumbnailCornerRadius
import com.lsy223622.motionphotomanager.ui.screen.MotionPhotoGrid
import com.lsy223622.motionphotomanager.ui.screen.MotionPhotoPreviewScreen
import com.lsy223622.motionphotomanager.ui.screen.PhotoBoundsRegistry
import com.lsy223622.motionphotomanager.ui.screen.PinnedDateHeaderState
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByFileSizeDesc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByPhotoSizeDesc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByTimestampAsc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByTimestampDesc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByVideoSizeDesc
import com.lsy223622.motionphotomanager.ui.theme.MotionPhotoManagerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor

private enum class HomeTopBarMenu {
    WorkMode,
    Sort,
    Help
}

private val FloatingConsoleBottomPadding = 32.dp
private val FloatingConsoleExpandedHeight = 140.dp
private val PhotoGridBottomClearance = FloatingConsoleBottomPadding + FloatingConsoleExpandedHeight + 12.dp
private val TopBarDropdownShape = ContinuousRoundedRectangle(22.dp)

class MainActivity : ComponentActivity() {
    @SuppressLint("SourceLockedOrientationActivity")
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (resources.configuration.smallestScreenWidthDp < 600) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        window.isNavigationBarContrastEnforced = false
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MotionPhotoManagerTheme {
                val viewModel: MotionPhotoViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsState()
                val context = LocalContext.current

                val trashLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartIntentSenderForResult()
                ) { result ->
                    if (result.resultCode == RESULT_OK) {
                        viewModel.onTrashRequestResult()
                        Toast.makeText(context, R.string.original_photos_trashed, Toast.LENGTH_SHORT).show()
                    } else {
                        viewModel.onTrashRequestResult()
                        Toast.makeText(context, R.string.original_photos_not_trashed, Toast.LENGTH_LONG).show()
                    }
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { permissions ->
                    val hasImageAccess = when {
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                            permissions[Manifest.permission.READ_MEDIA_IMAGES] == true ||
                                permissions[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
                        }
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                            permissions[Manifest.permission.READ_MEDIA_IMAGES] == true
                        }
                        else -> {
                            permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true
                        }
                    }
                    if (hasImageAccess) {
                        viewModel.loadPhotos()
                    } else {
                        Toast.makeText(context, R.string.permission_denied, Toast.LENGTH_LONG).show()
                    }
                }

                LaunchedEffect(Unit) {
                    val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        arrayOf(
                            Manifest.permission.READ_MEDIA_IMAGES,
                            Manifest.permission.READ_MEDIA_VIDEO,
                            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                            Manifest.permission.ACCESS_MEDIA_LOCATION
                        )
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        arrayOf(
                            Manifest.permission.READ_MEDIA_IMAGES,
                            Manifest.permission.READ_MEDIA_VIDEO,
                            Manifest.permission.ACCESS_MEDIA_LOCATION
                        )
                    } else {
                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
                    }

                    val hasImageAccess = when {
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
                        }
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                        }
                        else -> {
                            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                        }
                    }
                    val allGranted = permissions.all {
                        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                    }

                    if (allGranted) {
                        viewModel.loadPhotos()
                    } else {
                        if (hasImageAccess) {
                            viewModel.loadPhotos()
                        }
                        permissionLauncher.launch(permissions)
                    }
                }

                val boundsRegistry = remember { PhotoBoundsRegistry() }
                val pinnedDateHeaderState = remember { PinnedDateHeaderState() }
                val homeBackdropLayer = rememberGraphicsLayer()
                val previewBackdropLayer = rememberGraphicsLayer()
                val gridScrollState = rememberLazyListState()
                var homeTopBarHeightPx by remember { mutableIntStateOf(0) }
                val density = LocalDensity.current
                val homeTopBarHeightDp = with(density) { homeTopBarHeightPx.toDp() }
                var closingFlight by remember { mutableStateOf<ClosingPhotoFlight?>(null) }
                val closingPlayback = remember(closingFlight?.id) {
                    closingFlight?.let { flight ->
                        ClosingFlightPlayback(
                            flight = flight,
                            initialDestRect = boundsRegistry.getBounds(flight.photo.id)
                        )
                    }
                }
                val closingBackdropTick: () -> Int = {
                    val pb = closingPlayback
                    if (pb != null) {
                        (pb.progress.value * 10_000f).roundToInt() +
                            pb.momentumOffsetX.value.roundToInt() * 7 +
                            pb.momentumOffsetY.value.roundToInt() * 11
                    } else {
                        0
                    }
                }
                val homeBackdropInvalidationKey: () -> Int = {
                    gridScrollState.firstVisibleItemIndex * 10_000 +
                        gridScrollState.firstVisibleItemScrollOffset +
                        uiState.photos.size * 31 +
                        uiState.selectedIds.size +
                        (if (uiState.previewPhoto != null) 1 else 0) * 13 +
                        (if (closingFlight != null) 1 else 0) * 17 +
                        closingBackdropTick() * 23
                }
                val view = LocalView.current
                val orderedPhotos = remember(uiState.photos, uiState.sortMode) {
                    when (uiState.sortMode) {
                        PhotoSortMode.DATE_DESC -> sortPhotosByTimestampDesc(uiState.photos)
                        PhotoSortMode.DATE_ASC -> sortPhotosByTimestampAsc(uiState.photos)
                        PhotoSortMode.VIDEO_SIZE_DESC -> sortPhotosByVideoSizeDesc(uiState.photos)
                        PhotoSortMode.PHOTO_SIZE_DESC -> sortPhotosByPhotoSizeDesc(uiState.photos)
                        PhotoSortMode.FILE_SIZE_DESC -> sortPhotosByFileSizeDesc(uiState.photos)
                    }
                }
                var openOverride by remember { mutableStateOf<FlightLiveState?>(null) }
                var isPreviewImmersive by remember { mutableStateOf(false) }
                var isPreviewMuted by remember { mutableStateOf(true) }
                var previewBackProgress by remember { mutableFloatStateOf(0f) }
                var activeTopBarMenu by remember { mutableStateOf<HomeTopBarMenu?>(null) }
                val topBarMenuAnchorBounds = remember { mutableStateMapOf<HomeTopBarMenu, IntRect>() }
                val previewDetailsProgress = remember { Animatable(0f) }
                val detailsScope = rememberCoroutineScope()
                var previewDetailsTravelPx by remember { mutableIntStateOf(1) }
                var previewDetailsClearancePx by remember { mutableIntStateOf(0) }

                val snapDetailsProgress: (Float) -> Unit = { target ->
                    detailsScope.launch { previewDetailsProgress.snapTo(target.coerceIn(0f, 1f)) }
                }

                val animateDetailsTo: (Boolean) -> Unit = { expand ->
                    val changingState = (expand && previewDetailsProgress.targetValue < 0.5f) ||
                        (!expand && previewDetailsProgress.targetValue >= 0.5f)
                    if (changingState) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    if (expand) isPreviewImmersive = false
                    detailsScope.launch {
                        previewDetailsProgress.animateTo(
                            targetValue = if (expand) 1f else 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                }
                val dragDetailsBy: (Float) -> Unit = { deltaY ->
                    val travel = previewDetailsTravelPx.coerceAtLeast(1).toFloat()
                    val next = (previewDetailsProgress.value - deltaY / travel).coerceIn(0f, 1f)
                    if (next > 0.02f && isPreviewImmersive) {
                        isPreviewImmersive = false
                    }
                    detailsScope.launch { previewDetailsProgress.snapTo(next) }
                }
                val settleDetailsDrag: (Float) -> Unit = { velocityY ->
                    val targetExpand = when {
                        velocityY < -500f -> true
                        velocityY > 500f -> false
                        else -> previewDetailsProgress.value >= 0.4f
                    }
                    animateDetailsTo(targetExpand)
                }

                LaunchedEffect(uiState.previewPhoto == null) {
                    if (uiState.previewPhoto == null) {
                        isPreviewImmersive = false
                        previewBackProgress = 0f
                        previewDetailsProgress.snapTo(0f)
                    } else {
                        activeTopBarMenu = null
                    }
                }

                LaunchedEffect(uiState.batchCompletionSummary) {
                    val summary = uiState.batchCompletionSummary ?: return@LaunchedEffect
                    val message = if (summary.convertedCount == 0 &&
                        summary.skippedCount > 0 &&
                        summary.unsupportedCodecCount == 0 &&
                        summary.failedCount == 0
                    ) {
                        context.getString(R.string.batch_summary_all_skipped, summary.skippedCount)
                    } else {
                        buildList {
                            if (summary.convertedCount > 0) {
                                add(context.getString(R.string.batch_summary_converted, summary.convertedCount))
                            }
                            if (summary.skippedCount > 0) {
                                add(context.getString(R.string.batch_summary_skipped, summary.skippedCount))
                            }
                            if (summary.unsupportedCodecCount > 0) {
                                add(
                                    context.getString(
                                        R.string.batch_summary_unsupported_codec,
                                        summary.unsupportedCodecCount
                                    )
                                )
                            }
                            if (summary.failedCount > 0) {
                                add(context.getString(R.string.batch_summary_failed, summary.failedCount))
                            }
                        }.joinToString("，")
                    }
                    if (message.isNotEmpty()) {
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                    viewModel.consumeBatchSummary()
                }

                fun openPhotoPreview(photo: MotionPhoto) {
                    val activeClosing = closingFlight
                    if (activeClosing != null && activeClosing.photo.id == photo.id) {
                        val live = activeClosing.liveState
                        openOverride = FlightLiveState(
                            currentRect = live.currentRect,
                            currentCornerDp = live.currentCornerDp,
                            currentScrimAlpha = live.currentScrimAlpha
                        )
                        closingFlight = null
                    } else {
                        openOverride = null
                    }
                    viewModel.openPreview(photo)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .onGloballyPositioned { boundsRegistry.updateRootCoordinates(it) }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (uiState.isProcessing) Modifier.blur(10.dp) else Modifier)
                    ) {
                        if (uiState.photos.isEmpty() && !uiState.isLoading) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = homeTopBarHeightDp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(stringResource(R.string.no_motion_photos_found), color = Color.Gray)
                            }
                        } else {
                            MotionPhotoGrid(
                                photos = orderedPhotos,
                                selectedIds = uiState.selectedIds,
                                activePreviewPhotoId = uiState.previewPhoto?.id,
                                closingPhotoId = closingFlight?.photo?.id,
                                sortMode = uiState.sortMode,
                                boundsRegistry = boundsRegistry,
                                isRefreshing = uiState.isLoading && uiState.photos.isNotEmpty(),
                                onRefresh = { viewModel.loadPhotos() },
                                onToggleSelection = { viewModel.toggleSelection(it) },
                                onToggleDaySelection = { viewModel.toggleSelectionForIds(it) },
                                onSetSelection = { viewModel.setSelection(it) },
                                onPreviewPhoto = { openPhotoPreview(it) },
                                scrollState = gridScrollState,
                                topContentPadding = homeTopBarHeightDp,
                                bottomContentPadding = PhotoGridBottomClearance,
                                backdropLayer = homeBackdropLayer,
                                backdropInvalidationTick = closingBackdropTick,
                                backdropOverlay = closingPlayback?.let { pb ->
                                    {
                                        ClosingPhotoBackdropItem(
                                            playback = pb,
                                            boundsRegistry = boundsRegistry
                                        )
                                    }
                                },
                                pinnedDateHeaderState = pinnedDateHeaderState,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        if (uiState.isLoading && uiState.photos.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }

                        // Unified frosted-glass container covering BOTH HomeTopBar and the pinned
                        // DateGroupHeader as one seamless blur surface (zero seam between them),
                        // fading vertically from translucent at the bottom to opaque at the top.
                        val pinnedOverlay = pinnedDateHeaderState.activeOverlayProvider()
                        val topBarSurface = MaterialTheme.colorScheme.surface
                        val topBarOverlayBrush = remember(topBarSurface) {
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to topBarSurface.copy(alpha = 1.0f),
                                    0.22f to topBarSurface.copy(alpha = 0.96f),
                                    0.62f to topBarSurface.copy(alpha = 0.72f),
                                    1.0f to topBarSurface.copy(alpha = 0.54f)
                                )
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {}
                                )
                        ) {
                            FrostedBackdrop(
                                backdropLayer = homeBackdropLayer,
                                shape = RectangleShape,
                                overlayColor = topBarSurface.copy(alpha = 0.68f),
                                overlayBrush = topBarOverlayBrush,
                                fallbackOverlayColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                                blurRadius = 26.dp,
                                invalidationKey = homeBackdropInvalidationKey,
                                modifier = Modifier.matchParentSize()
                            )
                            Column(modifier = Modifier.fillMaxWidth()) {
                                HomeTopBar(
                                    photoCount = uiState.photos.size,
                                    isInitialScanLoading = uiState.isLoading && uiState.photos.isEmpty(),
                                    workMode = uiState.workMode,
                                    selectedMode = uiState.processingMode,
                                    sortMode = uiState.sortMode,
                                    deleteOriginalAfterProcessing = uiState.deleteOriginalAfterProcessing,
                                    onOpenMenu = { activeTopBarMenu = it },
                                    onAnchorBoundsChanged = { menu, rect ->
                                        topBarMenuAnchorBounds[menu] = rect
                                    },
                                    onModeSelected = { viewModel.setProcessingMode(it) },
                                    onDeleteOriginalChanged = {
                                        viewModel.setDeleteOriginalAfterProcessing(it)
                                    },
                                    modifier = Modifier.onSizeChanged { size ->
                                        homeTopBarHeightPx = size.height
                                        boundsRegistry.updateTopBarHeight(size.height.toFloat())
                                    }
                                )

                                if (pinnedOverlay != null && pinnedOverlay.heightPx > 0) {
                                    val handoffProgress = (-pinnedOverlay.pushOffsetY.toFloat() / pinnedOverlay.heightPx.toFloat())
                                        .coerceIn(0f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clipToBounds()
                                            .layout { measurable, constraints ->
                                                val fullPlaceable = measurable.measure(
                                                    constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                                                )
                                                val visibleH = (fullPlaceable.height + pinnedOverlay.pushOffsetY)
                                                    .coerceAtLeast(0)
                                                layout(fullPlaceable.width, visibleH) {
                                                    fullPlaceable.placeRelative(0, pinnedOverlay.pushOffsetY)
                                                }
                                            }
                                    ) {
                                        DateGroupHeader(
                                            title = pinnedOverlay.entry.title,
                                            count = pinnedOverlay.entry.count,
                                            state = pinnedOverlay.entry.state,
                                            onToggle = {
                                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                viewModel.toggleSelectionForIds(pinnedOverlay.entry.photoIds)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp)
                                        )
                                    }

                                    // Incoming date header gradually dissolves its opaque surface veil
                                    // (1 -> 0) as it pushes the old header out, smoothly acquiring
                                    // the unified frosted-glass look with zero pop at docking.
                                    pinnedOverlay.nextEntry?.let { incoming ->
                                        val veilAlpha = (1f - handoffProgress).coerceIn(0f, 1f)
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(topBarSurface.copy(alpha = veilAlpha))
                                        ) {
                                            DateGroupHeader(
                                                title = incoming.title,
                                                count = incoming.count,
                                                state = incoming.state,
                                                onToggle = {
                                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    viewModel.toggleSelectionForIds(incoming.photoIds)
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.isProcessing) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.3f))
                                .clickable(enabled = false) {}
                        )
                    }

                    closingPlayback?.let { pb ->
                        ClosingPhotoOverlay(
                            playback = pb,
                            boundsRegistry = boundsRegistry,
                            onFinished = {
                                if (closingFlight?.id == pb.flight.id) {
                                    closingFlight = null
                                }
                            }
                        )
                    }

                    uiState.previewPhoto?.let { photo ->
                        MotionPhotoPreviewScreen(
                            photos = orderedPhotos,
                            currentPhoto = photo,
                            selectedIds = uiState.selectedIds,
                            previewVideoPaths = uiState.previewVideoPaths,
                            isLoading = uiState.isPreviewLoading,
                            boundsRegistry = boundsRegistry,
                            initialStartRect = openOverride?.currentRect,
                            initialStartCornerDp = openOverride?.currentCornerDp ?: GridThumbnailCornerRadius.value,
                            initialStartScrimAlpha = openOverride?.currentScrimAlpha ?: 0f,
                            isImmersive = isPreviewImmersive,
                            isMuted = isPreviewMuted,
                            detailsProgress = previewDetailsProgress.value,
                            detailsBottomClearancePx = previewDetailsClearancePx,
                            backdropLayer = previewBackdropLayer,
                            onUpdatePreviewWindow = { current, neighbors ->
                                viewModel.updatePreviewWindow(current, neighbors)
                            },
                            onStartClosing = { flight ->
                                isPreviewImmersive = false
                                detailsScope.launch { previewDetailsProgress.snapTo(0f) }
                                closingFlight = flight
                                openOverride = null
                                viewModel.closePreview()
                            },
                            onToggleSelection = { viewModel.toggleSelection(it) },
                            onPhotoChanged = { viewModel.openPreview(it) },
                            onToggleImmersive = { isPreviewImmersive = !isPreviewImmersive },
                            onToggleMute = { isPreviewMuted = !isPreviewMuted },
                            onDragDetails = dragDetailsBy,
                            onSettleDetails = settleDetailsDrag,
                            onSetDetailsExpanded = animateDetailsTo,
                            onSnapDetailsProgress = snapDetailsProgress,
                            onPredictiveBackProgressChanged = { previewBackProgress = it }
                        )
                    }

                    BottomFloatingConsole(
                        uiState = uiState,
                        onStartProcessing = { viewModel.startProcessing(trashLauncher) },
                        onStopProcessing = { viewModel.requestStopProcessing() },
                        onSetConfirming = { viewModel.setConfirming(it) },
                        onClearSelection = { viewModel.clearSelection() },
                        onPreviewPhoto = { openPhotoPreview(it) },
                        isImmersiveInPreview = isPreviewImmersive,
                        detailsProgressInPreview = previewDetailsProgress.value,
                        previewBackProgress = previewBackProgress,
                        backdropLayer = if (uiState.previewPhoto != null) previewBackdropLayer else homeBackdropLayer,
                        backdropInvalidationKey = if (uiState.previewPhoto != null) ({ 0 }) else homeBackdropInvalidationKey,
                        onDragDetails = dragDetailsBy,
                        onSettleDetails = settleDetailsDrag,
                        onExpandedDetailsHeightChanged = { totalPx, travelPx ->
                            previewDetailsClearancePx = totalPx
                            previewDetailsTravelPx = travelPx
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    HomeTopBarMenuOverlay(
                        activeMenu = activeTopBarMenu,
                        anchorBounds = topBarMenuAnchorBounds,
                        workMode = uiState.workMode,
                        sortMode = uiState.sortMode,
                        onWorkModeSelected = { viewModel.setWorkMode(it) },
                        onSortModeSelected = { viewModel.setSortMode(it) },
                        onDismiss = { activeTopBarMenu = null }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeTopBar(
    photoCount: Int,
    isInitialScanLoading: Boolean,
    workMode: MotionPhotoWorkMode,
    selectedMode: MotionPhotoProcessingMode,
    sortMode: PhotoSortMode,
    deleteOriginalAfterProcessing: Boolean,
    onOpenMenu: (HomeTopBarMenu) -> Unit,
    onAnchorBoundsChanged: (HomeTopBarMenu, IntRect) -> Unit,
    onModeSelected: (MotionPhotoProcessingMode) -> Unit,
    onDeleteOriginalChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .padding(start = 20.dp, top = 6.dp, end = 12.dp, bottom = 10.dp)
    ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.motion_photos_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isInitialScanLoading) {
                            stringResource(R.string.scanning_photos)
                        } else {
                            stringResource(R.string.photos_count, photoCount)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                onAnchorBoundsChanged(
                                    HomeTopBarMenu.WorkMode,
                                    IntRect(
                                        left = pos.x.roundToInt(),
                                        top = pos.y.roundToInt(),
                                        right = (pos.x + coords.size.width).roundToInt(),
                                        bottom = (pos.y + coords.size.height).roundToInt()
                                    )
                                )
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(ContinuousRoundedRectangle(14.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
                                .clickable { onOpenMenu(HomeTopBarMenu.WorkMode) }
                                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when (workMode) {
                                    MotionPhotoWorkMode.EXTRACT -> stringResource(R.string.work_mode_extract)
                                    MotionPhotoWorkMode.CONVERT -> stringResource(R.string.work_mode_convert)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier.onGloballyPositioned { coords ->
                            val pos = coords.positionInRoot()
                            onAnchorBoundsChanged(
                                HomeTopBarMenu.Sort,
                                IntRect(
                                    left = pos.x.roundToInt(),
                                    top = pos.y.roundToInt(),
                                    right = (pos.x + coords.size.width).roundToInt(),
                                    bottom = (pos.y + coords.size.height).roundToInt()
                                )
                            )
                        }
                    ) {
                        IconButton(
                            onClick = { onOpenMenu(HomeTopBarMenu.Sort) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            SortModeBadgeIcon(
                                sortMode = sortMode,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                cutoutColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        }
                    }

                    Box(
                        modifier = Modifier.onGloballyPositioned { coords ->
                            val pos = coords.positionInRoot()
                            onAnchorBoundsChanged(
                                HomeTopBarMenu.Help,
                                IntRect(
                                    left = pos.x.roundToInt(),
                                    top = pos.y.roundToInt(),
                                    right = (pos.x + coords.size.width).roundToInt(),
                                    bottom = (pos.y + coords.size.height).roundToInt()
                                )
                            )
                        }
                    ) {
                        IconButton(
                            onClick = { onOpenMenu(HomeTopBarMenu.Help) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                                contentDescription = stringResource(R.string.processing_mode_help),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            HomeActionOptionsRow(
                workMode = workMode,
                selectedMode = selectedMode,
                deleteOriginalAfterProcessing = deleteOriginalAfterProcessing,
                onModeSelected = onModeSelected,
                onDeleteOriginalChanged = onDeleteOriginalChanged
            )
    }
}

@Composable
private fun HomeTopBarMenuOverlay(
    activeMenu: HomeTopBarMenu?,
    anchorBounds: Map<HomeTopBarMenu, IntRect>,
    workMode: MotionPhotoWorkMode,
    sortMode: PhotoSortMode,
    onWorkModeSelected: (MotionPhotoWorkMode) -> Unit,
    onSortModeSelected: (PhotoSortMode) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    var renderedMenu by remember { mutableStateOf(activeMenu) }
    if (activeMenu != null) {
        renderedMenu = activeMenu
    }
    val menuToRender = renderedMenu ?: return
    val anchor = anchorBounds[menuToRender] ?: return

    TopBarDropdownOverlay(
        expanded = activeMenu != null,
        anchorBounds = anchor,
        onDismissRequest = onDismiss
    ) {
        when (menuToRender) {
            HomeTopBarMenu.WorkMode -> {
                val workModes = listOf(
                    MotionPhotoWorkMode.EXTRACT to R.string.work_mode_extract,
                    MotionPhotoWorkMode.CONVERT to R.string.work_mode_convert
                )
                workModes.forEach { (optionWorkMode, labelRes) ->
                    val isSelected = workMode == optionWorkMode
                    DropdownMenuItem(
                        text = { Text(stringResource(labelRes)) },
                        trailingIcon = {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        onClick = {
                            onWorkModeSelected(optionWorkMode)
                            onDismiss()
                        }
                    )
                }
            }

            HomeTopBarMenu.Sort -> {
                val sortOptions = listOf(
                    PhotoSortMode.DATE_DESC to R.string.sort_by_date,
                    PhotoSortMode.DATE_ASC to R.string.sort_by_date_asc,
                    PhotoSortMode.VIDEO_SIZE_DESC to R.string.sort_by_video_size,
                    PhotoSortMode.PHOTO_SIZE_DESC to R.string.sort_by_photo_size,
                    PhotoSortMode.FILE_SIZE_DESC to R.string.sort_by_file_size
                )
                sortOptions.forEach { (optionMode, labelRes) ->
                    val isSelectedOption = sortMode == optionMode
                    val optionTint = if (isSelectedOption) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(labelRes)) },
                        leadingIcon = {
                            SortModeBadgeIcon(
                                sortMode = optionMode,
                                tint = optionTint,
                                cutoutColor = MaterialTheme.colorScheme.surfaceContainer
                            )
                        },
                        trailingIcon = {
                            if (isSelectedOption) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        onClick = {
                            onSortModeSelected(optionMode)
                            onDismiss()
                        }
                    )
                }
            }

            HomeTopBarMenu.Help -> {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.keep_photo_only_help)) },
                    onClick = onDismiss
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.keep_video_only_help)) },
                    onClick = onDismiss
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.split_both_parts_help)) },
                    onClick = onDismiss
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.convert_android_help)) },
                    onClick = onDismiss
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.convert_apple_help)) },
                    onClick = onDismiss
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.processing_mode_delete_original_help),
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    },
                    onClick = onDismiss
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                val repoLabel = stringResource(R.string.github_repository)
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (versionName.isNotEmpty()) {
                                "v$versionName · $repoLabel"
                            } else {
                                repoLabel
                            }
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        onDismiss()
                        val repoIntent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/lsy223622/MotionPhotoManager")
                        )
                        runCatching {
                            context.startActivity(repoIntent)
                        }.onFailure {
                            Toast.makeText(context, R.string.open_link_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SortModeBadgeIcon(
    sortMode: PhotoSortMode,
    tint: Color,
    cutoutColor: Color,
    modifier: Modifier = Modifier
) {
    val isAscending = sortMode == PhotoSortMode.DATE_ASC

    Canvas(modifier = modifier.size(24.dp)) {
        val outerStrokePx = 2.dp.toPx()
        val innerStrokePx = 1.65.dp.toPx()
        val outerStroke = Stroke(width = outerStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val frameLeft = 3.dp.toPx()
        val frameTop = 4.dp.toPx()
        val frameSize = 16.dp.toPx()
        val frameRight = frameLeft + frameSize
        val frameBottom = frameTop + frameSize
        val corner = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())

        drawRoundRect(
            color = tint,
            topLeft = Offset(frameLeft, frameTop),
            size = Size(frameSize, frameSize),
            cornerRadius = corner,
            style = outerStroke
        )

        when (sortMode) {
            PhotoSortMode.DATE_DESC, PhotoSortMode.DATE_ASC -> {
                val pinTop = 2.dp.toPx()
                val pinBottom = 5.2.dp.toPx()
                val leftPinX = frameLeft + 4.dp.toPx()
                val rightPinX = frameRight - 4.dp.toPx()
                drawLine(
                    color = tint,
                    start = Offset(leftPinX, pinTop),
                    end = Offset(leftPinX, pinBottom),
                    strokeWidth = outerStrokePx,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tint,
                    start = Offset(rightPinX, pinTop),
                    end = Offset(rightPinX, pinBottom),
                    strokeWidth = outerStrokePx,
                    cap = StrokeCap.Round
                )
                val headerY = frameTop + 4.8.dp.toPx()
                drawLine(
                    color = tint,
                    start = Offset(frameLeft, headerY),
                    end = Offset(frameRight, headerY),
                    strokeWidth = innerStrokePx
                )
            }

            PhotoSortMode.VIDEO_SIZE_DESC -> {
                val leftRailX = frameLeft + 3.6.dp.toPx()
                val rightRailX = frameRight - 3.6.dp.toPx()
                drawLine(
                    color = tint,
                    start = Offset(leftRailX, frameTop),
                    end = Offset(leftRailX, frameBottom),
                    strokeWidth = innerStrokePx
                )
                drawLine(
                    color = tint,
                    start = Offset(rightRailX, frameTop),
                    end = Offset(rightRailX, frameBottom),
                    strokeWidth = innerStrokePx
                )
                val midY = frameTop + frameSize / 2f
                val stepY = 4.dp.toPx()
                listOf(midY - stepY, midY, midY + stepY).forEachIndexed { idx, y ->
                    drawLine(
                        color = tint,
                        start = Offset(frameLeft, y),
                        end = Offset(leftRailX, y),
                        strokeWidth = innerStrokePx
                    )
                    drawLine(
                        color = tint,
                        start = Offset(rightRailX, y),
                        end = Offset(frameRight, y),
                        strokeWidth = innerStrokePx
                    )
                    if (idx == 1) {
                        drawLine(
                            color = tint,
                            start = Offset(leftRailX, y),
                            end = Offset(rightRailX, y),
                            strokeWidth = innerStrokePx
                        )
                    }
                }
            }

            PhotoSortMode.PHOTO_SIZE_DESC -> {
                drawCircle(
                    color = tint,
                    radius = 1.35.dp.toPx(),
                    center = Offset(frameLeft + 4.5.dp.toPx(), frameTop + 4.8.dp.toPx())
                )
                val mountainPath = Path().apply {
                    moveTo(frameLeft + 1.4.dp.toPx(), frameBottom - 2.2.dp.toPx())
                    lineTo(frameLeft + 5.6.dp.toPx(), frameBottom - 6.8.dp.toPx())
                    lineTo(frameLeft + 9.2.dp.toPx(), frameBottom - 3.6.dp.toPx())
                    lineTo(frameLeft + 11.8.dp.toPx(), frameBottom - 5.8.dp.toPx())
                    lineTo(frameRight - 1.4.dp.toPx(), frameBottom - 2.2.dp.toPx())
                }
                drawPath(
                    path = mountainPath,
                    color = tint,
                    style = Stroke(width = innerStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            PhotoSortMode.FILE_SIZE_DESC -> {
                val lineStartX = frameLeft + 3.4.dp.toPx()
                val lineEndX = frameRight - 3.4.dp.toPx()
                val shortEndX = frameRight - 5.8.dp.toPx()
                val lineYs = listOf(
                    frameTop + 4.6.dp.toPx(),
                    frameTop + 8.dp.toPx(),
                    frameTop + 11.4.dp.toPx()
                )
                lineYs.forEachIndexed { idx, y ->
                    drawLine(
                        color = tint,
                        start = Offset(lineStartX, y),
                        end = Offset(if (idx == 2) shortEndX else lineEndX, y),
                        strokeWidth = innerStrokePx,
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        val triLeft = 14.5.dp.toPx()
        val triTop = 14.dp.toPx()
        val triWidth = 8.dp.toPx()
        val triHeight = 8.dp.toPx()
        val triRight = triLeft + triWidth
        val triBottom = triTop + triHeight
        val halo = 1.7.dp.toPx()

        val cutoutPath = Path().apply {
            if (isAscending) {
                moveTo(triLeft + triWidth / 2f, triTop - halo * 1.15f)
                lineTo(triRight + halo, triBottom + halo * 0.7f)
                lineTo(triLeft - halo, triBottom + halo * 0.7f)
            } else {
                moveTo(triLeft - halo, triTop - halo * 0.7f)
                lineTo(triRight + halo, triTop - halo * 0.7f)
                moveTo(triLeft - halo, triTop - halo * 0.7f)
                lineTo(triRight + halo, triTop - halo * 0.7f)
                lineTo(triLeft + triWidth / 2f, triBottom + halo * 1.15f)
            }
            close()
        }
        drawPath(cutoutPath, color = cutoutColor)

        val triPath = Path().apply {
            if (isAscending) {
                moveTo(triLeft + triWidth / 2f, triTop)
                lineTo(triRight, triBottom)
                lineTo(triLeft, triBottom)
            } else {
                moveTo(triLeft, triTop)
                lineTo(triRight, triTop)
                lineTo(triLeft + triWidth / 2f, triBottom)
            }
            close()
        }
        drawPath(triPath, color = tint)
    }
}

@Composable
private fun HomeActionOptionsRow(
    workMode: MotionPhotoWorkMode,
    selectedMode: MotionPhotoProcessingMode,
    deleteOriginalAfterProcessing: Boolean,
    onModeSelected: (MotionPhotoProcessingMode) -> Unit,
    onDeleteOriginalChanged: (Boolean) -> Unit
) {
    val extractOptions = listOf(
        MotionPhotoProcessingMode.PHOTO_ONLY to stringResource(R.string.retain_photo),
        MotionPhotoProcessingMode.VIDEO_ONLY to stringResource(R.string.retain_video),
        MotionPhotoProcessingMode.SPLIT_BOTH to stringResource(R.string.retain_photo_and_video)
    )
    val convertOptions = listOf(
        MotionPhotoProcessingMode.CONVERT_ANDROID_STANDARD to stringResource(R.string.convert_target_android),
        MotionPhotoProcessingMode.CONVERT_APPLE_LIVE_PHOTO to stringResource(R.string.convert_target_apple)
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedContent(
            targetState = workMode,
            transitionSpec = {
                ((fadeIn(tween(durationMillis = 200)) + scaleIn(
                    initialScale = 0.96f,
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                )) togetherWith (fadeOut(tween(durationMillis = 130)) + scaleOut(
                    targetScale = 0.96f,
                    animationSpec = tween(durationMillis = 130)
                ))).using(SizeTransform(clip = false))
            },
            label = "WorkModeOptionsPill"
        ) { targetWorkMode ->
            val options = when (targetWorkMode) {
                MotionPhotoWorkMode.EXTRACT -> extractOptions
                MotionPhotoWorkMode.CONVERT -> convertOptions
            }
            SlidingModePillSelector(
                optionLabels = options,
                selectedMode = selectedMode,
                onModeSelected = onModeSelected
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularToggleCheckbox(
                checked = deleteOriginalAfterProcessing,
                onCheckedChange = onDeleteOriginalChanged
            )
            Text(
                text = stringResource(R.string.delete_original_file),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SlidingModePillSelector(
    optionLabels: List<Pair<MotionPhotoProcessingMode, String>>,
    selectedMode: MotionPhotoProcessingMode,
    onModeSelected: (MotionPhotoProcessingMode) -> Unit
) {
    val density = LocalDensity.current
    val selectorHorizontalInset = 4.dp
    val selectorVerticalInset = 4.dp
    val selectedIndex = optionLabels.indexOfFirst { it.first == selectedMode }.coerceAtLeast(0)
    val optionMetrics = remember(optionLabels.size) {
        mutableStateListOf<OptionMetric>().apply {
            repeat(optionLabels.size) {
                add(OptionMetric(0.dp, 0.dp))
            }
        }
    }
    var selectorRootOffset by remember(optionLabels.size) { mutableStateOf(0.dp) }
    val selectedMetric = optionMetrics.getOrNull(selectedIndex) ?: OptionMetric(0.dp, 0.dp)
    val hasMeasuredOptions = optionMetrics.all { it.width > 0.dp }
    var enableIndicatorAnimation by remember(optionLabels.size) { mutableStateOf(false) }

    LaunchedEffect(hasMeasuredOptions) {
        if (hasMeasuredOptions && !enableIndicatorAnimation) {
            enableIndicatorAnimation = true
        }
    }

    val indicatorOffset = if (enableIndicatorAnimation) {
        val animatedOffset by animateDpAsState(
            targetValue = selectedMetric.offset,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "ModeIndicatorOffset"
        )
        animatedOffset
    } else {
        selectedMetric.offset
    }
    val indicatorWidth = if (enableIndicatorAnimation) {
        val animatedWidth by animateDpAsState(
            targetValue = selectedMetric.width,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "ModeIndicatorWidth"
        )
        animatedWidth
    } else {
        selectedMetric.width
    }

    Box(
        modifier = Modifier
            .wrapContentWidth()
            .height(44.dp)
            .clip(ContinuousRoundedRectangle(22.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
            .onGloballyPositioned { coordinates ->
                selectorRootOffset = with(density) { coordinates.positionInRoot().x.toDp() }
            }
    ) {
        if (indicatorWidth > 0.dp) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = indicatorOffset)
                    .width(indicatorWidth)
                    .height(44.dp - selectorVerticalInset * 2)
                    .clip(ContinuousRoundedRectangle(18.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = selectorHorizontalInset, vertical = selectorVerticalInset),
            verticalAlignment = Alignment.CenterVertically
        ) {
            optionLabels.forEachIndexed { index, (mode, label) ->
                val interactionSource = remember { MutableInteractionSource() }
                val optionMetric = optionMetrics[index]
                val overlayStartPx = with(density) {
                    (indicatorOffset - optionMetric.offset).toPx()
                }
                val overlayEndPx = with(density) {
                    (indicatorOffset + indicatorWidth - optionMetric.offset).toPx()
                }
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .onGloballyPositioned { coordinates ->
                            optionMetrics[index] = OptionMetric(
                                offset = with(density) {
                                    (coordinates.positionInRoot().x.toDp() - selectorRootOffset)
                                },
                                width = with(density) { coordinates.size.width.toDp() }
                            )
                        }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) { onModeSelected(mode) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .drawWithContent {
                                val left = overlayStartPx.coerceIn(0f, size.width)
                                val right = overlayEndPx.coerceIn(0f, size.width)
                                if (right > left) {
                                    clipRect(left = left, right = right) {
                                        this@drawWithContent.drawContent()
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

private data class OptionMetric(
    val offset: Dp,
    val width: Dp
)

@Composable
private fun TopBarDropdownOverlay(
    expanded: Boolean,
    anchorBounds: IntRect,
    onDismissRequest: () -> Unit,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var reboundJob by remember { mutableStateOf<Job?>(null) }
    var pivotX by remember { mutableFloatStateOf(0.85f) }

    LaunchedEffect(expanded) {
        reboundJob?.cancel()
        reboundJob = null
        progress.animateTo(
            targetValue = if (expanded) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        )
    }

    PredictiveBackHandler(enabled = expanded) { backEvents ->
        reboundJob?.cancel()
        reboundJob = null
        val startProgress = progress.value.coerceIn(0.1f, 1f)
        try {
            backEvents.collect { event ->
                val p = event.progress.coerceIn(0f, 1f)
                progress.snapTo((startProgress * (1f - p * 0.50f)).coerceIn(0f, 1f))
            }
            onDismissRequest()
        } catch (_: CancellationException) {
            reboundJob = scope.launch {
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }
    }

    if (!expanded && progress.value <= 0.004f) return

    val verticalGapPx = with(density) { offset.y.roundToPx() }
    val horizontalOffsetPx = with(density) { offset.x.roundToPx() }
    val marginPx = with(density) { 8.dp.roundToPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (expanded) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                    val placeable = measurable.measure(looseConstraints)
                    val windowWidth = constraints.maxWidth
                    val windowHeight = constraints.maxHeight
                    val maxX = (windowWidth - placeable.width - marginPx).coerceAtLeast(marginPx)
                    val preferredX = anchorBounds.right - placeable.width + horizontalOffsetPx
                    val x = preferredX.coerceIn(marginPx, maxX)

                    val belowY = anchorBounds.bottom + verticalGapPx
                    val aboveY = anchorBounds.top - placeable.height - verticalGapPx
                    val y = if (belowY + placeable.height + marginPx <= windowHeight) {
                        belowY
                    } else {
                        aboveY.coerceAtLeast(marginPx)
                    }

                    if (placeable.width > 0) {
                        pivotX = ((anchorBounds.center.x - x).toFloat() / placeable.width.toFloat())
                            .coerceIn(0.15f, 0.92f)
                    }

                    layout(windowWidth, windowHeight) {
                        placeable.placeRelative(x, y)
                    }
                }
        ) {
            Surface(
                shape = TopBarDropdownShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .graphicsLayer {
                        val p = progress.value.coerceIn(0f, 1f)
                        scaleX = 0.84f + 0.16f * p
                        scaleY = 0.78f + 0.22f * p
                        alpha = (p * 1.35f).coerceIn(0f, 1f)
                        transformOrigin = TransformOrigin(pivotX, 0f)
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .widthIn(min = 112.dp, max = 300.dp)
                        .padding(vertical = 8.dp)
                        .verticalScroll(rememberScrollState()),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun CircularToggleCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .padding(end = 6.dp)
            .size(24.dp)
            .clip(CircleShape)
            .background(
                if (checked) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
            )
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}
