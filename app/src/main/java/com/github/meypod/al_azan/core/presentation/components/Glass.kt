package com.github.meypod.al_azan.core.presentation.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The backdrop alone is blurred. Text and icons stay crisp on every API level.
@Composable
internal fun GlassSky(dark: Boolean, phase: Float) {
    val base = if (dark) Color(0xFF091820) else Color(0xFFEDF6F7)
    val teal = if (dark) Color(0xFF105B63) else Color(0xFF83D9CD)
    val blue = if (dark) Color(0xFF323E68) else Color(0xFFB9C9F5)
    val warm = if (dark) Color(0xFF503543) else Color(0xFFF6DCC0)
    Canvas(Modifier.fillMaxSize().background(base).blur(26.dp)) {
        val w = size.width
        val h = size.height
        fun pool(x: Float, y: Float, r: Float, color: Color) {
            val at = Offset(w * x, h * y)
            val radius = w * r
            drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), at, radius), radius, at)
        }
        pool(.06f + phase * .5f, .20f, .91f, teal)
        pool(1.04f - phase * .25f, .45f, .93f, blue)
        pool(.03f, .78f - phase * .14f, .68f, warm)
        pool(.85f, 1.04f, .80f, teal)
    }
}

internal fun glassEdge(dark: Boolean) = BorderStroke(1.dp, Brush.linearGradient(listOf(
    Color.White.copy(alpha = if (dark) .38f else .96f),
    Color.White.copy(alpha = if (dark) .07f else .22f),
    Color.White.copy(alpha = if (dark) .19f else .76f)
)))

internal fun Modifier.glassPanel(radius: Dp, dark: Boolean): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(Brush.verticalGradient(listOf(
        Color.White.copy(alpha = if (dark) .11f else .32f), Color.Transparent
    ))).border(glassEdge(dark), shape)
}

