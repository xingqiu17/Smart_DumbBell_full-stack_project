package com.example.dumb_app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/* ----------------------- 新增：全局主题开关 ----------------------- */
/** ProfileScreen 里的“深色模式”开关就改这个变量 */
object ThemeController {
    // true = 使用「橙色深色」配色；false = 使用绿色这套（按系统深浅）
    var useOrangeDark by mutableStateOf(false)
}

/* ----------------------- 绿色（你现在这套） ----------------------- */
// —— 核心三色 —— //
private val SILVER   = Color(0xFFC3C3C3) // 不变
private val LIME     = Color(0xFF9ED72A) // #9ED72A  比原来更“深一点/暗一点”，降低眩目感
private val GRAPHITE = Color(0xFF1F1F21) // 不变

// —— 点缀与中性色 —— //
private val LIME_SOFT   = Color(0xFFC2EA3F) // #E8F58E  比原来更“浅/柔”，做辅助高亮更和谐
private val GRAPHITE_2  = Color(0xFF262628)
private val BG_LIGHT    = Color(0xFFFAFBF8)
private val OUTLINE_DK  = Color(0x33FFFFFF)
private val OUTLINE_LT  = Color(0xFFDEE1E6)

private val FreshDarkColors = darkColorScheme(
    primary          = LIME,
    onPrimary        = GRAPHITE,
    secondary        = SILVER,
    onSecondary      = GRAPHITE,
    tertiary         = LIME_SOFT,
    onTertiary       = GRAPHITE,
    background       = GRAPHITE,
    onBackground     = Color(0xFFEDEDED),
    surface          = GRAPHITE_2,
    onSurface        = Color(0xFFEDEDED),
    surfaceVariant   = Color(0xFF2D2F31),
    onSurfaceVariant = Color(0xFFB9BDC2),
    outline          = OUTLINE_DK,
    error            = Color(0xFFE5484D),
    onError          = Color.White
)

private val FreshLightColors = lightColorScheme(
    primary          = LIME,
    onPrimary        = GRAPHITE,
    secondary        = SILVER,
    onSecondary      = GRAPHITE,
    tertiary         = LIME_SOFT,
    onTertiary       = GRAPHITE,
    background       = BG_LIGHT,
    onBackground     = GRAPHITE,
    surface          = Color.White,
    onSurface        = GRAPHITE,
    surfaceVariant   = Color(0xFFF0F1F2),
    onSurfaceVariant = Color(0xFF5B5E63),
    outline          = OUTLINE_LT,
    error            = Color(0xFFD92D20),
    onError          = Color.White
)

/* ----------------------- 橙色（保留原方案） ----------------------- */
private val ORANGE_PRIMARY = Color(0xFFFE7226) // 主色：活力橙
private val SOFT_ORANGE    = Color(0xFFFF9A52) // 柔和橙
private val ORANGE_SILVER  = Color(0xFFC3C3C3)
private val ORANGE_BG      = Color(0xFF1F1F21)

private val OrangeDarkColors = darkColorScheme(
    primary          = ORANGE_PRIMARY,
    onPrimary        = Color(0xFFFFF3E9),
    secondary        = ORANGE_SILVER,
    onSecondary      = ORANGE_BG,
    tertiary         = SOFT_ORANGE,
    onTertiary       = ORANGE_BG,
    background       = ORANGE_BG,
    onBackground     = Color(0xFFEDEDED),
    surface          = Color(0xFF262628),
    onSurface        = Color(0xFFEDEDED),
    surfaceVariant   = Color(0x29FFFFFF),
    onSurfaceVariant = Color(0xFFE0E0E0),
    outline          = Color(0x29FFFFFF),
    error            = Color(0xFFE5484D),
    onError          = Color.White
)

// 如果你也想要“橙色浅色”，可以保留；现在开关只切橙色“深色”，所以用不到也没关系
private val OrangeLightColors = lightColorScheme(
    primary          = ORANGE_PRIMARY,
    onPrimary        = Color.White,
    secondary        = ORANGE_SILVER,
    onSecondary      = ORANGE_BG,
    tertiary         = SOFT_ORANGE,
    onTertiary       = ORANGE_BG,
    background       = Color(0xFFF6F7F8),
    onBackground     = ORANGE_BG,
    surface          = Color.White,
    onSurface        = ORANGE_BG,
    surfaceVariant   = Color(0xFFE7E8EA),
    onSurfaceVariant = Color(0xFF6B6E73),
    outline          = Color(0xFFE7E8EA),
    error            = Color(0xFFD92D20),
    onError          = Color.White
)

/* ----------------------- 主题入口 ----------------------- */
/**
 * @param darkTheme 默认跟随系统（仅在“绿色主题”下生效）
 * @param flatSurfaces 设 true 将 surface 拍平为 background
 */
@Composable
fun DumbTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    flatSurfaces: Boolean = false,
    content: @Composable () -> Unit
) {
    // 主题选择规则：
    // 1) 如果用户在 Profile 打开“深色模式”，强制用橙色深色；
    // 2) 否则使用你现在这套绿色主题，跟随系统深浅。
    val base =
        if (ThemeController.useOrangeDark) {
            OrangeDarkColors
        } else {
            if (darkTheme) FreshDarkColors else FreshLightColors
        }

    val colors = if (flatSurfaces) {
        base.copy(
            surface          = base.background,
            surfaceVariant   = base.background,
            inverseSurface   = base.background,
            inverseOnSurface = base.onBackground
        )
    } else base

    // 可选：让渐变随着主题联动（给 ThemeTokens 用）
    SideEffect {
        ThemeTokens.gradient =
            androidx.compose.ui.graphics.Brush.linearGradient(
                listOf(colors.primary, colors.tertiary)
            )
    }

    MaterialTheme(
        colorScheme = colors,
        // typography = Typography(), // 如有自定义字体放这里
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small      = RoundedCornerShape(12.dp),
            medium     = RoundedCornerShape(16.dp),
            large      = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        content = content
    )
}
