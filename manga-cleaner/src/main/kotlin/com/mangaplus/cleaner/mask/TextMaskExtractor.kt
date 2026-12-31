package com.mangaplus.cleaner.mask

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ConnectedComponents
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.core.LocalStats
import com.mangaplus.cleaner.core.MaskComponent
import com.mangaplus.cleaner.core.Morphology
import com.mangaplus.cleaner.detect.Balloon
import com.mangaplus.cleaner.detect.TextBlockInput

/**
 * Result of the letter-stroke extraction for one text block.
 *
 * [strokeMask] is the tight mask: exactly the glyph ink, used for style analysis.
 * [cleanedMask] is [strokeMask] grown by a few pixels: it covers anti-aliasing and
 * the thin halo around the letters. **That** is the area handed to the inpainter -
 * never a full rectangle.
 */
data class TextMaskResult(
	val block: TextBlockInput,
	val balloon: Balloon,
	val strokeMask: BitMask,
	val cleanedMask: BitMask,
	/** Image-space rectangle covered by [strokeMask] / [cleanedMask]. */
	val workRect: IntRect,
	val bounds: IntRect,
	val inkColor: Int,
	val inkLuminance: Int,
	val glyphHeight: Float,
	val glyphWidth: Float,
	val components: List<MaskComponent>,
	val isLightOnDark: Boolean,
	val isVertical: Boolean,
	val isSfx: Boolean,
)

/**
 * Extracts glyph-level masks with an adaptive (Sauvola-like) threshold.
 *
 * Steps:
 * 1. estimate ink polarity (dark-on-light or light-on-dark) from the balloon,
 * 2. adaptive threshold with local mean/variance so uneven scans and gradients work,
 * 3. drop specks and anything touching the balloon outline (keeps the bubble border),
 * 4. grow the surviving strokes by a size-relative dilation to swallow anti-aliasing.
 */
