package com.dastaan.bench.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp

/** Dastaan design tokens: deep night background, glass surfaces, a violet → cyan brand gradient. */
object DS {
    val Bg = Color(0xFF07070E)
    val Surface = Color(0xFF12121D)
    val Surface2 = Color(0xFF1A1A29)
    val Stroke = Color(0x1AFFFFFF)
    val StrokeStrong = Color(0x33FFFFFF)
    val Text = Color(0xFFF4F4FA)
    val TextDim = Color(0xFF9B9BB4)
    val TextFaint = Color(0xFF5E5E78)

    val Violet = Color(0xFF8B5CF6)
    val Indigo = Color(0xFF6366F1)
    val Cyan = Color(0xFF22D3EE)
    val Pink = Color(0xFFF472B6)
    val Mint = Color(0xFF34D399)
    val Amber = Color(0xFFFBBF24)
    val Red = Color(0xFFF87171)

    val brand: Brush get() = Brush.linearGradient(listOf(Violet, Indigo, Cyan))
    val brandSoft: Brush get() = Brush.linearGradient(listOf(Violet.copy(alpha = 0.22f), Cyan.copy(alpha = 0.16f)))

    /** Six cover palettes, picked from the title so each book keeps its colours. */
    val covers = listOf(
        listOf(Color(0xFF7C3AED), Color(0xFF22D3EE)),
        listOf(Color(0xFFDB2777), Color(0xFF8B5CF6)),
        listOf(Color(0xFF0EA5E9), Color(0xFF34D399)),
        listOf(Color(0xFFF59E0B), Color(0xFFEF4444)),
        listOf(Color(0xFF6366F1), Color(0xFFEC4899)),
        listOf(Color(0xFF14B8A6), Color(0xFF6366F1)),
    )
}

private val sans = FontFamily.SansSerif

private val typography = Typography(
    displaySmall = TextStyle(fontFamily = sans, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-1).sp),
    headlineMedium = TextStyle(fontFamily = sans, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.6).sp),
    headlineSmall = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = sans, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = sans, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = sans, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.8.sp),
)

/** Nastaliq, bundled at build time from Google Fonts (Noto Nastaliq Urdu, OFL). */
val Nastaliq = FontFamily(androidx.compose.ui.text.font.Font(com.dastaan.bench.R.font.noto_nastaliq_urdu))

/** Urdu text: right-to-left, in Nastaliq like the printed page. */
val UrduText = TextStyle(
    fontFamily = Nastaliq,
    localeList = LocaleList("ur"),
    textDirection = TextDirection.Rtl,
    textAlign = TextAlign.Center,
    fontSize = 24.sp,
    lineHeight = 58.sp,
    color = DS.Text,
)

@Composable
fun DastaanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = DS.Violet,
            onPrimary = Color.White,
            secondary = DS.Cyan,
            background = DS.Bg,
            onBackground = DS.Text,
            surface = DS.Surface,
            onSurface = DS.Text,
            surfaceVariant = DS.Surface2,
            onSurfaceVariant = DS.TextDim,
            outline = DS.StrokeStrong,
            error = DS.Red,
        ),
        typography = typography,
    ) {
        // Screens draw their own backgrounds, so set the default text colour explicitly.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides DS.Text,
            content = content,
        )
    }
}
