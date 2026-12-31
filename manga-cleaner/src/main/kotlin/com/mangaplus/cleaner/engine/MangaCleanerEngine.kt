package com.mangaplus.cleaner.engine

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.detect.Balloon
import com.mangaplus.cleaner.detect.BalloonType
import com.mangaplus.cleaner.detect.SpeechBalloonDetector
import com.mangaplus.cleaner.detect.TextBlockInput
import com.mangaplus.cleaner.inpaint.HybridInpainter
import com.mangaplus.cleaner.inpaint.InpaintingBackend
import com.mangaplus.cleaner.inpaint.InpaintOptions
import com.mangaplus.cleaner.inpaint.InpaintStrategy
import com.mangaplus.cleaner.mask.TextMaskExtractor
import com.mangaplus.cleaner.mask.TextMaskResult
import com.mangaplus.cleaner.style.SourceTextStyle
import com.mangaplus.cleaner.style.TextStyleAnalyzer

/**
 * The Manga Cleaning & Typesetting Engine.
 *
 * ```
 * text blocks ─▶ balloon detection ─▶ glyph mask extraction ─▶ inpainting
 *                                                          └▶ style analysis
 * reconstructed page + lettering plan (one CleanUnit per balloon)
 * ```
 *
 * The engine is platform independent: it never touches `Bitmap`, `Canvas` or any
 * Android API, so it can be unit tested, run in a background worker, or driven by a
 * neural backend that lives in another module.
 */
