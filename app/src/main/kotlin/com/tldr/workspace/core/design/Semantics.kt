package com.tldr.workspace.core.design

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/**
 * Labels an icon or graphic for a screen reader.
 * @param label Human-readable description.
 * @return Modifier with an accessibility description.
 */
internal fun Modifier.accessibleLabel(label: String): Modifier = semantics { contentDescription = label }

/**
 * Marks a heading for accessibility navigation.
 * @return Modifier with heading semantics.
 */
internal fun Modifier.headingLabel(): Modifier = semantics { heading() }
