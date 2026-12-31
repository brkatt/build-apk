package com.mangaplus.cleaner.typeset

import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.detect.Balloon
import com.mangaplus.cleaner.style.HorizontalAlign
import com.mangaplus.cleaner.style.SourceTextStyle
import kotlin.math.max
import kotlin.math.min

/**
 * Abstract text measurement so the layout math stays platform independent (and testable
 * on the JVM). The Android adapter implements it with `StaticLayout`, which brings real
 * HarfBuzz shaping for Arabic.
 */
interface TextMeasurer {

	data class Request(
		val text: String,
		val maxWidth: Int,
		val maxHeight: Int,
		val lineSpacingMultiplier: Float,
		val letterSpacingEm: Float,
		val bold: Boolean,
		val isRtl: Boolean,
		val vertical: Boolean,
	)

	data class Measured(
		val width: Int,
		val height: Int,
		val lineCount: Int,
	)

	fun measure(request: Request, fontSize: Float): Measured
}

/**
 * Final drawing instructions for one translated balloon.
 */
data class FontSpec(
	val text: String,
	val fontSize: Float,
	val lineSpacingMultiplier: Float,
	val letterSpacingEm: Float,
	val strokeWidth: Float,
	val color: Int,
	val strokeColor: Int,
	val bold: Boolean,
	val isRtl: Boolean,
	val align: HorizontalAlign,
	val vertical: Boolean,
	val box: IntRect,
	val measuredWidth: Int,
	val measuredHeight: Int,
	val lineCount: Int,
)

data class TypesetOptions(
	val minFontSize: Float = 7f,
	val maxFontSize: Float = 96f,
	val keepSourceStyle: Boolean = true,
	val fontScale: Float = 1f,
	val colorOverride: Int? = null,
	val strokeOverride: Float? = null,
	val maxLines: Int = 8,
	val minContrast: Float = 3f,
	val allowVertical: Boolean = true,
)

/**
 * Fits the translated text into the cleaned balloon area.
 *
 * Binary search on the font size (7 steps) against the real measurer, keeping the
 * original line rhythm, alignment and outline, then verifies the contrast between the
 * chosen ink and the reconstructed background.
 */
class Typesetter {

	fun plan(
		text: String,
		balloon: Balloon,
		style: SourceTextStyle,
		measurer: TextMeasurer,
		options: TypesetOptions = TypesetOptions(),
	): FontSpec? {
		val normalized = normalize(text)
		if (normalized.isEmpty()) return null
		val box = balloon.contentBounds
		if (box.isEmpty) return null

		val isRtl = isRtlText(normalized)
		val vertical = options.allowVertical && style.vertical && !isRtl && isVerticalScript(normalized.first())
		val bold = if (options.keepSourceStyle) style.bold else true
		val lineSpacing = if (options.keepSourceStyle) (style.lineSpacing / style.fontSize).coerceIn(0.95f, 1.9f) else 1.15f
		val letterSpacing = if (options.keepSourceStyle) (style.letterSpacing * 0.6f).coerceIn(0f, 0.25f) else 0f

		val horizontalPadding = max(2, (box.shortestSide * 0.05f).toInt())
		val maxWidth = (box.width - horizontalPadding * 2).coerceAtLeast(8)
		val maxHeight = (box.height - horizontalPadding * 2).coerceAtLeast(8)

		val request = TextMeasurer.Request(
			text = normalized,
			maxWidth = maxWidth,
			maxHeight = maxHeight,
			lineSpacingMultiplier = lineSpacing,
			letterSpacingEm = letterSpacing,
			bold = bold,
			isRtl = isRtl,
			vertical = vertical,
		)

		val maxSize = min(options.maxFontSize, maxHeight.toFloat() * if (vertical) 1.1f else 0.92f) * options.fontScale
		val minSize = max(options.minFontSize, options.minFontSize * options.fontScale)

		// Monotone fit → binary search for the largest size that still fits the bubble.
		var lo = minSize
		var hi = maxSize
		var chosenSize = minSize
		var chosenMeasured = measurer.measure(request, minSize)
		// A small overshoot is allowed: a readable font beats a technically perfect fit.
		val tolerance = 1.05f
		val fits = { measured: TextMeasurer.Measured ->
			measured.width <= maxWidth * tolerance && measured.height <= maxHeight * tolerance &&
				measured.lineCount <= options.maxLines
		}
		repeat(BINARY_STEPS) {
			val mid = (lo + hi) / 2f
			val measured = measurer.measure(request, mid)
			if (fits(measured)) {
				chosenSize = mid
				chosenMeasured = measured
				lo = mid
			} else {
				hi = mid
			}
		}

		val inkColor = resolveInkColor(style, balloon, options)
		val stroke = resolveStroke(style, inkColor, balloon, chosenSize, options)

		return FontSpec(
			text = normalized,
			fontSize = chosenSize,
			lineSpacingMultiplier = lineSpacing,
			letterSpacingEm = letterSpacing,
			strokeWidth = stroke.width,
			color = inkColor,
			strokeColor = stroke.color,
			bold = bold,
			isRtl = isRtl,
			align = if (options.keepSourceStyle) style.align else HorizontalAlign.CENTER,
			vertical = vertical,
			box = IntRect(
				box.centerX - maxWidth / 2,
				box.centerY - maxHeight / 2,
				box.centerX + maxWidth / 2,
				box.centerY + maxHeight / 2,
			),
			measuredWidth = chosenMeasured.width,
			measuredHeight = chosenMeasured.height,
			lineCount = chosenMeasured.lineCount,
		)
	}

