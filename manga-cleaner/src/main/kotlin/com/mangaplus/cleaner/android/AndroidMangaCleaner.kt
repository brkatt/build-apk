package com.mangaplus.cleaner.android

import android.graphics.Bitmap
import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.detect.TextBlockInput
import com.mangaplus.cleaner.engine.CleanResult
import com.mangaplus.cleaner.engine.CleanerOptions
import com.mangaplus.cleaner.engine.MangaCleanerEngine
import com.mangaplus.cleaner.typeset.FontSpec
import com.mangaplus.cleaner.typeset.TypesetOptions
import com.mangaplus.cleaner.typeset.Typesetter

/**
 * High level, Android facing entry point of the engine.
 *
 * ```kotlin
 * val cleaner = AndroidMangaCleaner(MangaCleanerEngine())
 * val outcome = cleaner.process(pageBitmap, blocks, translations, CleanerOptions())
 * // outcome.bitmap → cleaned + lettered page, ready for the reader cache
 * ```
 *
 * Runs on any ARM 32-bit or 64-bit device: the whole pipeline is either Kotlin or, when a
 * neural backend is attached, ONNX Runtime (which ships `armeabi-v7a` and `arm64-v8a`).
 */
class AndroidMangaCleaner(
	private val engine: MangaCleanerEngine = MangaCleanerEngine(),
	private val renderer: AndroidTypesetRenderer = AndroidTypesetRenderer(),
	private val typesetter: Typesetter = Typesetter(),
) {

	data class Outcome(
		val bitmap: Bitmap,
		val specs: List<FontSpec>,
		val clean: CleanResult,
	)

	fun process(
		source: Bitmap,
		blocks: List<TextBlockInput>,
		translations: List<String?> = emptyList(),
		options: CleanerOptions = CleanerOptions(),
		drawText: Boolean = true,
	): Outcome {
		val buffer = AndroidImageAdapter.toBuffer(source)
		val result = engine.clean(buffer, blocks, translations, options)

		val typesetOptions = options.typeset.copy(
			keepSourceStyle = options.keepSourceStyle,
			fontScale = options.fontScale,
			colorOverride = options.colorOverride,
		)
		val specs = ArrayList<FontSpec>(result.units.size)
		for (unit in result.units) {
			val text = unit.translatedText ?: continue
			val spec = typesetter.plan(
				text = text,
				balloon = unit.balloon,
				style = unit.style,
				measurer = AndroidTextMeasurer(),
				options = typesetOptions,
			) ?: continue
			specs.add(spec)
		}

		val cleanedBitmap = AndroidImageAdapter.toBitmap(result.image)
		if (drawText) {
			val canvas = android.graphics.Canvas(cleanedBitmap)
			for (spec in specs) {
				renderer.draw(canvas, spec)
			}
		}
		return Outcome(cleanedBitmap, specs, result)
	}

	/** Cleaning only (mask removal), useful for "erase text" previews and for debugging. */
	fun cleanOnly(
		source: Bitmap,
		blocks: List<TextBlockInput>,
		options: CleanerOptions = CleanerOptions(),
	): Pair<Bitmap, CleanResult> {
		val buffer = AndroidImageAdapter.toBuffer(source)
		val result = engine.clean(buffer, blocks, emptyList(), options)
		return AndroidImageAdapter.toBitmap(result.image) to result
	}

	fun masksOf(result: CleanResult): List<BitMask> = result.units.map { it.cleanedMask }

	companion object {

		/** Typeset defaults tuned for Arabic lettering inside manga bubbles. */
		val ARABIC_TYPESET: TypesetOptions = TypesetOptions(
			minFontSize = 8f,
			maxFontSize = 72f,
			keepSourceStyle = true,
			fontScale = 1f,
			maxLines = 6,
			minContrast = 3.2f,
		)
	}
}
