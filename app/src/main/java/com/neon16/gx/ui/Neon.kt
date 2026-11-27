package com.neon16.gx.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

val NeonBackground = Color(0xFF070914)
val NeonSurface = Color(0xFF0E1224)
val NeonPurple = Color(0xFFE040FB)
val NeonCyan = Color(0xFF00E5FF)
val NeonGreen = Color(0xFF39FF14)
val NeonOrange = Color(0xFFFF9100)
val NeonPink = Color(0xFFFF2E93)
val NeonYellow = Color(0xFFFFD700)
val NeonPalette = listOf(NeonPurple, NeonCyan, NeonGreen, NeonOrange, NeonYellow, NeonCyan, NeonPink, NeonPurple)

@Composable
fun NeonTheme(accent: Color, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accent,
            secondary = NeonCyan,
            background = NeonBackground,
            surface = NeonSurface,
            surfaceVariant = Color(0xFF151A30),
            onPrimary = Color.Black,
        )
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}

/** Glowing rounded panel used for dashboard tiles, list cards and dialogs. */
fun Modifier.neonPanel(color: Color, radius: Dp = 18.dp, glow: Boolean = true, selected: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .then(if (glow) Modifier.shadow(if (selected) 18.dp else 10.dp, shape, ambientColor = color, spotColor = color) else Modifier)
        .background(Brush.verticalGradient(listOf(color.copy(alpha = if (selected) .35f else .18f), NeonSurface)), shape)
        .border(2.dp, Brush.linearGradient(listOf(color, color.copy(alpha = .3f), color)), shape)
}

@Composable
fun NeonBox(
    color: Color,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .neonPanel(color, selected = selected)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(12.dp),
        content = content,
    )
}