	private data class StrokeSpec(val color: Int, val width: Float)

	private fun resolveInkColor(style: SourceTextStyle, balloon: Balloon, options: TypesetOptions): Int {
		options.colorOverride?.let { return it }
		if (!options.keepSourceStyle) {
			return if (ColorUtils.luminance(balloon.fillColor) < 128) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
		}
		val contrast = ColorUtils.contrastRatio(style.inkColor, balloon.fillColor)
		if (contrast >= options.minContrast) return style.inkColor
		// Keep the original hue but push it towards the readable end of the scale.
		val inkIsDark = ColorUtils.luminance(style.inkColor) < ColorUtils.luminance(balloon.fillColor)
		return if (inkIsDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
	}

	private fun resolveStroke(
		style: SourceTextStyle,
		inkColor: Int,
		balloon: Balloon,
		fontSize: Float,
		options: TypesetOptions,
	): StrokeSpec {
		options.strokeOverride?.let { return StrokeSpec(style.strokeColor, it) }
		val scale = if (style.fontSize > 1f) fontSize / style.fontSize else 1f
		if (options.keepSourceStyle && style.strokeWidth > 0.2f) {
			return StrokeSpec(style.strokeColor, (style.strokeWidth * scale).coerceIn(0.5f, fontSize * 0.16f))
		}
		// Flat colour bubble: no outline needed. Complex background: a halo keeps the text readable.
		val needsHalo = balloon.type == com.mangaplus.cleaner.detect.BalloonType.COMPLEX ||
			balloon.type == com.mangaplus.cleaner.detect.BalloonType.GRADIENT ||
			ColorUtils.contrastRatio(inkColor, balloon.fillColor) < options.minContrast
		return if (needsHalo) {
			val haloColor = if (ColorUtils.luminance(inkColor) < 128) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
			StrokeSpec(haloColor, (fontSize * 0.11f).coerceIn(1f, 6f))
		} else {
			StrokeSpec(balloon.fillColor, 0f)
		}
	}

	private fun normalize(text: String): String = text
		.replace('\u00A0', ' ')
		.replace(Regex("[ \\t]+"), " ")
		.trim()

	fun isRtlText(text: String): Boolean {
		var rtl = 0
		var ltr = 0
		for (char in text) {
			val direction = Character.getDirectionality(char)
			when (direction) {
				Character.DIRECTIONALITY_RIGHT_TO_LEFT,
				Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
				Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING,
				Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE,
				-> rtl++
				Character.DIRECTIONALITY_LEFT_TO_RIGHT,
				Character.DIRECTIONALITY_LEFT_TO_RIGHT_EMBEDDING,
				Character.DIRECTIONALITY_LEFT_TO_RIGHT_OVERRIDE,
				-> ltr++
			}
		}
		return rtl > ltr
	}

	private fun isVerticalScript(first: Char): Boolean {
		val block = Character.UnicodeBlock.of(first) ?: return false
		return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
			block == Character.UnicodeBlock.HIRAGANA ||
			block == Character.UnicodeBlock.KATAKANA ||
			block == Character.UnicodeBlock.HANGUL_SYLLABLES
	}

	private companion object {
		const val BINARY_STEPS = 7
	}
}
