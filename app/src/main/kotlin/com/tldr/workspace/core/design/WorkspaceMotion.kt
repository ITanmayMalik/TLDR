package com.tldr.workspace.core.design

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith

internal const val WORKSPACE_TRANSITION_MILLIS = 260
private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

/**
 * Solid opaque forward card slide so entering and departing screens never bleed through each other.
 * @return Forward push transition.
 */
internal fun workspacePushTransition(): ContentTransform =
    slideInHorizontally(tween(WORKSPACE_TRANSITION_MILLIS, easing = EmphasizedDecelerate)) { it } togetherWith
        slideOutHorizontally(tween(WORKSPACE_TRANSITION_MILLIS, easing = EmphasizedDecelerate)) { -it / 4 }

/**
 * Solid opaque back/pop card slide that keeps the departing screen opaque on top while uncovering
 * the previous screen underneath, seekable 1:1 by predictive back.
 * @param direction Exit direction of the departing screen (`1` slides right for back button / left-edge swipe,
 * `-1` slides left for right-edge swipe).
 * @param predictive When true, uses linear easing so predictive-back gestures track finger movement directly.
 * @return Back/pop transition.
 */
internal fun workspacePopTransition(direction: Int = 1, predictive: Boolean = false): ContentTransform {
    val easing = if (predictive) LinearEasing else EmphasizedDecelerate
    return slideInHorizontally(tween(WORKSPACE_TRANSITION_MILLIS, easing = easing)) { -direction * it / 4 } togetherWith
        slideOutHorizontally(tween(WORKSPACE_TRANSITION_MILLIS, easing = easing)) { direction * it }
}

/** Smooth spring-damped upward reveal for in-window bottom sheets. */
internal fun sheetEnterTransition(): EnterTransition =
    slideInVertically(
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        initialOffsetY = { it },
    ) + fadeIn(tween(180, easing = EmphasizedDecelerate))

/** Crisp downward exit for in-window bottom sheets. */
internal fun sheetExitTransition(): ExitTransition =
    slideOutVertically(
        animationSpec = tween(220, easing = FastOutLinearInEasing),
        targetOffsetY = { it },
    ) + fadeOut(tween(160, easing = FastOutLinearInEasing))

/** Smooth scrim fade-in for modal overlays. */
internal fun scrimEnterTransition(): EnterTransition = fadeIn(tween(240))

/** Smooth scrim fade-out for modal overlays. */
internal fun scrimExitTransition(): ExitTransition = fadeOut(tween(200))
