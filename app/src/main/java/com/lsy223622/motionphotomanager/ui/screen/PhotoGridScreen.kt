package com.lsy223622.motionphotomanager.ui.screen

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.R
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.ui.PhotoSortMode
import com.lsy223622.motionphotomanager.ui.components.CircleCheckState
import com.lsy223622.motionphotomanager.ui.components.CircularSelectionCheckbox
import com.lsy223622.motionphotomanager.ui.components.FrostedBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class
)
internal fun MotionPhotoGrid(
    photos: List<MotionPhoto>,
    selectedIds: Set<Long>,
    activePreviewPhotoId: Long?,
    closingPhotoId: Long? = null,
    sortMode: PhotoSortMode = PhotoSortMode.DATE_DESC,
    boundsRegistry: PhotoBoundsRegistry,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onToggleSelection: (Long) -> Unit,
    onToggleDaySelection: (Set<Long>) -> Unit,
    onSetSelection: (Set<Long>) -> Unit,
    onPreviewPhoto: (MotionPhoto) -> Unit,
    scrollState: LazyListState,
    topContentPadding: Dp = 0.dp,
    bottomContentPadding: Dp = 8.dp,
    backdropLayer: GraphicsLayer? = null,
    modifier: Modifier = Modifier
) {
    val dateFormat = stringResource(R.string.date_group_title_format)
    val monthLabelFormat = stringResource(R.string.fast_scroll_month_format)
    val isDateSort = sortMode == PhotoSortMode.DATE_DESC || sortMode == PhotoSortMode.DATE_ASC
    val groupedPhotos = remember(photos, dateFormat, sortMode) {
        if (isDateSort) {
            buildDateGroups(
                photos = photos,
                titleFormat = dateFormat,
                ascending = sortMode == PhotoSortMode.DATE_ASC
            )
        } else {
            emptyList()
        }
    }
    val sizeSortedRows = remember(photos, sortMode) {
        if (!isDateSort) {
            photos.chunked(4)
        } else {
            emptyList()
        }
    }
    val itemLabels = remember(groupedPhotos, sizeSortedRows, sortMode, monthLabelFormat) {
        buildList {
            if (isDateSort) {
                val monthFormatter = SimpleDateFormat(monthLabelFormat, Locale.getDefault())
                groupedPhotos.forEach { group ->
                    val label = group.photos.firstOrNull()?.let { photo ->
                        val ts = resolvePhotoTimestamp(photo)
                        if (ts > 0L) monthFormatter.format(Date(ts)) else group.title
                    } ?: group.title
                    add(label) // stickyHeader
                    val rowCount = (group.photos.size + 3) / 4
                    repeat(rowCount) { add(label) }
                    add(label) // spacer
                }
            } else {
                val headerLabel = sizeSortedRows.firstOrNull()?.firstOrNull()?.let {
                    formatGridSize(resolveSortMetricBytes(it, sortMode))
                }.orEmpty()
                add(headerLabel) // stickyHeader
                sizeSortedRows.forEach { row ->
                    add(row.firstOrNull()?.let { formatGridSize(resolveSortMetricBytes(it, sortMode)) }.orEmpty())
                }
            }
        }
    }
    val showThumbnailCheckboxes = selectedIds.isNotEmpty()
    val currentPhotos by rememberUpdatedState(photos)
    val currentSelectedIds by rememberUpdatedState(selectedIds)
    val currentOnSetSelection by rememberUpdatedState(onSetSelection)
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 72.dp.toPx() }
    val maxAutoScrollStepPx = with(density) { 18.dp.toPx() }

    var gridViewportSize by remember { mutableStateOf(IntSize.Zero) }
    var stickyHeaderHeightPx by remember { mutableIntStateOf(0) }
    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }
    var lastDragLocalOffset by remember { mutableStateOf<Offset?>(null) }
    var dragAnchorIndex by remember { mutableStateOf<Int?>(null) }
    var dragBaseSelection by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var dragSelectMode by remember { mutableStateOf(true) }
    var lastDragHoveredId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(sortMode) {
        scrollState.scrollToItem(0)
    }

    fun applyDragRangeAt(localOffset: Offset) {
        val anchor = dragAnchorIndex ?: return
        val hoveredId = boundsRegistry.findPhotoIdAtGridPoint(localOffset) ?: return
        val hoveredIndex = currentPhotos.indexOfFirst { it.id == hoveredId }
        if (hoveredIndex < 0) return

        if (hoveredId != lastDragHoveredId) {
            lastDragHoveredId = hoveredId
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        val startIndex = minOf(anchor, hoveredIndex)
        val endIndex = maxOf(anchor, hoveredIndex)
        val rangeIds = currentPhotos.subList(startIndex, endIndex + 1).map { it.id }.toSet()
        val updated = if (dragSelectMode) {
            dragBaseSelection + rangeIds
        } else {
            dragBaseSelection - rangeIds
        }
        currentOnSetSelection(updated)
    }

    LaunchedEffect(autoScrollSpeed) {
        while (autoScrollSpeed != 0f) {
            scrollState.scrollBy(autoScrollSpeed)
            lastDragLocalOffset?.let(::applyDragRangeAt)
            delay(16L)
        }
    }

    val sizeSortHeaderTitle = when (sortMode) {
        PhotoSortMode.PHOTO_SIZE_DESC -> stringResource(R.string.sorted_by_photo_size_header)
        PhotoSortMode.FILE_SIZE_DESC -> stringResource(R.string.sorted_by_file_size_header)
        else -> stringResource(R.string.sorted_by_video_size_header)
    }
    val stickyHeaderEntries = remember(groupedPhotos, sizeSortedRows, photos, selectedIds, sortMode, sizeSortHeaderTitle) {
        buildList {
            if (isDateSort) {
                var idx = 0
                groupedPhotos.forEach { group ->
                    val selectedCount = group.photoIds.count { it in selectedIds }
                    val dayCheckState = when (selectedCount) {
                        0 -> CircleCheckState.Unchecked
                        group.photoIds.size -> CircleCheckState.Checked
                        else -> CircleCheckState.Indeterminate
                    }
                    add(
                        StickyHeaderEntry(
                            lazyIndex = idx,
                            title = group.title,
                            count = group.photos.size,
                            photoIds = group.photoIds,
                            state = dayCheckState
                        )
                    )
                    idx += 1 + (group.photos.size + 3) / 4 + 1
                }
            } else if (photos.isNotEmpty()) {
                val allPhotoIds = photos.map { it.id }.toSet()
                val allSelectedCount = allPhotoIds.count { it in selectedIds }
                val allCheckState = when {
                    allSelectedCount == 0 -> CircleCheckState.Unchecked
                    allSelectedCount == allPhotoIds.size -> CircleCheckState.Checked
                    else -> CircleCheckState.Indeterminate
                }
                add(
                    StickyHeaderEntry(
                        lazyIndex = 0,
                        title = sizeSortHeaderTitle,
                        count = photos.size,
                        photoIds = allPhotoIds,
                        state = allCheckState
                    )
                )
            }
        }
    }

    val topCutoffPx = with(density) { topContentPadding.roundToPx() }
    val activeStickyOverlay by remember(stickyHeaderEntries, topCutoffPx, stickyHeaderHeightPx) {
        derivedStateOf {
            if (stickyHeaderEntries.isEmpty()) return@derivedStateOf null
            val layoutInfo = scrollState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty()) return@derivedStateOf null
            val vpStart = layoutInfo.viewportStartOffset

            val firstUnderTopBar = visibleItems.firstOrNull { item ->
                (item.offset - vpStart) + item.size > topCutoffPx
            } ?: visibleItems.first()

            val activeEntryIdx = stickyHeaderEntries.indexOfLast { it.lazyIndex <= firstUnderTopBar.index }
            if (activeEntryIdx < 0) return@derivedStateOf null
            val activeEntry = stickyHeaderEntries[activeEntryIdx]

            val activeInline = visibleItems.firstOrNull { it.index == activeEntry.lazyIndex }
            if (activeInline != null && (activeInline.offset - vpStart) > topCutoffPx) {
                // Inline header is still naturally below the top bar; no pinned overlay needed yet.
                return@derivedStateOf null
            }

            var pushOffsetY = 0
            val nextEntry = stickyHeaderEntries.getOrNull(activeEntryIdx + 1)
            if (nextEntry != null && stickyHeaderHeightPx > 0) {
                val nextInline = visibleItems.firstOrNull { it.index == nextEntry.lazyIndex }
                if (nextInline != null) {
                    val nextTopY = nextInline.offset - vpStart
                    if (nextTopY < topCutoffPx + stickyHeaderHeightPx) {
                        pushOffsetY = (nextTopY - (topCutoffPx + stickyHeaderHeightPx)).coerceAtMost(0)
                    }
                }
            }

            ActiveStickyOverlay(entry = activeEntry, pushOffsetY = pushOffsetY)
        }
    }

    val pullToRefreshState = rememberPullToRefreshState()
    val backdropInvalidationKey = {
        scrollState.firstVisibleItemIndex * 10_000 +
            scrollState.firstVisibleItemScrollOffset +
            photos.size * 31 +
            selectedIds.size
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .drawWithContent {
                    backdropInvalidationKey()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdropLayer != null) {
                        backdropLayer.record {
                            this@drawWithContent.drawContent()
                        }
                    }
                    drawContent()
                }
        ) {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                state = pullToRefreshState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullToRefreshState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = topContentPadding)
                    )
                },
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { boundsRegistry.updateGridViewport(it) }
            ) {
            LazyColumn(
                state = scrollState,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { gridViewportSize = it }
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                val startId = boundsRegistry.findPhotoIdAtGridPoint(offset) ?: return@detectDragGesturesAfterLongPress
                                val startIndex = currentPhotos.indexOfFirst { it.id == startId }
                                if (startIndex < 0) return@detectDragGesturesAfterLongPress

                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                dragAnchorIndex = startIndex
                                dragBaseSelection = currentSelectedIds
                                dragSelectMode = startId !in currentSelectedIds
                                lastDragHoveredId = startId
                                lastDragLocalOffset = offset
                                applyDragRangeAt(offset)
                            },
                            onDrag = { change, _ ->
                                if (dragAnchorIndex == null) return@detectDragGesturesAfterLongPress
                                change.consume()
                                val pos = change.position
                                lastDragLocalOffset = pos
                                applyDragRangeAt(pos)

                                val viewportHeight = gridViewportSize.height.toFloat()
                                autoScrollSpeed = when {
                                    pos.y < topCutoffPx + edgeThresholdPx -> {
                                        val factor = (((topCutoffPx + edgeThresholdPx) - pos.y) / edgeThresholdPx).coerceIn(0f, 1f)
                                        -maxAutoScrollStepPx * factor
                                    }
                                    viewportHeight > 0f && pos.y > viewportHeight - edgeThresholdPx -> {
                                        val factor = ((pos.y - (viewportHeight - edgeThresholdPx)) / edgeThresholdPx).coerceIn(0f, 1f)
                                        maxAutoScrollStepPx * factor
                                    }
                                    else -> 0f
                                }
                            },
                            onDragEnd = {
                                autoScrollSpeed = 0f
                                dragAnchorIndex = null
                                lastDragHoveredId = null
                                lastDragLocalOffset = null
                            },
                            onDragCancel = {
                                autoScrollSpeed = 0f
                                dragAnchorIndex = null
                                lastDragHoveredId = null
                                lastDragLocalOffset = null
                            }
                        )
                    },
                contentPadding = PaddingValues(
                    start = 8.dp,
                    top = topContentPadding + 8.dp,
                    end = 8.dp,
                    bottom = bottomContentPadding
                )
            ) {
                if (isDateSort) {
                    var groupStartIdx = 0
                    groupedPhotos.forEach { group ->
                        val headerLazyIndex = groupStartIdx
                        val selectedCount = group.photoIds.count { it in selectedIds }
                        val dayCheckState = when (selectedCount) {
                            0 -> CircleCheckState.Unchecked
                            group.photoIds.size -> CircleCheckState.Checked
                            else -> CircleCheckState.Indeterminate
                        }

                        item(key = "header_${group.dateKey}") {
                            val isHiddenByOverlay = activeStickyOverlay?.entry?.lazyIndex == headerLazyIndex
                            DateGroupHeader(
                                title = group.title,
                                count = group.photos.size,
                                state = dayCheckState,
                                onToggle = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    onToggleDaySelection(group.photoIds)
                                },
                                modifier = Modifier
                                    .alpha(if (isHiddenByOverlay) 0f else 1f)
                                    .onGloballyPositioned {
                                        stickyHeaderHeightPx = it.size.height
                                        boundsRegistry.updateStickyHeaderHeight(it.size.height.toFloat())
                                    }
                            )
                        }

                        val photoRows = group.photos.chunked(4)
                        items(
                            items = photoRows,
                            key = { rowPhotos -> "row_${group.dateKey}_${rowPhotos.first().id}" }
                        ) { rowPhotos ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                rowPhotos.forEach { photo ->
                                    PhotoGridItem(
                                        photo = photo,
                                        isSelected = selectedIds.contains(photo.id),
                                        showSelectionControls = showThumbnailCheckboxes,
                                        isPreviewing = activePreviewPhotoId == photo.id || closingPhotoId == photo.id,
                                        videoSizeBadge = null,
                                        boundsRegistry = boundsRegistry,
                                        onPreviewPhoto = onPreviewPhoto,
                                        onToggleSelection = {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            onToggleSelection(it)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                repeat(4 - rowPhotos.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }

                        item(key = "space_${group.dateKey}") {
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        groupStartIdx += 1 + photoRows.size + 1
                    }
                } else {
                    val allPhotoIds = photos.map { it.id }.toSet()
                    val allSelectedCount = allPhotoIds.count { it in selectedIds }
                    val allCheckState = when {
                        allPhotoIds.isEmpty() || allSelectedCount == 0 -> CircleCheckState.Unchecked
                        allSelectedCount == allPhotoIds.size -> CircleCheckState.Checked
                        else -> CircleCheckState.Indeterminate
                    }
                    item(key = "header_${sortMode.name}") {
                        val isHiddenByOverlay = activeStickyOverlay?.entry?.lazyIndex == 0
                        DateGroupHeader(
                            title = sizeSortHeaderTitle,
                            count = photos.size,
                            state = allCheckState,
                            onToggle = {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onToggleDaySelection(allPhotoIds)
                            },
                            modifier = Modifier
                                .alpha(if (isHiddenByOverlay) 0f else 1f)
                                .onGloballyPositioned {
                                    stickyHeaderHeightPx = it.size.height
                                    boundsRegistry.updateStickyHeaderHeight(it.size.height.toFloat())
                                }
                        )
                    }
                    items(
                        items = sizeSortedRows,
                        key = { rowPhotos -> "row_size_${sortMode.name}_${rowPhotos.first().id}" }
                    ) { rowPhotos ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowPhotos.forEach { photo ->
                                PhotoGridItem(
                                    photo = photo,
                                    isSelected = selectedIds.contains(photo.id),
                                    showSelectionControls = showThumbnailCheckboxes,
                                    isPreviewing = activePreviewPhotoId == photo.id || closingPhotoId == photo.id,
                                    videoSizeBadge = formatGridSize(resolveSortMetricBytes(photo, sortMode)),
                                    boundsRegistry = boundsRegistry,
                                    onPreviewPhoto = onPreviewPhoto,
                                    onToggleSelection = {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        onToggleSelection(it)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            repeat(4 - rowPhotos.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        } // End recorded grid backdrop container

        // Frosted-glass sticky DateGroupHeader pinned right below HomeTopBar
        activeStickyOverlay?.let { overlay ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = topContentPadding)
                    .clipToBounds()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset { IntOffset(0, overlay.pushOffsetY) }
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    FrostedBackdrop(
                        backdropLayer = backdropLayer,
                        shape = RectangleShape,
                        overlayColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
                        fallbackOverlayColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        blurRadius = 24.dp,
                        invalidationKey = backdropInvalidationKey,
                        modifier = Modifier.matchParentSize()
                    )
                    DateGroupHeader(
                        title = overlay.entry.title,
                        count = overlay.entry.count,
                        state = overlay.entry.state,
                        onToggle = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onToggleDaySelection(overlay.entry.photoIds)
                        },
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .onGloballyPositioned {
                                stickyHeaderHeightPx = it.size.height
                                boundsRegistry.updateStickyHeaderHeight(it.size.height.toFloat())
                            }
                    )
                }
            }
        }

        if (itemLabels.size > 12) {
            GridFastScroller(
                scrollState = scrollState,
                itemLabels = itemLabels,
                topClearance = topContentPadding + 48.dp,
                bottomClearance = bottomContentPadding,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

private data class StickyHeaderEntry(
    val lazyIndex: Int,
    val title: String,
    val count: Int,
    val photoIds: Set<Long>,
    val state: CircleCheckState
)

private data class ActiveStickyOverlay(
    val entry: StickyHeaderEntry,
    val pushOffsetY: Int
)

@Composable
private fun DateGroupHeader(
    title: String,
    count: Int,
    state: CircleCheckState,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp)
            )
            CircularSelectionCheckbox(
                state = state,
                onClick = onToggle
            )
        }
    }
}

@Composable
private fun PhotoGridItem(
    photo: MotionPhoto,
    isSelected: Boolean,
    showSelectionControls: Boolean,
    isPreviewing: Boolean,
    videoSizeBadge: String? = null,
    boundsRegistry: PhotoBoundsRegistry,
    onPreviewPhoto: (MotionPhoto) -> Unit,
    onToggleSelection: (Long) -> Unit,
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

    DisposableEffect(photo.id) {
        onDispose {
            boundsRegistry.removeItem(photo.id)
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .onGloballyPositioned { coords ->
                boundsRegistry.updateItemCoordinates(photo.id, coords)
            }
            .clip(ContinuousRoundedRectangle(GridThumbnailCornerRadius))
            .clickable { onPreviewPhoto(photo) }
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (isPreviewing) 0f else 1f },
            contentScale = ContentScale.Crop
        )

        AnimatedVisibility(
            visible = isSelected,
            enter = fadeIn(animationSpec = tween(durationMillis = 160)),
            exit = fadeOut(animationSpec = tween(durationMillis = 160)),
            modifier = Modifier.graphicsLayer { alpha = if (isPreviewing) 0f else 1f }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
            )
        }

        AnimatedVisibility(
            visible = showSelectionControls,
            enter = fadeIn(animationSpec = tween(durationMillis = 160)),
            exit = fadeOut(animationSpec = tween(durationMillis = 160)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .graphicsLayer { alpha = if (isPreviewing) 0f else 1f }
        ) {
            CircularSelectionCheckbox(
                state = if (isSelected) CircleCheckState.Checked else CircleCheckState.Unchecked,
                onClick = { onToggleSelection(photo.id) }
            )
        }

        if (videoSizeBadge != null && !isPreviewing) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(ContinuousRoundedRectangle(6.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = videoSizeBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun GridFastScroller(
    scrollState: LazyListState,
    itemLabels: List<String>,
    topClearance: Dp = 48.dp,
    bottomClearance: Dp,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var trackHeightPx by remember { mutableIntStateOf(0) }
    var trackCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var thumbCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var isDraggingThumb by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var isVisible by remember { mutableStateOf(false) }
    var lastHapticLabel by remember { mutableStateOf("") }

    val thumbHeightPx = with(density) { 44.dp.toPx() }
    val totalItems = itemLabels.size.coerceAtLeast(1)
    val maxIndex = (totalItems - 1).coerceAtLeast(1)

    LaunchedEffect(scrollState.isScrollInProgress, isDraggingThumb) {
        if (scrollState.isScrollInProgress || isDraggingThumb) {
            isVisible = true
        } else {
            delay(1200L)
            isVisible = false
        }
    }

    val barAlpha by animateFloatAsState(
        targetValue = if (isVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "FastScrollerAlpha"
    )
    val thumbWidthDp = if (isDraggingThumb) 8.dp else 5.dp

    val listFraction = (scrollState.firstVisibleItemIndex.toFloat() / maxIndex.toFloat()).coerceIn(0f, 1f)
    val activeFraction = if (isDraggingThumb) dragFraction else listFraction
    val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbTopPx = activeFraction * usableTrackPx
    val activeIndex = (activeFraction * maxIndex).roundToInt().coerceIn(0, itemLabels.lastIndex)
    val activeLabel = itemLabels.getOrElse(activeIndex) { "" }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(top = topClearance, bottom = bottomClearance + 8.dp, end = 4.dp)
            .graphicsLayer { alpha = barAlpha }
    ) {
        if (isDraggingThumb && activeLabel.isNotEmpty()) {
            Surface(
                shape = ContinuousRoundedRectangle(14.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 36.dp)
                    .offset { IntOffset(0, (thumbTopPx + thumbHeightPx * 0.1f).roundToInt()) }
            ) {
                Text(
                    text = activeLabel,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(24.dp)
                .fillMaxHeight()
                .onGloballyPositioned { coords ->
                    trackCoords = coords
                    trackHeightPx = coords.size.height
                }
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                    .width(24.dp)
                    .height(48.dp)
                    .onGloballyPositioned { thumbCoords = it }
                    .then(
                        if (isVisible || isDraggingThumb) {
                            Modifier.pointerInput(itemLabels) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (trackHeightPx <= 0) return@awaitEachGesture
                                    down.consume()
                                    isDraggingThumb = true
                                    val grabOffsetInThumb = down.position.y
                                    fun updateAtRootY(pointerRootY: Float) {
                                        val trackTopY = trackCoords?.takeIf { it.isAttached }?.positionInRoot()?.y
                                            ?: return
                                        val usable = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                                        val newTop = (pointerRootY - trackTopY - grabOffsetInThumb).coerceIn(0f, usable)
                                        val f = (newTop / usable).coerceIn(0f, 1f)
                                        dragFraction = f
                                        val idx = (f * maxIndex).roundToInt().coerceIn(0, itemLabels.lastIndex)
                                        val lbl = itemLabels.getOrElse(idx) { "" }
                                        if (lbl != lastHapticLabel && lbl.isNotEmpty()) {
                                            lastHapticLabel = lbl
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        }
                                        scope.launch { scrollState.scrollToItem(idx) }
                                    }
                                    do {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull() ?: break
                                        if (change.pressed) {
                                            change.consume()
                                            val rootY = thumbCoords?.takeIf { it.isAttached }
                                                ?.localToRoot(change.position)?.y
                                            if (rootY != null) {
                                                updateAtRootY(rootY)
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                    isDraggingThumb = false
                                }
                            }
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .width(thumbWidthDp)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDraggingThumb) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                            }
                        )
                )
            }
        }
    }
}

private fun resolveSortMetricBytes(photo: MotionPhoto, sortMode: PhotoSortMode): Long {
    return when (sortMode) {
        PhotoSortMode.VIDEO_SIZE_DESC -> photo.effectiveVideoBytes
        PhotoSortMode.PHOTO_SIZE_DESC -> photo.effectivePhotoBytes
        PhotoSortMode.FILE_SIZE_DESC -> photo.totalAssetBytes
        else -> 0L
    }
}

private fun formatGridSize(bytes: Long): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    return if (safeBytes >= 1024L * 1024L) {
        String.format(Locale.getDefault(), "%.1f MB", safeBytes / (1024.0 * 1024.0))
    } else {
        String.format(Locale.getDefault(), "%.0f KB", safeBytes / 1024.0)
    }
}

private data class DatePhotoGroup(
    val dateKey: String,
    val title: String,
    val photoIds: Set<Long>,
    val photos: List<MotionPhoto>
)

private fun buildDateGroups(
    photos: List<MotionPhoto>,
    titleFormat: String,
    ascending: Boolean = false
): List<DatePhotoGroup> {
    val keyFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val titleFormatter = SimpleDateFormat(titleFormat, Locale.getDefault())

    val sorted = if (ascending) {
        photos.sortedBy { resolvePhotoTimestamp(it) }
    } else {
        photos.sortedByDescending { resolvePhotoTimestamp(it) }
    }
    val grouped = sorted.groupBy { photo ->
        val time = resolvePhotoTimestamp(photo)
        keyFormatter.format(Date(time))
    }

    return grouped.map { (key, groupPhotos) ->
        val firstTimestamp = resolvePhotoTimestamp(groupPhotos.first())
        DatePhotoGroup(
            dateKey = key,
            title = titleFormatter.format(Date(firstTimestamp)),
            photoIds = groupPhotos.map { it.id }.toSet(),
            photos = groupPhotos
        )
    }
}

internal fun sortPhotosByTimestampDesc(photos: List<MotionPhoto>): List<MotionPhoto> {
    return photos.sortedByDescending { resolvePhotoTimestamp(it) }
}

internal fun sortPhotosByTimestampAsc(photos: List<MotionPhoto>): List<MotionPhoto> {
    return photos.sortedBy { resolvePhotoTimestamp(it) }
}

internal fun sortPhotosByVideoSizeDesc(photos: List<MotionPhoto>): List<MotionPhoto> {
    return photos.sortedWith(
        compareByDescending<MotionPhoto> { it.effectiveVideoBytes }
            .thenByDescending { resolvePhotoTimestamp(it) }
    )
}

internal fun sortPhotosByPhotoSizeDesc(photos: List<MotionPhoto>): List<MotionPhoto> {
    return photos.sortedWith(
        compareByDescending<MotionPhoto> { it.effectivePhotoBytes }
            .thenByDescending { resolvePhotoTimestamp(it) }
    )
}

internal fun sortPhotosByFileSizeDesc(photos: List<MotionPhoto>): List<MotionPhoto> {
    return photos.sortedWith(
        compareByDescending<MotionPhoto> { it.totalAssetBytes }
            .thenByDescending { resolvePhotoTimestamp(it) }
    )
}

private fun resolvePhotoTimestamp(photo: MotionPhoto): Long {
    return when {
        photo.dateTaken > 0L -> photo.dateTaken
        photo.dateModified > 0L -> photo.dateModified * 1000L
        else -> 0L
    }
}
