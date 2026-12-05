package com.lsy223622.motionphotomanager.ui.screen

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.lsy223622.motionphotomanager.data.MotionPhoto

internal val GridThumbnailCornerRadius = 10.dp
internal val PreviewVerticalOffset = (-18).dp

internal fun previewSpring() = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 420f,
    visibilityThreshold = 0.003f
)

@Stable
internal class FlightLiveState(
    var currentRect: Rect,
    var currentCornerDp: Float,
    var currentScrimAlpha: Float
)

internal data class ClosingPhotoFlight(
    val id: Long,
    val photo: MotionPhoto,
    val startRect: Rect,
    val startCornerDp: Float,
    val startScrimAlpha: Float,
    val startChromeAlpha: Float,
    val pageNumber: Int,
    val totalCount: Int,
    val isSelected: Boolean,
    val isMuted: Boolean,
    val liveState: FlightLiveState = FlightLiveState(startRect, startCornerDp, startScrimAlpha)
)

@Stable
internal class PhotoBoundsRegistry {
    private var rootOrigin: Offset = Offset.Zero
    var rootSize: IntSize = IntSize.Zero
        private set
    var gridTopY: Float = 0f
        private set
    private val boundsByPhotoId = HashMap<Long, Rect>()
    private val stickyHeaderBounds = HashMap<String, Pair<Float, Float>>()

    fun updateRootCoordinates(coords: LayoutCoordinates) {
        if (coords.isAttached) {
            rootOrigin = coords.positionInRoot()
            rootSize = coords.size
        }
    }

    fun updateGridViewport(coords: LayoutCoordinates) {
        if (coords.isAttached) {
            gridTopY = (coords.positionInRoot().y - rootOrigin.y).coerceAtLeast(0f)
        }
    }

    fun updateStickyHeaderCoordinates(dateKey: String, coords: LayoutCoordinates) {
        if (coords.isAttached) {
            val top = coords.positionInRoot().y - rootOrigin.y
            val bottom = top + coords.size.height
            stickyHeaderBounds[dateKey] = top to bottom
        }
    }

    fun removeStickyHeader(dateKey: String) {
        stickyHeaderBounds.remove(dateKey)
    }

    fun resolveTopChromeClipY(dockTolerancePx: Float): Float {
        var clipY = gridTopY
        val dockLimit = gridTopY + dockTolerancePx
        stickyHeaderBounds.values.forEach { (top, bottom) ->
            if (top <= dockLimit && bottom > clipY) {
                clipY = bottom
            }
        }
        return clipY
    }

    fun updateItemCoordinates(photoId: Long, coords: LayoutCoordinates) {
        if (coords.isAttached) {
            boundsByPhotoId[photoId] = Rect(
                offset = coords.positionInRoot() - rootOrigin,
                size = coords.size.toSize()
            )
        }
    }

    fun removeItem(photoId: Long) {
        boundsByPhotoId.remove(photoId)
    }

    fun getBounds(photoId: Long): Rect? = boundsByPhotoId[photoId]
}

internal fun computePreviewTargetRect(
    viewportSize: IntSize,
    photoAspectRatio: Float,
    verticalOffsetPx: Float
): Rect {
    val safeWidth = viewportSize.width.coerceAtLeast(1).toFloat()
    val safeHeight = viewportSize.height.coerceAtLeast(1).toFloat()
    val safeAspect = if (photoAspectRatio > 0.01f) photoAspectRatio else 1f

    val widthBasedHeight = safeWidth / safeAspect
    val targetWidth: Float
    val targetHeight: Float
    if (widthBasedHeight <= safeHeight) {
        targetWidth = safeWidth
        targetHeight = widthBasedHeight
    } else {
        targetHeight = safeHeight
        targetWidth = safeHeight * safeAspect
    }

    val left = (safeWidth - targetWidth) / 2f
    val top = (safeHeight - targetHeight) / 2f + verticalOffsetPx
    return Rect(left = left, top = top, right = left + targetWidth, bottom = top + targetHeight)
}

internal fun lerpRect(start: Rect, stop: Rect, fraction: Float): Rect {
    return Rect(
        left = start.left + (stop.left - start.left) * fraction,
        top = start.top + (stop.top - start.top) * fraction,
        right = start.right + (stop.right - start.right) * fraction,
        bottom = start.bottom + (stop.bottom - start.bottom) * fraction
    )
}
