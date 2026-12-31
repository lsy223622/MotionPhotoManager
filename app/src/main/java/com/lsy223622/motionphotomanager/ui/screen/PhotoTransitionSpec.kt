package com.lsy223622.motionphotomanager.ui.screen

import androidx.compose.animation.core.Animatable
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
internal val PreviewVerticalOffset = 0.dp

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
    val showSelectionControls: Boolean = false,
    val initialVelocity: Offset = Offset.Zero,
    val liveState: FlightLiveState = FlightLiveState(startRect, startCornerDp, startScrimAlpha)
)

@Stable
internal class ClosingFlightPlayback(
    val flight: ClosingPhotoFlight,
    initialDestRect: Rect?
) {
    val progress = Animatable(0f)
    val momentumOffsetX = Animatable(0f)
    val momentumOffsetY = Animatable(0f)
    var lastValidDestRect: Rect? = initialDestRect
    var hasLiveDest: Boolean = initialDestRect != null

    fun computeRect(boundsRegistry: PhotoBoundsRegistry, viewportWidth: Int, viewportHeight: Int): Rect {
        val t = progress.value.coerceIn(0f, 1f)
        val liveDest = boundsRegistry.getBounds(flight.photo.id)
        hasLiveDest = liveDest != null
        if (liveDest != null) {
            lastValidDestRect = liveDest
        }
        val dest = liveDest ?: lastValidDestRect
        val baseRect = if (dest != null) {
            lerpRect(flight.startRect, dest, t)
        } else {
            val fallbackW = flight.startRect.width * 0.55f
            val fallbackH = flight.startRect.height * 0.55f
            val cx = viewportWidth / 2f
            val cy = viewportHeight / 2f
            val centerEndRect = Rect(
                left = cx - fallbackW / 2f,
                top = cy - fallbackH / 2f,
                right = cx + fallbackW / 2f,
                bottom = cy + fallbackH / 2f
            )
            lerpRect(flight.startRect, centerEndRect, t)
        }
        return baseRect.translate(momentumOffsetX.value, momentumOffsetY.value)
    }
}

@Stable
internal class PhotoBoundsRegistry {
    private var rootOrigin: Offset = Offset.Zero
    private var gridOrigin: Offset = Offset.Zero
    var rootSize: IntSize = IntSize.Zero
        private set
    var gridTopY: Float = 0f
        private set
    var topBarHeightPx: Float = 0f
        private set
    var stickyHeaderHeight: Float = 0f
        private set
    val topChromeClipY: Float
        get() = maxOf(gridTopY, topBarHeightPx) + stickyHeaderHeight

    private val boundsByPhotoId = HashMap<Long, Rect>()

    fun updateRootCoordinates(coords: LayoutCoordinates) {
        if (coords.isAttached) {
            rootOrigin = coords.positionInRoot()
            rootSize = coords.size
        }
    }

    fun updateGridViewport(coords: LayoutCoordinates) {
        if (coords.isAttached) {
            gridOrigin = coords.positionInRoot() - rootOrigin
            gridTopY = gridOrigin.y.coerceAtLeast(0f)
        }
    }

    fun updateTopBarHeight(heightPx: Float) {
        if (heightPx >= 0f && topBarHeightPx != heightPx) {
            topBarHeightPx = heightPx
        }
    }

    fun updateStickyHeaderHeight(heightPx: Float) {
        if (heightPx > 0f && stickyHeaderHeight != heightPx) {
            stickyHeaderHeight = heightPx
        }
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

    fun findPhotoIdAtGridPoint(localGridOffset: Offset): Long? {
        val point = gridOrigin + localGridOffset
        return boundsByPhotoId.entries.firstOrNull { (_, rect) ->
            rect.contains(point)
        }?.key
    }

    fun toRootRelativeRect(rectInRoot: Rect): Rect {
        return rectInRoot.translate(-rootOrigin.x, -rootOrigin.y)
    }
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
