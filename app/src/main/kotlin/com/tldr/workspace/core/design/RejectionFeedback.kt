package com.tldr.workspace.core.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Shows a clear, accessible rejection with a short shake and rejection haptic per attempt.
 * @param message Correction the user can make.
 * @param attempt Changes when another attempt is rejected.
 */
@Composable
internal fun RejectionFeedback(message: String, attempt: Any) {
    val haptics = LocalHapticFeedback.current
    val shake = remember { Animatable(0f) }
    LaunchedEffect(attempt) {
        haptics.performHapticFeedback(HapticFeedbackType.Reject)
        shake.snapTo(0f)
        shake.animateTo(0f, keyframes {
            durationMillis = 300
            -7f at 45
            7f at 100
            -4f at 155
            4f at 210
        })
    }
    Surface(
        modifier = Modifier.fillMaxWidth().graphicsLayer { translationX = shake.value.dp.toPx() }
            .semantics { liveRegion = LiveRegionMode.Assertive },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TldrIcon(AppIcon.Error)
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
