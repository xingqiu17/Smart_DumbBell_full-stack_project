package com.example.dumb_app.ui.common

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dumb_app.ui.theme.ThemeTokens
import kotlin.math.min
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

// === 渐变 ===
val NeonGradient: Brush
    get() = ThemeTokens.gradient

// === “玻璃拟态”边框 ===
@Composable
fun Modifier.neonBorder(
    radius: Int = 16,
    alpha: Float = 0.06f // 更淡的描边
): Modifier {
    val base = MaterialTheme.colorScheme.onBackground
    val borderBrush = Brush.linearGradient(
        listOf(
            base.copy(alpha = alpha),
            base.copy(alpha = alpha * 0.6f)
        )
    )
    return this.border(
        width = 0.75.dp, // 更细
        brush = borderBrush,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(radius.dp)
    )
}


// === “玻璃拟态”背景（兼容安全版：不使用系统模糊） ===
fun Modifier.glass(
    backgroundAlpha: Float = 0.12f,
    radius: Int = 16
): Modifier = this.background(
    color = Color.White.copy(alpha = backgroundAlpha),
    shape = androidx.compose.foundation.shape.RoundedCornerShape(radius.dp)
)

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit
) {
    Box(modifier.glass().neonBorder().padding(padding)) { content() }
}

// === 霓虹主按钮 ===
@Composable
fun NeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
        contentPadding = PaddingValues()
    ) {
        Box(
            Modifier
                .background(NeonGradient, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                color = MaterialTheme.colorScheme.onPrimary, // ← 改这里
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}


// === 柔和粒子背景（超低存在感） ===
@Composable
fun ParticleBackground(modifier: Modifier = Modifier, count: Int = 40) {
    val infinite = rememberInfiniteTransition(label = "bg")
    val t by infinite.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(60000, easing = LinearEasing)),
        label = "timeline"
    )
    Canvas(modifier) {
        val w = size.width; val h = size.height
        for (i in 0 until count) {
            val x = (w * ((i * 0.17f + t) % 1f))
            val y = (h * ((i * 0.13f + 1f - t) % 1f))
            drawCircle(
                color = Color.White.copy(alpha = 0.08f),
                radius = (6 + (i % 7) * 2).toFloat(),
                center = androidx.compose.ui.geometry.Offset(x, y)
            )
        }
    }
}

// === 小标题 ===
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onBackground
    )
}

// === 圆环进度（首页 Hero） ===
@Composable
fun RingProgress(
    progress: Float, // 0..1
    modifier: Modifier = Modifier,
    trackAlpha: Float = 0.24f,
    startAngle: Float = -90f,
    strokeWidth: Dp = 26.dp // ← 新增：默认就比较厚
) {
    val onBg = MaterialTheme.colorScheme.onBackground
    val brush = NeonGradient
    val strokePx = with(LocalDensity.current) { strokeWidth.toPx() }

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            // 背环
            drawArc(
                color = onBg.copy(alpha = trackAlpha),
                startAngle = startAngle, sweepAngle = 360f, useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round), size = size
            )
            // 前景
            drawArc(
                brush = brush,
                startAngle = startAngle, sweepAngle = 360f * progress, useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round), size = size
            )
        }
    }
}


// === 性能标签颜色（1/2/3/其它） ===
@Composable
fun PerfTag(perf: Int?, modifier: Modifier = Modifier) {
    val color = when (perf) {
        1 -> Color(0xFF22C55E)
        2 -> Color(0xFFF59E0B)
        3 -> Color(0xFFEF4444)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    }
    Box(
        modifier
            .neonBorder(12)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text = perf?.let { "表现 $it" } ?: "未评", color = color, style = MaterialTheme.typography.labelLarge)
    }
}
