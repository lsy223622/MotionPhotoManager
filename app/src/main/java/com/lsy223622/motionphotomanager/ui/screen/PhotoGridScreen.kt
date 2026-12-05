package com.lsy223622.motionphotomanager.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.R
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.ui.components.CircleCheckState
import com.lsy223622.motionphotomanager.ui.components.CircularSelectionCheckbox
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    boundsRegistry: PhotoBoundsRegistry,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onToggleSelection: (Long) -> Unit,
    onToggleDaySelection: (Set<Long>) -> Unit,
    onSetSelection: (Set<Long>) -> Unit,
    onPreviewPhoto: (MotionPhoto) -> Unit,
    scrollState: LazyListState,
    bottomContentPadding: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val dateFormat = stringResource(R.string.date_group_title_format)
    val groupedPhotos = remember(photos, dateFormat) { buildDateGroups(photos, dateFormat) }
    val showThumbnailCheckboxes = selectedIds.isNotEmpty()
    val currentPhotos by rememberUpdatedState(photos)
    val currentSelectedIds by rememberUpdatedState(selectedIds)
    val currentOnSetSelection by rememberUpdatedState(onSetSelection)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 72.dp.toPx() }
    val maxAutoScrollStepPx = with(density) { 18.dp.toPx() }

    var gridViewportSize by remember { mutableStateOf(IntSize.Zero) }
    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }
    var lastDragLocalOffset by remember { mutableStateOf<Offset?>(null) }
    var dragAnchorIndex by remember { mutableStateOf<Int?>(null) }
    var dragBaseSelection by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var dragSelectMode by remember { mutableStateOf(true) }

    fun applyDragRangeAt(localOffset: Offset) {
        val anchor = dragAnchorIndex ?: return
        val hoveredId = boundsRegistry.findPhotoIdAtGridPoint(localOffset) ?: return
        val hoveredIndex = currentPhotos.indexOfFirst { it.id == hoveredId }
        if (hoveredIndex < 0) return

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

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier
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
                                pos.y < edgeThresholdPx -> {
                                    val factor = ((edgeThresholdPx - pos.y) / edgeThresholdPx).coerceIn(0f, 1f)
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
                            lastDragLocalOffset = null
                        },
                        onDragCancel = {
                            autoScrollSpeed = 0f
                            dragAnchorIndex = null
                            lastDragLocalOffset = null
                        }
                    )
                },
            contentPadding = PaddingValues(
                start = 8.dp,
                top = 8.dp,
                end = 8.dp,
                bottom = bottomContentPadding
            )
        ) {
            groupedPhotos.forEach { group ->
                val selectedCount = group.photoIds.count { it in selectedIds }
                val dayCheckState = when (selectedCount) {
                    0 -> CircleCheckState.Unchecked
                    group.photoIds.size -> CircleCheckState.Checked
                    else -> CircleCheckState.Indeterminate
                }

                stickyHeader(key = "header_${group.dateKey}") {
                    DateGroupHeader(
                        title = group.title,
                        count = group.photos.size,
                        state = dayCheckState,
                        onToggle = { onToggleDaySelection(group.photoIds) },
                        modifier = Modifier.onGloballyPositioned {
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
                                boundsRegistry = boundsRegistry,
                                onPreviewPhoto = onPreviewPhoto,
                                onToggleSelection = onToggleSelection,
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
            }
        }
    }
}

@Composable
private fun DateGroupHeader(
    title: String,
    count: Int,
    state: CircleCheckState,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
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
}

@Composable
private fun PhotoGridItem(
    photo: MotionPhoto,
    isSelected: Boolean,
    showSelectionControls: Boolean,
    isPreviewing: Boolean,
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
    }
}

private data class DatePhotoGroup(
    val dateKey: String,
    val title: String,
    val photoIds: Set<Long>,
    val photos: List<MotionPhoto>
)

private fun buildDateGroups(photos: List<MotionPhoto>, titleFormat: String): List<DatePhotoGroup> {
    val keyFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val titleFormatter = SimpleDateFormat(titleFormat, Locale.getDefault())

    val grouped = photos
        .sortedByDescending { resolvePhotoTimestamp(it) }
        .groupBy { photo ->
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

private fun resolvePhotoTimestamp(photo: MotionPhoto): Long {
    return when {
        photo.dateTaken > 0L -> photo.dateTaken
        photo.dateModified > 0L -> photo.dateModified * 1000L
        else -> 0L
    }
}
