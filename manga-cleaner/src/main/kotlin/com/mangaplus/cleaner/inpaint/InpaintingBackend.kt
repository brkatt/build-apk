package com.mangaplus.cleaner.inpaint

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect

enum class InpaintStrategy {
	/** Pick per region automatically. */
	AUTO,

	/** Fast, harmonic reconstruction (flat / gradient bubbles). */
	DIFFUSION,

	/** Patch based synthesis, better for texture and artwork. */
	EXEMPLAR,

	/** Neural model (LaMa / AOT / MI-GAN via ONNX). Falls back when unavailable. */
	NEURAL,
}

data class InpaintOptions(
	val strategy: InpaintStrategy = InpaintStrategy.AUTO,
	val contextPadding: Int = 24,
	val maxIterations: Int = 64,
	val textureStrength: Float = 1f,
	val grain: Boolean = true,
	val snapFlatAreas: Boolean = true,
	val flatThreshold: Float = 3.5f,
	/**
	 * Regions the backend must not sample from (typically the other text blocks of the page).
	 * Without this an exemplar backend happily copies neighbouring letters into the hole.
	 */
	val forbidden: BitMask? = null,
)

/**
 * Contract for anything that can reconstruct the pixels under a mask.
 *
 * Implementations must never modify pixels outside the mask, so the artwork, the
 * screentone and the balloon outline stay bit-identical to the source.
 */
interface InpaintingBackend {

	val id: String

	fun inpaint(image: ImageBuffer, mask: BitMask, options: InpaintOptions = InpaintOptions()): ImageBuffer

	/** True when the backend is usable right now (e.g. neural model present). */
	fun isAvailable(): Boolean = true

	fun close() = Unit
}

/**
 * Runs a list of masks, one shot per mask, on a mutable copy of the image.
 */
fun InpaintingBackend.inpaintAll(
	image: ImageBuffer,
	masks: List<BitMask>,
	options: InpaintOptions = InpaintOptions(),
): ImageBuffer {
	var current = image
	for (mask in masks) {
		if (mask.isEmpty()) continue
		current = inpaint(current, mask, options)
	}
	return current
}

fun contextBounds(mask: BitMask, padding: Int): IntRect? {
	val content = mask.contentBounds() ?: return null
	return content.inflate(padding).clip(mask.width, mask.height)
}
