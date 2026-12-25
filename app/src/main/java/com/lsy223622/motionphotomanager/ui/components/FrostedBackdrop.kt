package com.lsy223622.motionphotomanager.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Renders a real-time GPU-accelerated frosted-glass backdrop on Android 12+ (API 31+)
 * by sampling a recorded full-screen [backdropLayer] clipped to [shape], blurred via
 * [RenderEffect.createBlurEffect], and tinted with [overlayColor].
 * Falls back cleanly to [fallbackOverlayColor] on Android 10–11.
 */
@Composable
fun FrostedBackdrop(
    backdropLayer: GraphicsLayer?,
    shape: Shape,
    overlayColor: Color,
    overlayBrush: Brush? = null,
    fallbackOverlayColor: Color = overlayColor.copy(alpha = (overlayColor.alpha + 0.22f).coerceAtMost(0.95f)),
    blurRadius: Dp = 24.dp,
    invalidationKey: () -> Int = { 0 },
    modifier: Modifier = Modifier
) {
    val supportsRealtimeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && backdropLayer != null
    val density = LocalDensity.current
    val blurPx = with(density) { blurRadius.toPx() }
    val composeBlurEffect = remember(blurPx, supportsRealtimeBlur) {
        if (supportsRealtimeBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0f) {
            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
        } else {
            null
        }
    }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = modifier
            .clip(shape)
            .onGloballyPositioned { coords = it }
    ) {
        if (backdropLayer != null && composeBlurEffect != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        renderEffect = composeBlurEffect
                        clip = true
                    }
                    .drawBehind {
                        // Read invalidationKey in draw phase so this frosted layer redraws
                        // in lockstep with scrolling/content updates without recomposition.
                        invalidationKey()
                        if (backdropLayer.size != IntSize.Zero) {
                            val pos = coords?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
                            translate(left = -pos.x, top = -pos.y) {
                                drawLayer(backdropLayer)
                            }
                        }
                    }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (overlayBrush != null) {
                            Modifier.background(overlayBrush)
                        } else {
                            Modifier.background(overlayColor)
                        }
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(fallbackOverlayColor)
            )
        }
    }
}
