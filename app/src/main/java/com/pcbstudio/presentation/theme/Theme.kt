package com.pcbstudio.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(primary = Color(0xFF0B6B3A), secondary = Color(0xFF8A6D1D))
private val Dark = darkColorScheme(primary = Color(0xFF6FDB9C), secondary = Color(0xFFE5C25A))

/** Material 3 theme following the system day/night setting. */
@Composable
fun PcbStudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
