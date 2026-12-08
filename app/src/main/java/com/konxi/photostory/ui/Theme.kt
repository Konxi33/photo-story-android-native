package com.konxi.photostory.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 视觉基调照抄手机版 tokens.css：纸白底、墨黑字、铜色点缀。
 * 不引入自定义字体 —— 中文自定义字体动辄 5 MB，而这个 App 的体量
 * 还不值得为了字形付出这个代价；用系统字体 + 精确的字重与行高即可。
 */

object Palette {
    val paper = Color(0xFFFBF9F5)
    val paperSunken = Color(0xFFF2EFE8)
    val surface = Color(0xFFFFFFFF)
    val surface2 = Color(0xFFF7F4ED)
    val ink = Color(0xFF1A1712)
    val ink2 = Color(0xFF4D463C)
    val ink3 = Color(0xFF837A6D)
    val line = Color(0xFFE6DFD2)
    val lineStrong = Color(0xFFD6CCB9)
    val copper = Color(0xFFB25C34)
    val copperInk = Color(0xFF8D4526)
    val copperSoft = Color(0xFFF6E8DF)
    val cool = Color(0xFF2F5875)
    val good = Color(0xFF2F7D5A)
    val warn = Color(0xFFB07D20)
    val bad = Color(0xFFB3402F)

    // 深色：不是把浅色反转，而是重新压暗，保持同一套语义
    val dPaper = Color(0xFF121114)
    val dPaperSunken = Color(0xFF0C0B0E)
    val dSurface = Color(0xFF1B191E)
    val dSurface2 = Color(0xFF232028)
    val dInk = Color(0xFFF3EFE7)
    val dInk2 = Color(0xFFBDB6AA)
    val dInk3 = Color(0xFF8B8479)
    val dLine = Color(0xFF302C35)
    val dLineStrong = Color(0xFF443F4C)
    val dCopper = Color(0xFFD9865C)
    val dCopperInk = Color(0xFFECAA86)
    val dCopperSoft = Color(0xFF3A2620)
}

/** 一套随深浅色切换的语义色，避免每个界面都写 if (dark) */
data class AppColors(
    val paper: Color,
    val paperSunken: Color,
    val surface: Color,
    val surface2: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val line: Color,
    val lineStrong: Color,
    val copper: Color,
    val copperInk: Color,
    val copperSoft: Color,
    val cool: Color,
    val good: Color,
    val warn: Color,
    val bad: Color,
    val isDark: Boolean,
)

val LightColors = AppColors(
    paper = Palette.paper,
    paperSunken = Palette.paperSunken,
    surface = Palette.surface,
    surface2 = Palette.surface2,
    ink = Palette.ink,
    ink2 = Palette.ink2,
    ink3 = Palette.ink3,
    line = Palette.line,
    lineStrong = Palette.lineStrong,
    copper = Palette.copper,
    copperInk = Palette.copperInk,
    copperSoft = Palette.copperSoft,
    cool = Palette.cool,
    good = Palette.good,
    warn = Palette.warn,
    bad = Palette.bad,
    isDark = false,
)

val DarkColors = AppColors(
    paper = Palette.dPaper,
    paperSunken = Palette.dPaperSunken,
    surface = Palette.dSurface,
    surface2 = Palette.dSurface2,
    ink = Palette.dInk,
    ink2 = Palette.dInk2,
    ink3 = Palette.dInk3,
    line = Palette.dLine,
    lineStrong = Palette.dLineStrong,
    copper = Palette.dCopper,
    copperInk = Palette.dCopperInk,
    copperSoft = Palette.dCopperSoft,
    cool = Color(0xFF7FA8C4),
    good = Color(0xFF6FBF95),
    warn = Color(0xFFD9A64A),
    bad = Color(0xFFE07A66),
    isDark = true,
)

val LocalAppColors = staticCompositionLocalOf { LightColors }

/** 字号档位：0=标准 1=110% 2=120% 3=135%，和 web 版四档对齐 */
fun typeScale(step: Int): Float = when (step) {
    1 -> 1.10f
    2 -> 1.20f
    3 -> 1.35f
    else -> 1f
}

fun appTypography(step: Int): Typography {
    val k = typeScale(step)
    fun t(size: Float, weight: FontWeight = FontWeight.Normal, lineHeight: Float = size * 1.45f) =
        TextStyle(
            fontSize = (size * k).sp,
            lineHeight = (lineHeight * k).sp,
            fontWeight = weight,
            letterSpacing = 0.sp,
        )
    return Typography(
        displaySmall = t(30f, FontWeight.SemiBold, 38f),
        headlineMedium = t(24f, FontWeight.SemiBold, 32f),
        headlineSmall = t(20f, FontWeight.SemiBold, 28f),
        titleLarge = t(17f, FontWeight.SemiBold, 24f),
        titleMedium = t(15f, FontWeight.Medium, 22f),
        titleSmall = t(13.5f, FontWeight.Medium, 20f),
        bodyLarge = t(15f, FontWeight.Normal, 23f),
        bodyMedium = t(13.5f, FontWeight.Normal, 21f),
        bodySmall = t(12f, FontWeight.Normal, 18f),
        labelLarge = t(13.5f, FontWeight.Medium, 18f),
        labelMedium = t(12f, FontWeight.Medium, 16f),
        labelSmall = t(11f, FontWeight.Medium, 15f),
    )
}

@Composable
fun PhotoStoryTheme(step: Int, dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.copper,
            onPrimary = Color.White,
            background = c.paper,
            onBackground = c.ink,
            surface = c.surface,
            onSurface = c.ink,
            surfaceVariant = c.surface2,
            onSurfaceVariant = c.ink2,
            outline = c.lineStrong,
            error = c.bad,
        )
    } else {
        lightColorScheme(
            primary = c.copper,
            onPrimary = Color.White,
            background = c.paper,
            onBackground = c.ink,
            surface = c.surface,
            onSurface = c.ink,
            surfaceVariant = c.surface2,
            onSurfaceVariant = c.ink2,
            outline = c.lineStrong,
            error = c.bad,
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalAppColors provides c) {
        MaterialTheme(colorScheme = scheme, typography = appTypography(step)) {
            content()
        }
    }
}

/** 常用尺寸，和 web 版 tokens 对齐 */
object Dim {
    val gap1 = 4.dp
    val gap2 = 8.dp
    val gap3 = 12.dp
    val gap4 = 16.dp
    val gap5 = 20.dp
    val gap6 = 24.dp
    val rSm = 10.dp
    val rMd = 14.dp
    val rLg = 20.dp
    val tabBarHeight = 56.dp
}
