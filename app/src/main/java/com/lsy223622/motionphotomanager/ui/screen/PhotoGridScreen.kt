package com.lsy223622.motionphotomanager.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kyant.capsule.ContinuousRoundedRectangle
import com.lsy223622.motionphotomanager.R
import com.lsy223622.motionphotomanager.data.MotionPhoto
import com.lsy223622.motionphotomanager.ui.components.CircleCheckState
import com.lsy223622.motionphotomanager.ui.components.CircularSelectionCheckbox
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
    onPreviewPhoto: (MotionPhoto) -> Unit,
    scrollState: LazyListState,
    bottomContentPadding: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val dateFormat = stringResource(R.string.date_group_title_format)
    val groupedPhotos = remember(photos, dateFormat) { buildDateGroups(photos, dateFormat) }
    val photoRowIndexMap = remember(groupedPhotos) { buildPhotoRowIndexMap(groupedPhotos) }
    val showThumbnailCheckboxes = selectedIds.isNotEmpty()

    LaunchedEffect(activePreviewPhotoId, photoRowIndexMap) {
        val previewId = activePreviewPhotoId ?: return@LaunchedEffect
        val targetIndex = photoRowIndexMap[previewId] ?: return@LaunchedEffect
        val layoutInfo = scrollState.layoutInfo
        val viewportHeight = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
        val headerClearance = (viewportHeight / 5).coerceIn(72, 180)
        val visibleItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIndex }
        val isComfortablyVisible = visibleItem != null &&
            visibleItem.offset >= layoutInfo.viewportStartOffset + headerClearance / 2 &&
            visibleItem.offset + visibleItem.size <= layoutInfo.viewportEndOffset

        if (!isComfortablyVisible) {
            scrollState.scrollToItem(
                index = targetIndex,
                scrollOffset = -headerClearance
            )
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
            modifier = Modifier.fillMaxSize(),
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
                    DisposableEffect(group.dateKey) {
                        onDispose {
                            boundsRegistry.removeStickyHeader(group.dateKey)
                        }
                    }
                    DateGroupHeader(
                        title = group.title,
                        count = group.photos.size,
                        state = dayCheckState,
                        onToggle = { onToggleDaySelection(group.photoIds) },
                        modifier = Modifier.onGloballyPositioned {
                            boundsRegistry.updateStickyHeaderCoordinates(group.dateKey, it)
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
            .combinedClickable(
                onClick = { onPreviewPhoto(photo) },
                onLongClick = {
                    if (!showSelectionControls) {
                        onToggleSelection(photo.id)
                    }
                }
            )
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
            visible = isSelected && !isPreviewing,
            enter = fadeIn(animationSpec = tween(durationMillis = 160)),
            exit = fadeOut(animationSpec = tween(durationMillis = 160))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
            )
        }

        AnimatedVisibility(
            visible = showSelectionControls && !isPreviewing,
            enter = fadeIn(animationSpec = tween(durationMillis = 160)),
            exit = fadeOut(animationSpec = tween(durationMillis = 160)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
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

private fun buildPhotoRowIndexMap(groups: List<DatePhotoGroup>): Map<Long, Int> {
    val indexMap = HashMap<Long, Int>()
    var itemIndex = 0
    groups.forEach { group ->
        itemIndex += 1 // stickyHeader
        group.photos.chunked(4).forEach { rowPhotos ->
            rowPhotos.forEach { photo ->
                indexMap[photo.id] = itemIndex
            }
            itemIndex += 1
        }
        itemIndex += 1 // bottom spacer
    }
    return indexMap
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
