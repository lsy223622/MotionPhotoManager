package com.lsy223622.motionphotomanager

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.data.MotionPhotoProcessingMode
import com.lsy223622.motionphotomanager.ui.MotionPhotoViewModel
import com.lsy223622.motionphotomanager.ui.PhotoSortMode
import com.lsy223622.motionphotomanager.ui.components.BottomFloatingConsole
import com.lsy223622.motionphotomanager.ui.screen.ClosingPhotoFlight
import com.lsy223622.motionphotomanager.ui.screen.ClosingPhotoOverlay
import com.lsy223622.motionphotomanager.ui.screen.FlightLiveState
import com.lsy223622.motionphotomanager.ui.screen.GridThumbnailCornerRadius
import com.lsy223622.motionphotomanager.ui.screen.MotionPhotoGrid
import com.lsy223622.motionphotomanager.ui.screen.MotionPhotoPreviewScreen
import com.lsy223622.motionphotomanager.ui.screen.PhotoBoundsRegistry
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByFileSizeDesc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByPhotoSizeDesc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByTimestampAsc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByTimestampDesc
import com.lsy223622.motionphotomanager.ui.screen.sortPhotosByVideoSizeDesc
import com.lsy223622.motionphotomanager.ui.theme.MotionPhotoManagerTheme
import kotlinx.coroutines.launch
import android.graphics.Color as AndroidColor

private val FloatingConsoleBottomPadding = 32.dp
private val FloatingConsoleExpandedHeight = 140.dp
private val PhotoGridBottomClearance = FloatingConsoleBottomPadding + FloatingConsoleExpandedHeight + 12.dp

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                    val allGranted = permissions.entries.all { it.value }
                    if (allGranted) {
                        viewModel.loadPhotos()
                    } else {
                        Toast.makeText(context, R.string.permission_denied, Toast.LENGTH_LONG).show()
                    }
                }

                LaunchedEffect(Unit) {
                    val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        arrayOf(
                            Manifest.permission.READ_MEDIA_IMAGES,
                            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                            Manifest.permission.ACCESS_MEDIA_LOCATION
                        )
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.ACCESS_MEDIA_LOCATION)
                    } else {
                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
                    }

                    val allGranted = permissions.all {
                        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                    }

                    if (allGranted) {
                        viewModel.loadPhotos()
                    } else {
                        permissionLauncher.launch(permissions)
                    }
                }

                val boundsRegistry = remember { PhotoBoundsRegistry() }
                val gridScrollState = rememberLazyListState()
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
                var closingFlight by remember { mutableStateOf<ClosingPhotoFlight?>(null) }
                var openOverride by remember { mutableStateOf<FlightLiveState?>(null) }
                var isPreviewImmersive by remember { mutableStateOf(false) }
                var isPreviewMuted by remember { mutableStateOf(true) }
                val previewDetailsProgress = remember { Animatable(0f) }
                val detailsScope = rememberCoroutineScope()
                var previewDetailsTravelPx by remember { mutableIntStateOf(1) }
                var previewDetailsClearancePx by remember { mutableIntStateOf(0) }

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
                        previewDetailsProgress.snapTo(0f)
                    }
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
                    Scaffold(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (uiState.isProcessing) Modifier.blur(10.dp) else Modifier),
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        topBar = {
                            HomeTopBar(
                                photoCount = uiState.photos.size,
                                isInitialScanLoading = uiState.isLoading && uiState.photos.isEmpty(),
                                selectedMode = uiState.processingMode,
                                sortMode = uiState.sortMode,
                                deleteOriginalAfterProcessing = uiState.deleteOriginalAfterProcessing,
                                onModeSelected = { viewModel.setProcessingMode(it) },
                                onSortModeSelected = { viewModel.setSortMode(it) },
                                onDeleteOriginalChanged = {
                                    viewModel.setDeleteOriginalAfterProcessing(it)
                                }
                            )
                        }
                    ) { innerPadding ->
                        if (uiState.photos.isEmpty() && !uiState.isLoading) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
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
                                bottomContentPadding = PhotoGridBottomClearance,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }

                        if (uiState.isLoading && uiState.photos.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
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

                    closingFlight?.let { flight ->
                        ClosingPhotoOverlay(
                            flight = flight,
                            boundsRegistry = boundsRegistry,
                            onFinished = {
                                if (closingFlight?.id == flight.id) {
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
                            onSetDetailsExpanded = animateDetailsTo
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
                        onDragDetails = dragDetailsBy,
                        onSettleDetails = settleDetailsDrag,
                        onExpandedDetailsHeightChanged = { totalPx, travelPx ->
                            previewDetailsClearancePx = totalPx
                            previewDetailsTravelPx = travelPx
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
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
    selectedMode: MotionPhotoProcessingMode,
    sortMode: PhotoSortMode,
    deleteOriginalAfterProcessing: Boolean,
    onModeSelected: (MotionPhotoProcessingMode) -> Unit,
    onSortModeSelected: (PhotoSortMode) -> Unit,
    onDeleteOriginalChanged: (Boolean) -> Unit
) {
    var isHelpVisible by remember { mutableStateOf(false) }
    var isSortVisible by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                .padding(start = 20.dp, top = 6.dp, end = 12.dp, bottom = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.motion_photos_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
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
                    Box {
                        IconButton(onClick = { isSortVisible = true }) {
                            SortModeBadgeIcon(
                                sortMode = sortMode,
                                tint = if (sortMode == PhotoSortMode.DATE_DESC) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                cutoutColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        }

                        DropdownMenu(
                            expanded = isSortVisible,
                            onDismissRequest = { isSortVisible = false }
                        ) {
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
                                        isSortVisible = false
                                    }
                                )
                            }
                        }
                    }

                    Box {
                        IconButton(onClick = { isHelpVisible = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                                contentDescription = stringResource(R.string.processing_mode_help),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                    DropdownMenu(
                        expanded = isHelpVisible,
                        onDismissRequest = { isHelpVisible = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.keep_photo_only_help)) },
                            onClick = { isHelpVisible = false }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.keep_video_only_help)) },
                            onClick = { isHelpVisible = false }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.split_both_parts_help)) },
                            onClick = { isHelpVisible = false }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.processing_mode_delete_original_help),
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            },
                            onClick = { isHelpVisible = false }
                        )
                    }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            HomeActionOptionsRow(
                selectedMode = selectedMode,
                deleteOriginalAfterProcessing = deleteOriginalAfterProcessing,
                onModeSelected = onModeSelected,
                onDeleteOriginalChanged = onDeleteOriginalChanged
            )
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
    val baseIcon = when (sortMode) {
        PhotoSortMode.DATE_DESC, PhotoSortMode.DATE_ASC -> Icons.Outlined.CalendarToday
        PhotoSortMode.VIDEO_SIZE_DESC -> Icons.Outlined.Videocam
        PhotoSortMode.PHOTO_SIZE_DESC -> Icons.Outlined.Image
        PhotoSortMode.FILE_SIZE_DESC -> Icons.Outlined.Description
    }
    val isAscending = sortMode == PhotoSortMode.DATE_ASC

    Box(modifier = modifier.size(24.dp)) {
        Icon(
            imageVector = baseIcon,
            contentDescription = stringResource(R.string.sort_photos),
            tint = tint,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 1.dp, top = 1.dp)
                .size(19.dp)
        )

        Canvas(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(width = 10.dp, height = 8.dp)
        ) {
            val w = size.width
            val h = size.height
            val pad = w * 0.14f
            val cutoutPath = Path().apply {
                if (isAscending) {
                    moveTo(w / 2f, 0f)
                    lineTo(w, h)
                    lineTo(0f, h)
                } else {
                    moveTo(0f, 0f)
                    lineTo(w, 0f)
                    lineTo(w / 2f, h)
                }
                close()
            }
            drawPath(cutoutPath, color = cutoutColor)

            val innerPath = Path().apply {
                if (isAscending) {
                    moveTo(w / 2f, pad)
                    lineTo(w - pad, h - pad * 0.5f)
                    lineTo(pad, h - pad * 0.5f)
                } else {
                    moveTo(pad, pad * 0.5f)
                    lineTo(w - pad, pad * 0.5f)
                    lineTo(w / 2f, h - pad)
                }
                close()
            }
            drawPath(innerPath, color = tint)
        }
    }
}

