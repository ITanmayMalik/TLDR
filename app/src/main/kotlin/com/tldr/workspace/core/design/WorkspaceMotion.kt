package com.tldr.workspace.core.design

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

internal const val WORKSPACE_TRANSITION_MILLIS = 220

/**
 * Creates a modest horizontal transition that is also seekable by the system back gesture.
 * @param direction Direction of entry relative to the departing view.
 * @return Navigation transition with a short slide and fade.
 */
internal fun workspaceTransition(direction: Int): ContentTransform =
    (fadeIn(tween(180)) + slideInHorizontally(tween(WORKSPACE_TRANSITION_MILLIS)) { direction * it / 8 }) togetherWith
        (fadeOut(tween(160)) + slideOutHorizontally(tween(WORKSPACE_TRANSITION_MILLIS)) { -direction * it / 5 })
