package com.tldr.workspace.feature.chat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Tracks a screen's chat operation while its controls are in scope. */
internal class ChatTask(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /**
     * Runs one operation and reports a caller-supplied message on failure.
     * @param failure Feedback to show if the operation fails.
     * @param action Repository operation and success callback.
     */
    fun run(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (cause: Exception) {
                if (cause is CancellationException) throw cause
                error = failure
            } finally {
                busy = false
            }
        }
    }
}
