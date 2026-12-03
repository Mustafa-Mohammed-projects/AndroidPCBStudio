package com.pcbstudio.presentation.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFF0E7C4A), onPrimary = Color.White,
    primaryContainer = Color(0xFFC8F2DA), onPrimaryContainer = Color(0xFF00210F),
    secondary = Color(0xFF9A7B1F), secondaryContainer = Color(0xFFFFEFB8), onSecondaryContainer = Color(0xFF2E2300),
    tertiary = Color(0xFF2B5FA8),
    background = Color(0xFFF6F8F5), surface = Color(0xFFF6F8F5),
    surfaceVariant = Color(0xFFE3EAE3), surfaceContainer = Color(0xFFEDF2EC), surfaceContainerHigh = Color(0xFFE6EDE5),
    outline = Color(0xFF6F7A71),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF6FDB9C), onPrimary = Color(0xFF00391C),
    primaryContainer = Color(0xFF005229), onPrimaryContainer = Color(0xFFC8F2DA),
    secondary = Color(0xFFE5C25A), secondaryContainer = Color(0xFF4B3A00), onSecondaryContainer = Color(0xFFFFEFB8),
    tertiary = Color(0xFF9CC2FF),
    background = Color(0xFF0F1411), surface = Color(0xFF0F1411),
    surfaceVariant = Color(0xFF3B4A3F), surfaceContainer = Color(0xFF1A201C), surfaceContainerHigh = Color(0xFF242B26),
    outline = Color(0xFF8A968C),
)

/**
 * Cairo is looked up by name at run time, so the project builds with or without the font files.
 * Drop `cairo_regular.ttf` / `cairo_bold.ttf` (or one variable `cairo.ttf`) into `res/font/` to enable it.
 */
private fun cairoFamily(context: Context): FontFamily {
    fun id(name: String) = context.resources.getIdentifier(name, "font", context.packageName)
    val single = id("cairo")
    val regular = id("cairo_regular").takeIf { it != 0 } ?: single
    val bold = id("cairo_bold").takeIf { it != 0 } ?: single
    if (regular == 0 && bold == 0) return FontFamily.Default
    val fonts = buildList {
        if (regular != 0) { add(Font(regular, FontWeight.Normal)); add(Font(regular, FontWeight.Medium)) }
        if (bold != 0) { add(Font(bold, FontWeight.SemiBold)); add(Font(bold, FontWeight.Bold)) }
    }
    return FontFamily(fonts)
}

private fun typography(family: FontFamily): Typography {
    fun s(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
    return Typography(
        displaySmall = s(32, 40, FontWeight.Bold), headlineMedium = s(26, 34, FontWeight.Bold),
        headlineSmall = s(22, 30, FontWeight.SemiBold), titleLarge = s(20, 28, FontWeight.SemiBold),
        titleMedium = s(16, 24, FontWeight.SemiBold), titleSmall = s(14, 20, FontWeight.Medium),
        bodyLarge = s(16, 26), bodyMedium = s(14, 22), bodySmall = s(12, 18),
        labelLarge = s(14, 20, FontWeight.Medium), labelMedium = s(12, 16, FontWeight.Medium), labelSmall = s(11, 16, FontWeight.Medium),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** Material 3 theme with the Cairo UI font (when bundled), rounded shapes and day/night colours. */
@Composable
fun PcbStudioTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val type = remember(context) { typography(cairoFamily(context)) }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = type, shapes = AppShapes, content = content)
}
