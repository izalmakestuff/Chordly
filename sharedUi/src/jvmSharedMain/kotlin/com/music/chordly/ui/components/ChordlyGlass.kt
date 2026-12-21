package com.music.chordly.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp

typealias GlassLayer = @Composable (androidx.compose.foundation.shape.CornerBasedShape) -> Modifier
val LocalChordlyLens = staticCompositionLocalOf<GlassLayer?> { null }
val LocalChordlyGlass = staticCompositionLocalOf { false }

// Scrolling surfaces are part of the backdrop sampled by floating controls.
// Use one cached gradient per material instead of recursively sampling that layer.
@Composable
fun Modifier.chordlySurface(shape: Shape, fallback: Color, lens: Boolean = true, selected: Boolean = false): Modifier {
    if (!LocalChordlyGlass.current) return background(fallback, shape)
    val renderer = LocalChordlyLens.current
    if (!selected && lens && renderer != null && shape is androidx.compose.foundation.shape.CornerBasedShape) {
        return then(renderer(shape))
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    if (selected) {
        // Keep the background visible through the selection, including on a dark page.
        val tint = remember(ink, accent) {
            Brush.linearGradient(listOf(ink.copy(alpha = .22f), accent.copy(alpha = .30f), accent.copy(alpha = .12f)))
        }
        val rim = remember(ink, accent) {
            Brush.linearGradient(listOf(ink.copy(alpha = .64f), accent.copy(alpha = .25f), accent.copy(alpha = .58f)))
        }
        return background(tint, shape).border(1.dp, rim, shape)
    }
    val fill = remember(ink, accent) {
        Brush.linearGradient(listOf(ink.copy(alpha = .125f), accent.copy(alpha = .075f), ink.copy(alpha = .055f)))
    }
    val edge = remember(ink) {
        Brush.linearGradient(listOf(ink.copy(alpha = .32f), ink.copy(alpha = .055f), ink.copy(alpha = .17f)))
    }
    return background(fill, shape).border(.75.dp, edge, shape)
}

@Composable
fun Modifier.chordlyPage(): Modifier {
    val colors = MaterialTheme.colorScheme
    if (!LocalChordlyGlass.current) return background(colors.background)
    val tint = colors.primary.copy(alpha = .145f)
    val clear = colors.primary.copy(alpha = 0f)
    return background(colors.background).background(remember(tint, clear) {
        Brush.linearGradient(listOf(tint, clear, clear, tint.copy(alpha = .06f)))
    })
}

@Composable
fun chordlySheetColor(): Color = if (LocalChordlyGlass.current)
    MaterialTheme.colorScheme.surface.copy(alpha = .91f) else MaterialTheme.colorScheme.background
