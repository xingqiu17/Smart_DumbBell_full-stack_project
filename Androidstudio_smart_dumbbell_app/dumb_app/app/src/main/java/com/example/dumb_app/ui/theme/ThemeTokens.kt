package com.example.dumb_app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * 品牌渐变：
 * 具体颜色会在 DumbTheme 中根据当前主题动态覆盖到 primary/tertiary。
 */
object ThemeTokens {
    // 会被 DumbTheme 中的 SideEffect 按当前主题重设
    var gradient: Brush = Brush.linearGradient(
        listOf(
            Color(0xFFBDF830), // 初始：绿
            Color(0xFFD6FF66)
        )
    )
}
