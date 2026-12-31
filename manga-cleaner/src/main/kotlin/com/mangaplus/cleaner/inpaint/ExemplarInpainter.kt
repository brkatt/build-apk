package com.mangaplus.cleaner.inpaint

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer

/**
 * Patch based (exemplar) synthesis, in the spirit of Criminisi et al.
 *
 * Used when the removed text sits on artwork: instead of smoothing the area into a flat
 * plate, the algorithm repeatedly copies the best matching 9x9 patch from the known
 * surroundings into the hole. Structures (speed lines, screentone dots, hair strands)
 * therefore continue through the hole instead of disappearing.
 *
 * Robustness rules that matter on real pages:
 * - candidate patches only need to be *partially* known; unseen pixels are simply skipped,
 * - patches may never be sourced from a forbidden area (the other text blocks),
 * - the loop always makes progress: if no patch fits, the ring median is painted, so a
 *   pathological mask can never hang the pipeline.
 */
class ExemplarInpainter(
	private val patchRadius: Int = 4,
	private val searchRadius: Int = 24,
	private val maxPatchFills: Int = 4000,
) : InpaintingBackend {

	override val id: String = "exemplar-criminisi"

	override fun isAvailable(): Boolean = true

	override fun inpaint(image: ImageBuffer, mask: BitMask, options: InpaintOptions): ImageBuffer {
		val context = contextBounds(mask, options.contextPadding * 2) ?: return image
		val crop = image.subImage(context)
		val cropMask = mask.crop(context)
		if (cropMask.isEmpty()) return image
		if (cropMask.count() > MAX_MASK_PIXELS) {
			// Too much for patch synthesis on a phone: harmonic fill is a better trade-off.
			return PyramidDiffusionInpainter().inpaint(image, mask, options)
		}

		val synthesized = synthesize(crop, cropMask, options.forbidden?.crop(context))
		val out = image.copy()
		out.blit(synthesized, context.left, context.top, cropMask)
		return out
	}

	private fun synthesize(crop: ImageBuffer, mask: BitMask, forbidden: BitMask?): ImageBuffer {
		val result = crop.copy()
		val filled = mask.copy()
		val fallbackColor = ringMedian(crop, mask, forbidden)
		var guard = 0
		val budget = minOf(maxPatchFills, mask.count() * 2 + 32)
		while (!filled.isEmpty() && guard < budget) {
			guard++
			val front = findFront(filled) ?: break
			val source = bestMatch(result, filled, forbidden, front.x, front.y)
			val copied = if (source != null) {
				copyPatch(result, filled, forbidden, source.x, source.y, front.x, front.y)
			} else {
				0
			}
			if (copied == 0) {
				// Nothing usable nearby: paint the local background colour for this pixel.
				result[front.x, front.y] = fallbackColor
				filled[front.x, front.y] = false
			}
		}
		// Whatever patch synthesis could not reach is finished by harmonic inpainting, so the
		// result is always complete: no unfilled pixels are ever blitted back.
		if (!filled.isEmpty()) {
			val residual = PyramidDiffusionInpainter().fillOnly(result, filled)
			result.blit(residual, 0, 0, filled)
		}
		return result
	}

	private data class Point(val x: Int, val y: Int, val score: Float)

	/** Front pixel: masked, with known neighbours, preferring the most constrained one. */
	private fun findFront(filled: BitMask): Point? {
		var best: Point? = null
		for (y in 1 until filled.height - 1) {
			for (x in 1 until filled.width - 1) {
				if (!filled.data[y * filled.width + x]) continue
				var known = 0
				for (dy in -1..1) {
					for (dx in -1..1) {
						if (dx == 0 && dy == 0) continue
						if (!filled[x + dx, y + dy]) known++
					}
				}
				if (known == 0) continue
				if (best == null || known > best.score) {
					best = Point(x, y, known.toFloat())
				}
			}
		}
		return best
	}

	/**
	 * Lowest sum of squared differences over the *known* pixels of the target patch.
	 * Candidate patches are never required to be fully known, they just need enough
	 * overlap to be comparable, which keeps the search cheap even inside dense glyph masks.
	 */
	private fun bestMatch(
		image: ImageBuffer,
		filled: BitMask,
		forbidden: BitMask?,
		targetX: Int,
		targetY: Int,
	): Point? {
		var best: Point? = null
		val radius = searchRadius
		val step = if (radius > 16) 2 else 1
		val minX = (targetX - radius).coerceAtLeast(patchRadius)
		val maxX = (targetX + radius).coerceAtMost(image.width - patchRadius - 1)
		val minY = (targetY - radius).coerceAtLeast(patchRadius)
		val maxY = (targetY + radius).coerceAtMost(image.height - patchRadius - 1)
		if (maxX <= minX || maxY <= minY) return null
		for (sy in minY..maxY step step) {
			for (sx in minX..maxX step step) {
				if (forbidden != null && forbidden[sx, sy]) continue
				var ssd = 0.0
				var compared = 0
				for (dy in -patchRadius..patchRadius) {
					for (dx in -patchRadius..patchRadius) {
						val tx = targetX + dx
						val ty = targetY + dy
						if (tx !in 0 until image.width || ty !in 0 until image.height) continue
						if (filled[tx, ty]) continue
						val sxCandidate = sx + dx
						val syCandidate = sy + dy
						if (sxCandidate !in 0 until image.width || syCandidate !in 0 until image.height) continue
						if (forbidden != null && forbidden[sxCandidate, syCandidate]) continue
						val a = image[tx, ty]
						val b = image[sxCandidate, syCandidate]
						ssd += ColorUtils.distance(a, b).toDouble()
						compared++
					}
				}
				if (compared < MIN_COMPARED_PIXELS) continue
				val score = (ssd / compared).toFloat()
				if (best == null || score < best.score) {
					best = Point(sx, sy, score)
				}
			}
		}
		return best
	}

	/** Copies every masked pixel of the target patch that has a known source pixel. */
	private fun copyPatch(
		image: ImageBuffer,
		filled: BitMask,
		forbidden: BitMask?,
		sourceX: Int,
		sourceY: Int,
		targetX: Int,
		targetY: Int,
	): Int {
		var copied = 0
		for (dy in -patchRadius..patchRadius) {
			for (dx in -patchRadius..patchRadius) {
				val tx = targetX + dx
				val ty = targetY + dy
				if (tx !in 0 until image.width || ty !in 0 until image.height) continue
				if (!filled[tx, ty]) continue
				val sx = sourceX + dx
				val sy = sourceY + dy
				if (sx !in 0 until image.width || sy !in 0 until image.height) continue
				if (filled[sx, sy]) continue
				if (forbidden != null && forbidden[sx, sy]) continue
				image[tx, ty] = image[sx, sy]
				filled[tx, ty] = false
				copied++
			}
		}
		return copied
	}

	/** Median colour of the known ring around the mask, used as a last resort. */
	private fun ringMedian(crop: ImageBuffer, mask: BitMask, forbidden: BitMask?): Int {
		val colors = IntArray(4096)
		var count = 0
		for (y in 1 until crop.height - 1) {
			for (x in 1 until crop.width - 1) {
				if (mask.data[y * mask.width + x]) continue
				if (forbidden != null && forbidden[x, y]) continue
				var near = false
				for (dy in -2..2) {
					for (dx in -2..2) {
						if (mask[x + dx, y + dy]) {
							near = true
							break
						}
					}
					if (near) break
				}
				if (!near) continue
				if (count < colors.size) colors[count] = crop[x, y]
				count++
			}
		}
		if (count == 0) return 0xFFFFFFFF.toInt()
		return ColorUtils.medianColor(colors, count.coerceAtMost(colors.size))
	}

	private companion object {
		const val MAX_MASK_PIXELS = 60_000
		const val MIN_COMPARED_PIXELS = 6
	}
}
