package com.mangaplus.cleaner.detect

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect

/**
 * One recognised text area fed into the engine. The app builds these from ML Kit
 * text blocks (or from any other detector / detector model).
 */
data class TextBlockInput(
	val rect: IntRect,
	val text: String,
	val confidence: Float = 1f,
	val lineCount: Int = text.count { it == '\n' } + 1,
)

enum class BalloonType {
	/** Plain white speech bubble, the common case. */
	WHITE,

	/** Black / inverted bubble. */
	DARK,

	/** Bubble with a soft gradient or shading inside. */
	SHADED,

	/** Heavily shaded but still bubble-like. */
	GRADIENT,

	/** Text sitting on the page background, no bubble outline (narration, captions). */
	TRANSPARENT,

	/** Text over artwork: inpainting has to reconstruct texture. */
	COMPLEX,
}

/**
 * Geometry and appearance of one speech balloon.
 *
 * [contentBounds] is the rectangle the typesetter may use: it is inside the balloon
 * outline (border excluded) so the bubble stays intact.
 */
data class Balloon(
	val roi: IntRect,
	val contentBounds: IntRect,
	val interiorBounds: IntRect,
	val type: BalloonType,
	val fillColor: Int,
	val fillLuminance: Int,
	val fillDeviation: Float,
	val hasBorder: Boolean,
	val interiorMask: BitMask?,
	val block: TextBlockInput,
) {

	val isFlat: Boolean
		get() = type == BalloonType.WHITE || type == BalloonType.DARK || type == BalloonType.TRANSPARENT
}

/**
 * Balloon detector that works without any neural model.
 *
 * Strategy: around every OCR text block take a region of interest, estimate the local
 * background colour from the ring around the text, then grow a region of that colour.
 * The grown region *is* the bubble interior, its bounding box gives us the lettering
 * area and its boundary tells us whether the balloon has an outline (which must be
 * preserved). Neural models can be plugged in later by producing [Balloon]s as well.
 */
