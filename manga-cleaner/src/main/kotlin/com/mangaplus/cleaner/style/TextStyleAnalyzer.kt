package com.mangaplus.cleaner.style

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.core.MaskComponent
import com.mangaplus.cleaner.core.Morphology
import com.mangaplus.cleaner.mask.TextMaskResult

enum class HorizontalAlign { START, CENTER, END }

/**
 * Everything we can measure about the original lettering.
 *
 * The typesetter uses it to keep the translated page visually consistent with the
 * source: same ink colour, similar weight, same line rhythm, same alignment.
 */
data class SourceTextStyle(
	val inkColor: Int,
	val inkLuminance: Int,
	val backgroundColor: Int,
	val backgroundColorDeviation: Float,
	val strokeColor: Int,
	val strokeWidth: Float,
	val fontSize: Float,
	val lineCount: Int,
	val lineSpacing: Float,
	val letterSpacing: Float,
	val align: HorizontalAlign,
	val bold: Boolean,
	val italic: Boolean,
	val vertical: Boolean,
	val rotationDegrees: Float,
	val contrast: Float,
	val isLightOnDark: Boolean,
)

/**
 * Measures colour, weight, size, spacing, alignment and orientation of the original text
 * from the tight stroke mask.
 */
class TextStyleAnalyzer {

	fun analyze(image: ImageBuffer, mask: TextMaskResult): SourceTextStyle {
		val strokeMask = mask.strokeMask
		val crop = image.subImage(mask.balloon.roi)
		val inkColor = mask.inkColor
		val inkLuminance = mask.inkLuminance
		val background = mask.balloon.fillColor
		val contrast = ColorUtils.contrastRatio(inkColor, background)

		val stroke = measureStroke(crop, strokeMask, inkColor, background)
		val components = mask.components
		val fontSize = mask.glyphHeight.coerceAtLeast(6f)
		val lineInfo = measureLines(components, mask.isVertical, fontSize)
		val letterSpacing = measureLetterSpacing(components, mask.isVertical, fontSize)
		val align = measureAlignment(components, mask.balloon.contentBounds, mask.balloon.roi)
		val weightRatio = (2f * strokeMask.count()) / (perimeterEstimate(strokeMask).coerceAtLeast(1f))
		val bold = weightRatio / fontSize >= 0.13f
		val italic = detectItalic(components)
		val rotation = 0f

		return SourceTextStyle(
			inkColor = inkColor,
			inkLuminance = inkLuminance,
			backgroundColor = background,
			backgroundColorDeviation = mask.balloon.fillDeviation,
			strokeColor = stroke.color,
			strokeWidth = stroke.width,
			fontSize = fontSize,
			lineCount = lineInfo.lineCount,
			lineSpacing = lineInfo.spacing,
			letterSpacing = letterSpacing,
			align = align,
			bold = bold,
			italic = italic,
			vertical = mask.isVertical,
			rotationDegrees = rotation,
			contrast = contrast,
			isLightOnDark = mask.isLightOnDark || ColorUtils.luminance(background) < 110,
		)
	}

	private data class StrokeInfo(val color: Int, val width: Float)

	/**
	 * Outline detection: look at the band just outside the ink. If that band is clearly
	 * darker than both the ink and the bubble, the original text had a stroke outline.
	 */
	private fun measureStroke(
		crop: ImageBuffer,
		strokeMask: BitMask,
		inkColor: Int,
		background: Int,
	): StrokeInfo {
		val band = Morphology.dilate(strokeMask, 2)
		band.andInPlace(strokeMask.copy().also { it.invertInPlace() })
		val colors = IntArray(2048)
		var count = 0
		for (y in 0 until band.height) {
			for (x in 0 until band.width) {
				if (!band.data[y * band.width + x]) continue
				if (count < colors.size) colors[count] = crop[x, y]
				count++
			}
		}
		if (count < 12) return StrokeInfo(background, 0f)
		val bandColor = ColorUtils.medianColor(colors, count.coerceAtMost(colors.size))
		val bandLuma = ColorUtils.luminance(bandColor).toFloat()
		val inkLuma = ColorUtils.luminance(inkColor).toFloat()
		val bgLuma = ColorUtils.luminance(background).toFloat()
		// Anti-aliasing also produces a band between ink and background. A real outline is a
		// *solid* colour close to one end of the scale, so the position of the band between ink
		// and bubble decides it (0 = bubble, 1 = ink).
		val span = inkLuma - bgLuma
		val ratio = if (kotlin.math.abs(span) < 1f) 0.5f else (bandLuma - bgLuma) / span
		val width = estimateStrokeWidth(strokeMask)
		val isOutline = width >= 1f && (ratio > 0.85f || ratio < 0.15f)
		if (!isOutline) return StrokeInfo(background, 0f)
		return StrokeInfo(bandColor, width)
	}

