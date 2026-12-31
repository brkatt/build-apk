package com.mangaplus.app.main.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * The app's "full blur" glass surface.
 *
 * Owns one shared [HazeStyle] so every frosted surface - the floating nav pill, the continue
 * button and the search bar - blurs by the same radius with the same tint, instead of each call
 * site inventing its own numbers and drifting apart.
 *
 * The radius is deliberately high (the "full blur" look): at 40dp the content behind reads as a
 * soft wash of colour rather than recognisable pixels, which is what lets the bar sit over manga
 * covers without their artwork fighting the icons on top of it.
 */
@Composable
fun rememberFullBlurStyle(): HazeStyle {
	return remember {
		HazeStyle(
			backgroundColor = Color.Transparent,
			tint = HazeTint(Color.White.copy(alpha = 0.08f)),
			blurRadius = BlurRadius,
			noiseFactor = 0.12f,
		)
	}
}

/**
 * Applies the shared frosted style to the surface. Haze 1.x only blurs Compose content registered
 * as a source; when none is available it draws the configured tint fallback.
 */
fun Modifier.fullBlur(
	state: HazeState,
	style: HazeStyle,
): Modifier = hazeEffect(state = state, style = style) {
	blurEnabled = true
}

/** Creates the state that a source and one or more blur surfaces share. */
@Composable
fun rememberFullBlurState(): HazeState = remember { HazeState() }

private val BlurRadius = 40.dp
