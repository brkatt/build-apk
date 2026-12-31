package com.mangaplus.app.main.ui.nav

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Animated Liquid Glass background layer displaying shifting luminous light spheres
 * behind translucent frosted panels.
 */
@Composable
fun LiquidGlassBackground(
	modifier: Modifier = Modifier,
	content: @Composable () -> Unit,
) {
	val infiniteTransition = rememberInfiniteTransition(label = "glassAtmosphere")
	val offsetX by infiniteTransition.animateFloat(
		initialValue = -100f,
		targetValue = 100f,
		animationSpec = infiniteRepeatable(
			animation = tween(8000, easing = LinearEasing),
			repeatMode = RepeatMode.Reverse,
		),
		label = "glowX",
	)

	val primaryColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
	val secondaryColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)
	val surfaceColor = MaterialTheme.colorScheme.surface

	val ambientBrush = Brush.radialGradient(
		colors = listOf(primaryColor, secondaryColor, surfaceColor),
		radius = 1200f + offsetX,
	)

	Box(
		modifier = modifier
			.fillMaxSize()
			.background(ambientBrush),
	) {
		content()
	}
}

/**
 * Applies a specular glass border highlight with customizable width and rounded corners.
 */
fun Modifier.glassBorder(
	borderWidth: Dp = 1.5.dp,
	shape: Shape = RoundedCornerShape(24.dp),
	primaryTint: Color = Color.White.copy(alpha = 0.45f),
	accentTint: Color = Color(0x887C4DFF),
): Modifier = this.border(
	width = borderWidth,
	brush = Brush.horizontalGradient(
		colors = listOf(primaryTint, accentTint, primaryTint),
	),
	shape = shape,
)