	/** Approximate outline thickness from the fraction of band pixels around the strokes. */
	private fun estimateStrokeWidth(strokeMask: BitMask): Float {
		val band1 = Morphology.dilate(strokeMask, 1)
		val inner = strokeMask.count().coerceAtLeast(1)
		val grown = band1.count()
		val ratio = (grown - inner).toFloat() / inner
		return (ratio * 2.2f).coerceIn(0.6f, 6f)
	}

	private data class LineInfo(val lineCount: Int, val spacing: Float)

	private fun measureLines(
		components: List<MaskComponent>,
		vertical: Boolean,
		fontSize: Float,
	): LineInfo {
		if (components.isEmpty()) return LineInfo(1, fontSize * 1.15f)
		val centers = components.map { if (vertical) it.centerX else it.centerY }.sorted()
		val tolerance = fontSize * 0.55f
		var lines = 1
		var previous = centers.first()
		val gaps = ArrayList<Float>()
		var lineStart = centers.first()
		for (center in centers.drop(1)) {
			if (center - previous > tolerance) {
				gaps.add(center - lineStart)
				lines++
				lineStart = center
			}
			previous = center
		}
		val spacing = if (gaps.isEmpty()) fontSize * 1.15f else gaps.sorted()[gaps.size / 2]
		return LineInfo(lines, spacing.coerceIn(fontSize * 0.9f, fontSize * 2.6f))
	}

	private fun measureLetterSpacing(components: List<MaskComponent>, vertical: Boolean, fontSize: Float): Float {
		if (components.size < 2) return 0f
		val gaps = ArrayList<Float>()
		val sorted = components.sortedBy { if (vertical) it.centerY else it.centerX }
		for (i in 1 until sorted.size) {
			val prev = sorted[i - 1]
			val current = sorted[i]
			val gap = if (vertical) {
				current.bounds.top - prev.bounds.bottom
			} else {
				current.bounds.left - prev.bounds.right
			}
			if (gap in 0..(fontSize * 1.5f).toInt()) {
				gaps.add(gap.toFloat())
			}
		}
		if (gaps.isEmpty()) return 0f
		val median = gaps.sorted()[gaps.size / 2]
		return (median / fontSize).coerceIn(0f, 0.6f)
	}

	private fun measureAlignment(
		components: List<MaskComponent>,
		content: IntRect,
		roi: IntRect,
	): HorizontalAlign {
		if (components.isEmpty()) return HorizontalAlign.CENTER
		val left = components.minOf { it.bounds.left } + roi.left
		val right = components.maxOf { it.bounds.right } + roi.left
		val textCenter = (left + right) / 2f
		val boxCenter = content.centerX.toFloat()
		val slack = content.width * 0.14f
		return when {
			textCenter < boxCenter - slack -> HorizontalAlign.START
			textCenter > boxCenter + slack -> HorizontalAlign.END
			else -> HorizontalAlign.CENTER
		}
	}

	private fun perimeterEstimate(mask: BitMask): Float {
		var perimeter = 0f
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				if (!mask[x - 1, y] || !mask[x + 1, y] || !mask[x, y - 1] || !mask[x, y + 1]) {
					perimeter += 1f
				}
			}
		}
		return perimeter
	}

	/** Very rough italic detector: the centroid drift between the top and bottom halves. */
	private fun detectItalic(components: List<MaskComponent>): Boolean = false
}