class MangaCleanerEngine(
	private val balloonDetector: SpeechBalloonDetector = SpeechBalloonDetector(),
	private val maskExtractor: TextMaskExtractor = TextMaskExtractor(),
	private val styleAnalyzer: TextStyleAnalyzer = TextStyleAnalyzer(),
	private val inpainter: InpaintingBackend = HybridInpainter(),
) {

	/**
	 * @param translations translated text per block, aligned with [blocks]; `null` keeps the original.
	 */
	fun clean(
		image: ImageBuffer,
		blocks: List<TextBlockInput>,
		translations: List<String?> = emptyList(),
		options: CleanerOptions = CleanerOptions(),
	): CleanResult {
		val started = System.currentTimeMillis()
		val scaled = downscaleIfNeeded(image, options.maxWorkingSide)
		val scale = scaled.width.toFloat() / image.width
		val workingBlocks = if (scale == 1f) blocks else blocks.map { it.scaled(scale) }

		val balloons = balloonDetector.detect(scaled, workingBlocks)
		val masks = ArrayList<TextMaskResult>(balloons.size)
		for (balloon in balloons) {
			val extracted = maskExtractor.extract(scaled, balloon.block, balloon) ?: continue
			masks.add(extracted)
		}
		if (masks.isEmpty()) {
			return CleanResult(
				image = image,
				units = emptyList(),
				balloons = balloons,
				stats = CleanStats(
					balloonCount = balloons.size,
					dialogueCount = 0,
					sfxCount = 0,
					maskedPixels = 0,
					inpaintBackend = inpainter.id,
					elapsedMs = System.currentTimeMillis() - started,
				),
			)
		}

		val dialogue = ArrayList<TextMaskResult>(masks.size)
		val sfx = ArrayList<TextMaskResult>(masks.size)
		for (mask in masks) {
			if (mask.isSfx && mask.balloon.type != BalloonType.WHITE) {
				sfx.add(mask)
			} else {
				dialogue.add(mask)
			}
		}

		val toClean = ArrayList<TextMaskResult>(masks.size)
		toClean.addAll(dialogue)
		if (options.sfxMode == SfxMode.TRANSLATE) {
			toClean.addAll(sfx)
		}

		// Every text mask is "forbidden terrain" for the reconstruction: a backend must never
		// sample a neighbouring letter while filling a hole.
		val forbidden = if (options.forbidNeighbourMasks) BitMask(scaled.width, scaled.height) else null
		for (mask in toClean) {
			forbidden?.blit(globalMask(mask, scaled.width, scaled.height, 3), 0, 0)
		}

		var cleaned = scaled
		var lastBackend = inpainter.id
		for (mask in toClean) {
			val globalMask = globalMask(mask, scaled.width, scaled.height, options.maskDilationBoost)
			if (globalMask.isEmpty()) continue
			val inpaintOptions = InpaintOptions(
				strategy = options.inpaintStrategy,
				forbidden = forbidden,
			)
			cleaned = inpainter.inpaint(cleaned, globalMask, inpaintOptions)
			lastBackend = (inpainter as? HybridInpainter)?.lastUsed ?: inpainter.id
		}

		val retouched = HashSet<Int>()
		if (options.retouchResidualInk) {
			toClean.forEachIndexed { index, mask ->
				val residual = residualInkMask(cleaned, mask, options)
				if (residual == null || residual.isEmpty()) return@forEachIndexed
				val optionsForPass = InpaintOptions(strategy = options.inpaintStrategy, forbidden = forbidden)
				cleaned = inpainter.inpaint(cleaned, residual, optionsForPass)
				lastBackend = (inpainter as? HybridInpainter)?.lastUsed ?: inpainter.id
				retouched.add(index)
			}
		}

		val units = ArrayList<CleanUnit>(toClean.size)
		toClean.forEachIndexed { index, mask ->
			val style = styleAnalyzer.analyze(scaled, mask)
			val blockIndex = balloons.indexOfFirst { it.block === mask.block || it.block == mask.block }
			val translated = translations.getOrNull(blockIndex)?.takeIf { it.isNotBlank() }
			units.add(
				CleanUnit(
					index = index,
					kind = when {
						mask.isSfx || sfx.contains(mask) -> CleanUnitKind.SFX
						mask.balloon.type == BalloonType.TRANSPARENT -> CleanUnitKind.NARRATION
						else -> CleanUnitKind.DIALOGUE
					},
					balloon = mask.balloon,
					mask = mask,
					style = style,
					box = mask.balloon.contentBounds,
					sourceText = mask.block.text,
					translatedText = translated,
					cleanedMask = globalMask(mask, scaled.width, scaled.height, 0),
				),
			)
		}

		val output = if (scale == 1f) cleaned else upscaleTo(cleaned, image.width, image.height)

		return CleanResult(
			image = output,
			units = units,
			balloons = balloons,
			stats = CleanStats(
				balloonCount = balloons.size,
				dialogueCount = dialogue.size,
				sfxCount = sfx.size,
				maskedPixels = toClean.sumOf { it.cleanedMask.count() },
				inpaintBackend = lastBackend,
				elapsedMs = System.currentTimeMillis() - started,
			),
		)
	}

	/**
	 * Finds ink that survived the first pass inside the text area: pixels that still differ
	 * strongly from the reconstructed background. Only used as a *small* correction, so a
	 * misdetected background can never trigger a second full wipe.
	 */
	private fun residualInkMask(image: ImageBuffer, mask: TextMaskResult, options: CleanerOptions): BitMask? {
		val area = mask.block.rect
			.intersect(mask.balloon.interiorBounds)
			.intersect(IntRect(0, 0, image.width, image.height))
		if (area.isEmpty) return null
		// Background of the cleaned balloon = median colour inside the cleaned mask.
		val colors = IntArray(minOf(4096, maxOf(1, mask.cleanedMask.count())))
		var count = 0
		val originX = mask.workRect.left
		val originY = mask.workRect.top
		for (y in 0 until mask.cleanedMask.height) {
			for (x in 0 until mask.cleanedMask.width) {
				if (!mask.cleanedMask.data[y * mask.cleanedMask.width + x]) continue
				val tx = originX + x
				val ty = originY + y
				if (tx !in 0 until image.width || ty !in 0 until image.height) continue
				if (count < colors.size) colors[count] = image[tx, ty]
				count++
			}
		}
		if (count < 32) return null
		val background = ColorUtils.medianColor(colors, count.coerceAtMost(colors.size))
		val backgroundLuminance = ColorUtils.luminance(background)
		val tolerance = 62
		val residual = BitMask(image.width, image.height)
		var residualCount = 0
		for (y in area.top until area.bottom) {
			for (x in area.left until area.right) {
				val value = ColorUtils.luminance(image[x, y])
				if (kotlin.math.abs(value - backgroundLuminance) > tolerance) {
					residual[x, y] = true
					residualCount++
				}
			}
		}
		// A handful of pixels are noise, most of the area means the detection is wrong.
		val maskPixels = mask.cleanedMask.count()
		if (residualCount < INK_MIN_PIXELS || residualCount > maskPixels / 2) return null
		return com.mangaplus.cleaner.core.Morphology.dilate(residual, 2)
	}

	/** Mask translated back to page coordinates. */
	private fun globalMask(mask: TextMaskResult, width: Int, height: Int, extraDilation: Int): BitMask {
		val out = BitMask(width, height)
		var local = mask.cleanedMask
		if (extraDilation > 0) {
			local = com.mangaplus.cleaner.core.Morphology.dilate(local, extraDilation)
		}
		val originX = mask.workRect.left
		val originY = mask.workRect.top
		for (y in 0 until local.height) {
			val targetY = originY + y
			if (targetY !in 0 until height) continue
			for (x in 0 until local.width) {
				if (!local.data[y * local.width + x]) continue
				val targetX = originX + x
				if (targetX in 0 until width) {
					out[targetX, targetY] = true
				}
			}
		}
		return out
	}

	private fun TextBlockInput.scaled(scale: Float): TextBlockInput = copy(
		rect = IntRect(
			(rect.left * scale).toInt(),
			(rect.top * scale).toInt(),
			(rect.right * scale).toInt(),
			(rect.bottom * scale).toInt(),
		),
	)

	/** Keeps memory bounded on huge webtoon strips. */
	private fun downscaleIfNeeded(image: ImageBuffer, maxSide: Int): ImageBuffer {
		val longest = maxOf(image.width, image.height)
		if (longest <= maxSide) return image
		val scale = maxSide.toFloat() / longest
		val width = (image.width * scale).toInt().coerceAtLeast(1)
		val height = (image.height * scale).toInt().coerceAtLeast(1)
		val out = ImageBuffer(width, height)
		for (y in 0 until height) {
			val sourceY = (y / scale).toInt().coerceIn(0, image.height - 1)
			for (x in 0 until width) {
				val sourceX = (x / scale).toInt().coerceIn(0, image.width - 1)
				out[x, y] = image[sourceX, sourceY]
			}
		}
		return out
	}

	private fun upscaleTo(image: ImageBuffer, width: Int, height: Int): ImageBuffer {
		val out = ImageBuffer(width, height)
		val scaleX = image.width.toFloat() / width
		val scaleY = image.height.toFloat() / height
		for (y in 0 until height) {
			val sourceY = (y * scaleY).toInt().coerceIn(0, image.height - 1)
			for (x in 0 until width) {
				val sourceX = (x * scaleX).toInt().coerceIn(0, image.width - 1)
				out[x, y] = image[sourceX, sourceY]
			}
		}
		return out
	}

	companion object {

		private const val INK_MIN_PIXELS = 24

		/** Convenience helper for callers that only have a page and want a readable summary. */
		fun describe(result: CleanResult): String = buildString {
			append("balloons=").append(result.stats.balloonCount)
			append(", dialogue=").append(result.stats.dialogueCount)
			append(", sfx=").append(result.stats.sfxCount)
			append(", maskedPx=").append(result.stats.maskedPixels)
			append(", backend=").append(result.stats.inpaintBackend)
			append(", ").append(result.stats.elapsedMs).append("ms")
		}

		fun averageFill(result: CleanResult): Int {
			var sum = 0L
			var count = 0
			for (unit in result.units) {
				val fill = ColorUtils.luminance(unit.balloon.fillColor)
				sum += fill
				count++
			}
			return if (count == 0) 255 else (sum / count).toInt()
		}
	}
}
