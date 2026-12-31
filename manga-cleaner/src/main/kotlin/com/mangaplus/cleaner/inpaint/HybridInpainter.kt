package com.mangaplus.cleaner.inpaint

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import kotlin.math.sqrt

/**
 * Chooses the right reconstruction for every region:
 *
 * - flat or soft-shaded bubbles (white, black, gradient) → pyramidal diffusion,
 * - artwork / texture behind the letters → exemplar synthesis + diffusion blend,
 * - a neural backend when one is configured and available, with a silent fallback.
 *
 * The decision is made from the local statistics of the ring around the mask, which is
 * exactly the information a human retoucher uses to pick a tool.
 */
class HybridInpainter(
	private val neural: InpaintingBackend? = null,
	private val diffusion: InpaintingBackend = PyramidDiffusionInpainter(),
	private val exemplar: InpaintingBackend = ExemplarInpainter(),
) : InpaintingBackend {

	override val id: String = "hybrid"

	/** Set by [inpaint] so callers can report which backend produced the result. */
	var lastUsed: String = diffusion.id
		private set

	override fun isAvailable(): Boolean = true

	override fun inpaint(image: ImageBuffer, mask: BitMask, options: InpaintOptions): ImageBuffer {
		val strategy = when (options.strategy) {
			InpaintStrategy.AUTO -> chooseAuto(image, mask, options.forbidden)
			InpaintStrategy.NEURAL -> if (neural?.isAvailable() == true) InpaintStrategy.NEURAL else chooseAuto(image, mask, options.forbidden)
			else -> options.strategy
		}
		val backend: InpaintingBackend = when (strategy) {
			InpaintStrategy.NEURAL -> neural ?: diffusion
			InpaintStrategy.EXEMPLAR -> exemplar
			else -> diffusion
		}
		lastUsed = backend.id
		return backend.inpaint(image, mask, options.copy(strategy = InpaintStrategy.AUTO))
	}

	/** Textured ring ⇒ patch synthesis, plain ring ⇒ harmonic fill. */
	fun chooseAuto(image: ImageBuffer, mask: BitMask, forbidden: BitMask? = null): InpaintStrategy {
		val context = contextBounds(mask, 8) ?: return InpaintStrategy.DIFFUSION
		val crop = image.subImage(context)
		val cropMask = mask.crop(context)
		val cropForbidden = forbidden?.crop(context)
		var sum = 0.0
		var sumSq = 0.0
		var count = 0
		var edges = 0
		for (y in 1 until crop.height - 1) {
			for (x in 1 until crop.width - 1) {
				if (cropMask[x, y]) continue
				if (cropForbidden != null && cropForbidden[x, y]) continue
				if (cropMask[x - 1, y] || cropMask[x + 1, y] || cropMask[x, y - 1] || cropMask[x, y + 1]) {
					val l = ColorUtils.luminance(crop[x, y]).toDouble()
					sum += l
					sumSq += l * l
					count++
					val gx = ColorUtils.luminance(crop[x + 1, y]) - ColorUtils.luminance(crop[x - 1, y])
					val gy = ColorUtils.luminance(crop[x, y + 1]) - ColorUtils.luminance(crop[x, y - 1])
					if (kotlin.math.abs(gx) + kotlin.math.abs(gy) > 48) edges++
				}
			}
		}
		if (count == 0) return InpaintStrategy.DIFFUSION
		val mean = sum / count
		val variance = (sumSq / count) - mean * mean
		val deviation = if (variance <= 0.0) 0f else sqrt(variance).toFloat()
		val edgeRatio = edges.toFloat() / count
		return when {
			// Patch synthesis is only affordable (and only worth it) on small textured holes.
			mask.count() > MAX_EXEMPLAR_PIXELS -> InpaintStrategy.DIFFUSION
			deviation > 11f || edgeRatio > 0.28f -> InpaintStrategy.EXEMPLAR
			else -> InpaintStrategy.DIFFUSION
		}
	}

	override fun close() {
		neural?.close()
		diffusion.close()
		exemplar.close()
	}

	private companion object {
		const val MAX_EXEMPLAR_PIXELS = 2_600
	}
}