@Composable
private fun HomeActionOptionsRow(
    selectedMode: MotionPhotoProcessingMode,
    deleteOriginalAfterProcessing: Boolean,
    onModeSelected: (MotionPhotoProcessingMode) -> Unit,
    onDeleteOriginalChanged: (Boolean) -> Unit
) {
    val optionLabels = listOf(
        MotionPhotoProcessingMode.PHOTO_ONLY to stringResource(R.string.retain_photo),
        MotionPhotoProcessingMode.VIDEO_ONLY to stringResource(R.string.retain_video),
        MotionPhotoProcessingMode.SPLIT_BOTH to stringResource(R.string.retain_photo_and_video)
    )
    val density = LocalDensity.current
    val selectorHorizontalInset = 4.dp
    val selectorVerticalInset = 4.dp
    val selectedIndex = optionLabels.indexOfFirst { it.first == selectedMode }.coerceAtLeast(0)
    val optionMetrics = remember {
        mutableStateListOf<OptionMetric>().apply {
            repeat(optionLabels.size) {
                add(OptionMetric(0.dp, 0.dp))
            }
        }
    }
    var selectorRootOffset by remember { mutableStateOf(0.dp) }
    val selectedMetric = optionMetrics.getOrNull(selectedIndex) ?: OptionMetric(0.dp, 0.dp)
    val hasMeasuredOptions = optionMetrics.all { it.width > 0.dp }
    var enableIndicatorAnimation by remember { mutableStateOf(false) }

    LaunchedEffect(hasMeasuredOptions) {
        if (hasMeasuredOptions && !enableIndicatorAnimation) {
            enableIndicatorAnimation = true
        }
    }

    val indicatorOffset = if (enableIndicatorAnimation) {
        val animatedOffset by animateDpAsState(
            targetValue = selectedMetric.offset,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            label = "ModeIndicatorOffset"
        )
        animatedOffset
    } else {
        selectedMetric.offset
    }
    val indicatorWidth = if (enableIndicatorAnimation) {
        val animatedWidth by animateDpAsState(
            targetValue = selectedMetric.width,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            label = "ModeIndicatorWidth"
        )
        animatedWidth
    } else {
        selectedMetric.width
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.retain_prefix),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(end = 8.dp)
        )

        Box(
            modifier = Modifier
                .wrapContentWidth()
                .height(44.dp)
                .clip(ContinuousRoundedRectangle(22.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f))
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
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
            }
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
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private data class OptionMetric(
    val offset: Dp,
    val width: Dp
)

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
                else MaterialTheme.colorScheme.surfaceContainerHighest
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