class TextMaskExtractor(
	private val params: Params = Params(),
) {

	data class Params(
		val k: Float = 0.42f,
		val minDynamicRange: Float = 9f,
		val minComponentAreaRatio: Float = 0.004f,
		val minComponentArea: Int = 6,
		val closeRadius: Int = 1,
		val extraPad: Int = 2,
		val maxDilation: Int = 14,
	)

	fun extract(image: ImageBuffer, block: TextBlockInput, balloon: Balloon): TextMaskResult? {
		val workRect = block.rect
			.inflate(params.extraPad)
			.intersect(image.bounds)
			.intersect(balloon.roi)
		if (workRect.isEmpty) return null

		val crop = image.subImage(workRect)
		val stats = LocalStats.of(crop)
		val glyphHeightEstimate = estimateGlyphHeight(block)
		val window = oddAtLeast((glyphHeightEstimate * 0.85f).toInt(), 7)

		val lightOnDark = balloon.type == com.mangaplus.cleaner.detect.BalloonType.DARK ||
			(balloon.type == com.mangaplus.cleaner.detect.BalloonType.COMPLEX && balloon.fillLuminance < 110)

		val raw = BitMask(crop.width, crop.height)
		val textRect = block.rect
			.intersect(workRect)
			.let { IntRect(it.left - workRect.left, it.top - workRect.top, it.right - workRect.left, it.bottom - workRect.top) }

		for (y in 0 until crop.height) {
			for (x in 0 until crop.width) {
				val inTextArea = textRect.inflate(2).contains(x, y)
				if (!inTextArea) continue
				val value = ColorUtils.luminance(crop[x, y]).toFloat()
				val mean = stats.meanAt(x, y, window)
				val std = stats.stdAt(x, y, window)
				val threshold = mean + params.k * maxOf(std, params.minDynamicRange)
				val isInk = if (lightOnDark) value > threshold else value < (mean - params.k * maxOf(std, params.minDynamicRange))
				if (isInk) {
					raw.data[y * crop.width + x] = true
				}
			}
		}

		if (raw.isEmpty()) return null

		val closed = Morphology.close(raw, params.closeRadius)
		val minArea = maxOf(params.minComponentArea, (closed.count() * params.minComponentAreaRatio).toInt())
		val filtered = ConnectedComponents.filter(closed, minArea = minArea) { component ->
			!touchesBorder(component.bounds, crop.width, crop.height) &&
				component.bounds.height >= maxOf(3, (glyphHeightEstimate * 0.18f).toInt()) &&
				component.fillRatio >= 0.08f
		}

		if (filtered.isEmpty()) return null

		val components = ConnectedComponents.label(filtered).components
		if (components.isEmpty()) return null

		// Ink sweep: components can be dropped by the filters above (very thin bars, isolated
		// dots), which leaves letter fragments behind. Everything clearly darker (or lighter,
		// on dark bubbles) than the balloon fill inside the text area is ink for sure.
		val fillLuminance = balloon.fillLuminance
		val tolerance = maxOf(45, (balloon.fillDeviation * 3f).toInt())
		val inkSweep = BitMask(crop.width, crop.height)
		// Only for bubbles with a known flat fill: on artwork a global threshold would eat the
		// drawing instead of the letters.
		// A flat fill (small deviation) can be thresholded safely even when the balloon is typed
		// as complex; real artwork has too much local variance and is skipped.
		val sweepEnabled = balloon.fillDeviation <= 18f || balloon.type == com.mangaplus.cleaner.detect.BalloonType.WHITE ||
			balloon.type == com.mangaplus.cleaner.detect.BalloonType.DARK ||
			balloon.type == com.mangaplus.cleaner.detect.BalloonType.TRANSPARENT
		val interiorLocal = balloon.interiorBounds
			.intersect(workRect)
			.let { IntRect(it.left - workRect.left, it.top - workRect.top, it.right - workRect.left, it.bottom - workRect.top) }
		val sweepArea = if (sweepEnabled) {
			textRect.inflate(1).intersect(interiorLocal).intersect(IntRect(0, 0, crop.width, crop.height))
		} else {
			IntRect.EMPTY
		}
		for (y in sweepArea.top until sweepArea.bottom) {
			for (x in sweepArea.left until sweepArea.right) {
				val value = ColorUtils.luminance(crop[x, y])
				val isInk = if (lightOnDark) {
					value > fillLuminance + tolerance
				} else {
					value < fillLuminance - tolerance
				}
				if (isInk) {
					inkSweep.data[y * crop.width + x] = true
				}
			}
		}
		val combined = if (inkSweep.isEmpty()) filtered else filtered.copy().apply { orInPlace(inkSweep) }

		val dilation = (glyphHeightEstimate / 12f).toInt().coerceIn(2, params.maxDilation)
		var cleaned = Morphology.dilate(combined, dilation)

		// Never eat the balloon outline: keep everything inside the interior, minus a guard band.
		val interior = balloon.interiorMask
		if (interior != null && !interior.isEmpty()) {
			val interiorLocal = interiorLocalMask(interior, workRect, balloon.roi)
			cleaned.andInPlace(interiorLocal)
			if (cleaned.isEmpty()) {
				cleaned = Morphology.dilate(combined, 1)
				cleaned.andInPlace(interiorLocal)
			}
		}

		val cleanedBounds = cleaned.contentBounds() ?: return null
		val colors = IntArray(filtered.count().coerceAtLeast(1))
		var colorCount = 0
		var lumaSum = 0L
		for (y in 0 until filtered.height) {
			for (x in 0 until filtered.width) {
				if (!filtered.data[y * filtered.width + x]) continue
				val color = crop[x, y]
				if (colorCount < colors.size) colors[colorCount++] = color
				lumaSum += ColorUtils.luminance(color)
			}
		}
		val inkColor = ColorUtils.medianColor(colors, colorCount.coerceAtLeast(1))
		val inkLuminance = if (colorCount == 0) 0 else (lumaSum / colorCount).toInt()

		val medianHeight = components.map { it.bounds.height }.sorted().let { it[it.size / 2] }.toFloat()
		val medianWidth = components.map { it.bounds.width }.sorted().let { it[it.size / 2] }.toFloat()
		val isVertical = detectVertical(components, block)

		return TextMaskResult(
			block = block,
			balloon = balloon,
			strokeMask = filtered,
			cleanedMask = cleaned,
			workRect = workRect,
			bounds = IntRect(
				cleanedBounds.left + workRect.left,
				cleanedBounds.top + workRect.top,
				cleanedBounds.right + workRect.left,
				cleanedBounds.bottom + workRect.top,
			),
			inkColor = inkColor,
			inkLuminance = inkLuminance,
			glyphHeight = if (isVertical) medianWidth else medianHeight,
			glyphWidth = if (isVertical) medianHeight else medianWidth,
			components = components,
			isLightOnDark = lightOnDark,
			isVertical = isVertical,
			isSfx = classifySfx(block, balloon, components.size, glyphHeightEstimate),
		)
	}

	private fun interiorLocalMask(interior: BitMask, workRect: IntRect, roi: IntRect): BitMask {
		val local = BitMask(workRect.width, workRect.height)
		for (y in 0 until local.height) {
			for (x in 0 until local.width) {
				val imageX = workRect.left + x - roi.left
				val imageY = workRect.top + y - roi.top
				if (interior[imageX, imageY]) {
					local.data[y * local.width + x] = true
				}
			}
		}
		return local
	}

	private fun touchesBorder(bounds: IntRect, width: Int, height: Int): Boolean =
		bounds.left <= 0 || bounds.top <= 0 || bounds.right >= width - 1 || bounds.bottom >= height - 1

	private fun estimateGlyphHeight(block: TextBlockInput): Float {
		val lines = block.lineCount.coerceAtLeast(1)
		val raw = block.rect.height.toFloat() / lines
		return raw.coerceIn(6f, 160f)
	}

	private fun detectVertical(components: List<MaskComponent>, block: TextBlockInput): Boolean {
		if (block.rect.height < block.rect.width * 1.5f) return false
		if (components.size < 3) return false
		val ys = components.map { it.centerY }
		val xs = components.map { it.centerX }
		val spreadY = (ys.maxOrNull() ?: 0f) - (ys.minOrNull() ?: 0f)
		val spreadX = (xs.maxOrNull() ?: 0f) - (xs.minOrNull() ?: 0f)
		return spreadY > spreadX * 1.4f && components.any { it.bounds.height > it.bounds.width * 1.3f }
	}

	/**
	 * Sound effects and free-standing text: very few, very large glyphs, or text that
	 * does not live inside a real balloon.
	 */
	private fun classifySfx(
		block: TextBlockInput,
		balloon: Balloon,
		componentCount: Int,
		glyphHeight: Float,
	): Boolean {
		if (balloon.type != com.mangaplus.cleaner.detect.BalloonType.COMPLEX &&
			balloon.type != com.mangaplus.cleaner.detect.BalloonType.TRANSPARENT
		) {
			return false
		}
		val largeGlyphs = glyphHeight >= block.rect.height * 0.55f
		val fewGlyphs = componentCount <= 2
		val shortText = block.text.trim().length <= 4
		return largeGlyphs && (fewGlyphs || shortText)
	}

	private fun oddAtLeast(value: Int, minimum: Int): Int {
		var v = maxOf(value, minimum)
		if (v % 2 == 0) v++
		return v
	}
}
