package com.lsy223622.motionphotomanager.ui.screen

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.dp

internal const val PREVIEW_FADE_IN_DURATION_MS = 180
internal const val PREVIEW_FADE_OUT_DURATION_MS = 220
internal val GridThumbnailCornerRadius = 10.dp

@OptIn(ExperimentalSharedTransitionApi::class)
internal val PhotoSharedBoundsTransform = BoundsTransform { _, _ ->
    spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
}
