package com.pulpit.scripture.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    background = Color(0xFF0B0B0D), surface = Color(0xFF17171B), onBackground = Color(0xFFF3EFE6),
    onSurface = Color(0xFFF3EFE6), primary = Color(0xFFE0B659), onPrimary = Color(0xFF1A1405),
    surfaceVariant = Color(0xFF24242A), onSurfaceVariant = Color(0xFFC9C4B8), secondaryContainer = Color(0xFF4A3B12),
    onSecondaryContainer = Color(0xFFFFE9A8)
)
private val Light = lightColorScheme(
    background = Color(0xFFFFFFFF), surface = Color(0xFFF4F1EA), onBackground = Color(0xFF111111),
    onSurface = Color(0xFF111111), primary = Color(0xFF7A5400), onPrimary = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE9E4D8), onSurfaceVariant = Color(0xFF3A372F), secondaryContainer = Color(0xFFFFE08A),
    onSecondaryContainer = Color(0xFF2B1D00)
)

@Composable
fun PulpitTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