class SpeechBalloonDetector(
	private val params: Params = Params(),
) {

	data class Params(
		val roiScaleX: Float = 0.65f,
		val roiScaleY: Float = 0.95f,
		val ringWidth: Int = 4,
		val growTolerance: Float = 24f,
		val driftTolerance: Float = 14f,
		val minInteriorFraction: Float = 0.10f,
		val borderGuard: Int = 3,
		val contentInset: Float = 0.04f,
	)

	fun detect(image: ImageBuffer, blocks: List<TextBlockInput>): List<Balloon> {
		val balloons = ArrayList<Balloon>(blocks.size)
		for (block in blocks) {
			val balloon = detectSingle(image, block) ?: continue
			balloons.add(balloon)
		}
		return mergeDuplicates(balloons)
	}

	private fun detectSingle(image: ImageBuffer, block: TextBlockInput): Balloon? {
		if (block.rect.isEmpty) return null
		val roi = block.rect
			.inflateRelative(params.roiScaleX, params.roiScaleY)
			.inflate(6)
			.clip(image.width, image.height)
		if (roi.area <= 0) return null

		val inkLuminance = medianLuminance(image, block.rect.inset(block.rect.width / 5, block.rect.height / 5))
		val ring = ringLuminances(image, block.rect, params.ringWidth, roi)
		if (ring.isEmpty()) return null
		ring.sort()
		val bgLuminance = ring[ring.size / 2]
		val mad = medianAbsoluteDeviation(ring, bgLuminance)
		val darkInk = inkLuminance < bgLuminance

		val interior = growInterior(image, roi, block.rect, bgLuminance, mad, darkInk)
		val interiorBounds = interior.contentBounds()
			?: return complexBalloon(roi, block, bgLuminance.toInt())

		val minArea = maxOf(160, (block.rect.area * params.minInteriorFraction).toInt())
		if (interior.count() < minArea) {
			return complexBalloon(roi, block, bgLuminance.toInt())
		}

		// The fill colour is measured on the raw region (letters excluded), while geometry
		// and border detection use the hole-filled region so glyph cores stay inside.
		val stats = luminanceStats(image, interior, roi)
		val filledInterior = com.mangaplus.cleaner.core.Morphology.fillHoles(interior)
		val hasBorder = detectBorder(image, filledInterior, roi, bgLuminance.toFloat())
		val type = classify(stats.mean, stats.std, hasBorder)
		val guard = params.borderGuard + if (hasBorder) 1 else 0
		// A growth that swallowed most of the ROI has leaked through screentone or hatching:
		// it is not a balloon interior, so it must not be used as lettering area.
		val leaked = filledInterior.count().toFloat() / roi.area > 0.85f
		// Lettering area: the largest rectangle that fits *inside* the bubble, so round
		// balloons get round-aware text and nothing spills over the outline.
		val inscribed = if (leaked) {
			null
		} else {
			com.mangaplus.cleaner.core.Morphology.largestInscribedRect(filledInterior)
				?.let { IntRect(it.left + roi.left, it.top + roi.top, it.right + roi.left, it.bottom + roi.top) }
		}
		// The inscribed rectangle is only trusted when it stays near the original lettering:
		// a partially leaked growth can produce a plausible-looking but wrong wide band.
		val trustedInscribed = inscribed?.takeIf { block.rect.inflateRelative(0.35f, 0.45f).contains(it) }
		val nearText = block.rect.inflateRelative(if (leaked) 0.18f else 0.22f, if (leaked) 0.18f else 0.2f)
		val allowed = trustedInscribed
			?.intersect(nearText)
			?.takeUnless { it.isEmpty || it.width < block.rect.width / 3 }
			?: nearText.intersect(interiorBounds)
		val contentBounds = refineByFill(
			image = image,
			candidate = allowed.intersect(interiorBounds).inset(guard),
			block = block,
			fillLuminance = stats.mean,
			tolerance = maxOf(26f, stats.std * 2.5f),
		)
		if (contentBounds.isEmpty) {
			return complexBalloon(roi, block, stats.mean.toInt())
		}
		return Balloon(
			roi = roi,
			contentBounds = contentBounds,
			interiorBounds = interiorBounds,
			type = type,
			fillColor = stats.color,
			fillLuminance = stats.mean.toInt(),
			fillDeviation = stats.std,
			hasBorder = hasBorder,
			interiorMask = filledInterior,
			block = block,
		)
	}

	private fun complexBalloon(roi: IntRect, block: TextBlockInput, fill: Int): Balloon {
		val content = block.rect
			.inflateRelative(0.08f, 0.12f)
			.intersect(roi)
		return Balloon(
			roi = roi,
			contentBounds = if (content.isEmpty) block.rect else content,
			interiorBounds = roi,
			type = BalloonType.COMPLEX,
			fillColor = ColorUtils.rgb(fill, fill, fill),
			fillLuminance = fill,
			fillDeviation = Float.MAX_VALUE,
			hasBorder = false,
			interiorMask = null,
			block = block,
		)
	}

	private fun classify(mean: Float, std: Float, hasBorder: Boolean): BalloonType = when {
		!hasBorder && std <= 10f -> BalloonType.TRANSPARENT
		mean >= 190f && std <= 16f -> BalloonType.WHITE
		mean <= 70f && std <= 26f -> BalloonType.DARK
		std <= 24f -> BalloonType.SHADED
		std <= 52f -> BalloonType.GRADIENT
		else -> BalloonType.COMPLEX
	}

	/**
	 * Tightens the lettering area to the part that is actually the bubble fill colour.
	 *
	 * Round balloons are the reason this exists: their bounding box extends over the page
	 * background at the corners, so text laid out there would spill outside the outline.
	 * Scanning outwards from the text centre along four rays until the fill colour ends gives
	 * the usable shape for free, without any shape model.
	 */
	private fun refineByFill(
		image: ImageBuffer,
		candidate: IntRect,
		block: TextBlockInput,
		fillLuminance: Float,
		tolerance: Float,
	): IntRect {
		if (candidate.isEmpty) return candidate
		fun isFill(x: Int, y: Int): Boolean =
			kotlin.math.abs(ColorUtils.luminance(image[x, y]) - fillLuminance) <= tolerance

		val centerX = block.rect.centerX.coerceIn(candidate.left, candidate.right - 1)
		val centerY = block.rect.centerY.coerceIn(candidate.top, candidate.bottom - 1)
		val searchRadius = maxOf(4, block.rect.height / 3)

		/** Nearest fill pixel on a row/column, so a seed that lands on a letter still works. */
		fun seed(startX: Int, startY: Int, horizontal: Boolean): Int? {
			for (offset in 0..searchRadius) {
				for (sign in intArrayOf(1, -1)) {
					val x = if (horizontal) startX + sign * offset else startX
					val y = if (horizontal) startY else startY + sign * offset
					if (x !in candidate.left until candidate.right || y !in candidate.top until candidate.bottom) continue
					if (isFill(x, y)) return if (horizontal) x else y
				}
			}
			return null
		}

		val rowSeed = seed(centerX, centerY, horizontal = true) ?: return candidate
		val columnSeed = seed(centerX, centerY, horizontal = false) ?: return candidate

		val lefts = ArrayList<Int>()
		val rights = ArrayList<Int>()
		for (dy in -3..3) {
			val y = (centerY + dy).coerceIn(candidate.top, candidate.bottom - 1)
			val x = seed(centerX, y, horizontal = true) ?: continue
			var left = x
			while (left > candidate.left && isFill(left - 1, y)) left--
			var right = x
			while (right < candidate.right - 1 && isFill(right + 1, y)) right++
			lefts.add(left)
			rights.add(right)
		}
		val tops = ArrayList<Int>()
		val bottoms = ArrayList<Int>()
		for (dx in -3..3) {
			val x = (centerX + dx).coerceIn(candidate.left, candidate.right - 1)
			val y = seed(x, centerY, horizontal = false) ?: continue
			var top = y
			while (top > candidate.top && isFill(x, top - 1)) top--
			var bottom = y
			while (bottom < candidate.bottom - 1 && isFill(x, bottom + 1)) bottom++
			tops.add(top)
			bottoms.add(bottom)
		}
		if (lefts.isEmpty() || tops.isEmpty()) return candidate

		fun median(values: List<Int>): Int = values.sorted()[values.size / 2]
		val refined = IntRect(
			median(lefts),
			median(tops),
			median(rights) + 1,
			median(bottoms) + 1,
		).intersect(candidate)
		if (rowSeed < refined.left || rowSeed >= refined.right || columnSeed < refined.top || columnSeed >= refined.bottom) {
			return candidate
		}
		if (refined.isEmpty) return candidate
		// Never shrink below a usable area: a noisy fill must not starve the typesetter.
		if (refined.width < candidate.width / 2 || refined.height < candidate.height / 2) return candidate
		return refined
	}

	/**
	 * Flood fill of the balloon interior: starts from background-coloured pixels around
	 * the text and stops at the balloon outline (strong luminance step) or at the ROI edge.
	 */
	private fun growInterior(
		image: ImageBuffer,
		roi: IntRect,
		textRect: IntRect,
		bgLuminance: Int,
		mad: Float,
		darkInk: Boolean,
	): BitMask {
		val width = roi.width
		val height = roi.height
		val mask = BitMask(width, height)
		val luma = IntArray(width * height)
		for (y in 0 until height) {
			for (x in 0 until width) {
				luma[y * width + x] = ColorUtils.luminance(image[roi.left + x, roi.top + y])
			}
		}
		val tolerance = maxOf(params.growTolerance, mad * 4f).coerceAtMost(60f)
		val driftTolerance = params.driftTolerance
		val stack = IntArray(width * height)
		var top = 0

		val seedRing = textRect.inflate(params.ringWidth + 2).intersect(roi)
		for (y in seedRing.top until seedRing.bottom) {
			for (x in seedRing.left until seedRing.right) {
				val inText = textRect.contains(x, y)
				if (inText) continue
				val localX = x - roi.left
				val localY = y - roi.top
				val index = localY * width + localX
				if (mask.data[index]) continue
				val value = luma[index]
				if (kotlin.math.abs(value - bgLuminance) <= tolerance) {
					mask.data[index] = true
					stack[top++] = index
				}
			}
		}
		if (top == 0) return mask

		while (top > 0) {
			val index = stack[--top]
			val cy = index / width
			val cx = index - cy * width
			val current = luma[index]
			for (direction in 0 until 4) {
				val nx = cx + DX[direction]
				val ny = cy + DY[direction]
				if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue
				val nIndex = ny * width + nx
				if (mask.data[nIndex]) continue
				val value = luma[nIndex]
				if (kotlin.math.abs(value - current) > driftTolerance) continue
				if (kotlin.math.abs(value - bgLuminance) > tolerance) continue
				mask.data[nIndex] = true
				stack[top++] = nIndex
			}
		}
		return mask
	}

	/** True when the grown interior is surrounded by an outline (ink-ish transition). */
	private fun detectBorder(
		image: ImageBuffer,
		interior: BitMask,
		roi: IntRect,
		bgLuminance: Float,
	): Boolean {
		var boundary = 0
		var inkBoundary = 0
		for (y in 0 until interior.height) {
			for (x in 0 until interior.width) {
				if (!interior.data[y * interior.width + x]) continue
				for (direction in 0 until 4) {
					val nx = x + DX[direction]
					val ny = y + DY[direction]
					if (nx < 0 || nx >= interior.width || ny < 0 || ny >= interior.height) continue
					if (interior.data[ny * interior.width + nx]) continue
					boundary++
					val color = image.getOrNull(roi.left + nx, roi.top + ny) ?: continue
					val value = ColorUtils.luminance(color)
					if (kotlin.math.abs(value - bgLuminance) > 55f) {
						inkBoundary++
					}
				}
			}
		}
		return boundary > 0 && inkBoundary.toFloat() / boundary >= 0.45f
	}

	private fun medianLuminance(image: ImageBuffer, rect: IntRect): Int {
		val r = rect.intersect(image.bounds)
		if (r.isEmpty) return 255
		val values = IntArray(r.area)
		var i = 0
		for (y in r.top until r.bottom) {
			for (x in r.left until r.right) {
				values[i++] = ColorUtils.luminance(image[x, y])
			}
		}
		values.sort()
		return values[values.size / 2]
	}

	private fun ringLuminances(
		image: ImageBuffer,
		textRect: IntRect,
		ringWidth: Int,
		roi: IntRect,
	): IntArray {
		val outer = textRect.inflate(ringWidth + 3).intersect(roi)
		val inner = textRect.inflate(1)
		val values = IntArray(outer.area)
		var i = 0
		for (y in outer.top until outer.bottom) {
			for (x in outer.left until outer.right) {
				if (inner.contains(x, y)) continue
				values[i++] = ColorUtils.luminance(image[x, y])
			}
		}
		return if (i == values.size) values else values.copyOf(i)
	}

	private fun medianAbsoluteDeviation(sorted: IntArray, median: Int): Float {
		if (sorted.isEmpty()) return 0f
		val devs = FloatArray(sorted.size)
		for (i in sorted.indices) {
			devs[i] = kotlin.math.abs(sorted[i] - median).toFloat()
		}
		devs.sort()
		return devs[devs.size / 2]
	}

	private fun luminanceStats(image: ImageBuffer, mask: BitMask, roi: IntRect): Stats {
		var sum = 0L
		var sumSq = 0L
		var count = 0
		val colors = IntArray(mask.count().coerceAtLeast(1))
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				val color = image[roi.left + x, roi.top + y]
				val l = ColorUtils.luminance(color).toLong()
				sum += l
				sumSq += l * l
				if (count < colors.size) colors[count] = color
				count++
			}
		}
		if (count == 0) return Stats(255f, 0f, 0xFFFFFFFF.toInt())
		val mean = sum.toDouble() / count
		val variance = (sumSq.toDouble() / count) - mean * mean
		val std = if (variance <= 0.0) 0f else kotlin.math.sqrt(variance).toFloat()
		return Stats(mean.toFloat(), std, ColorUtils.medianColor(colors, count.coerceAtMost(colors.size)))
	}

	/** Overlapping balloons (a block split in two parts) are merged, keeping the larger one. */
	private fun mergeDuplicates(balloons: List<Balloon>): List<Balloon> {
		if (balloons.size < 2) return balloons
		val sorted = balloons.sortedByDescending { it.contentBounds.area }
		val result = ArrayList<Balloon>(sorted.size)
		for (balloon in sorted) {
			val duplicate = result.any { existing ->
				val intersection = existing.contentBounds.intersect(balloon.contentBounds)
				val smaller = minOf(existing.contentBounds.area, balloon.contentBounds.area)
				smaller > 0 && intersection.area.toFloat() / smaller >= 0.6f
			}
			if (!duplicate) {
				result.add(balloon)
			}
		}
		return result
	}

	private data class Stats(val mean: Float, val std: Float, val color: Int)

	private companion object {
		val DX = intArrayOf(1, -1, 0, 0)
		val DY = intArrayOf(0, 0, 1, -1)
	}
}
