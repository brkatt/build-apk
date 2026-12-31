package com.mangaplus.app.reader.translate

import android.graphics.Bitmap
import android.util.Log
import com.mangaplus.cleaner.android.AndroidMangaCleaner
import com.mangaplus.cleaner.android.AndroidTypesetRenderer
import com.mangaplus.cleaner.detect.TextBlockInput
import com.mangaplus.cleaner.engine.CleanerOptions
import com.mangaplus.cleaner.engine.MangaCleanerEngine
import com.mangaplus.cleaner.inpaint.HybridInpainter
import com.mangaplus.cleaner.engine.SfxMode
import com.mangaplus.cleaner.inpaint.InpaintStrategy
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.typeset.TypesetOptions
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renders translated pages the way a real scanlation team does it:
 *
 * 1. every OCR block is turned into a text mask (glyph level, never a rectangle),
 * 2. the original lettering is removed with real inpainting (diffusion / exemplar / neural),
 * 3. the translation is typeset inside the reconstructed balloon with the style of the
 *    original lettering (ink colour, weight, line rhythm, alignment, RTL shaping).
 *
 * If anything goes wrong the caller falls back to [BubbleRenderer] plates, so the reader
 * never shows a blank page.
 */
@Singleton
class CleaningBubbleRenderer @Inject constructor() {

	private val engine = MangaCleanerEngine(inpainter = HybridInpainter())
	private val typesetRenderer = AndroidTypesetRenderer()
	private val cleaner = AndroidMangaCleaner(engine, typesetRenderer)

	fun render(source: Bitmap, bubbles: List<BubbleText>, style: BubbleStyle, config: TranslationConfig): Bitmap? {
		if (bubbles.isEmpty()) return null
		val blocks = bubbles.map { bubble ->
			TextBlockInput(
				rect = IntRect(
					bubble.left.coerceIn(0, source.width - 1),
					bubble.top.coerceIn(0, source.height - 1),
					bubble.right.coerceIn(1, source.width),
					bubble.bottom.coerceIn(1, source.height),
				),
				text = bubble.text,
				confidence = 1f,
				lineCount = bubble.text.count { it == '\n' } + 1,
			)
		}.filter { !it.rect.isEmpty }
		if (blocks.isEmpty()) return null

		// `BubbleText.text` already holds the translated line for this block.
		val translations = bubbles.map { it.text }
		val options = CleanerOptions(
			translateDialogue = true,
			sfxMode = if (config.translateSfx) SfxMode.TRANSLATE else SfxMode.LEAVE,
			inpaintStrategy = InpaintStrategy.AUTO,
			keepSourceStyle = config.keepSourceStyle,
			fontScale = config.fontScale.coerceIn(0.5f, 2.5f),
			typeset = TypesetOptions(
				keepSourceStyle = config.keepSourceStyle,
				fontScale = config.fontScale.coerceIn(0.5f, 2.5f),
				minContrast = if (config.bubbleAlpha > 200) 3f else 4f,
			),
		)

		return try {
			val outcome = cleaner.process(source, blocks, translations, options)
			Log.d(
				TAG,
				"cleaned ${outcome.specs.size} bubbles, " +
					"${outcome.clean.stats.maskedPixels} px inpainted by ${outcome.clean.stats.inpaintBackend} " +
					"in ${outcome.clean.stats.elapsedMs}ms",
			)
			outcome.bitmap
		} catch (error: OutOfMemoryError) {
			Log.w(TAG, "not enough memory for cleaning, falling back to plates", error)
			null
		} catch (error: RuntimeException) {
			Log.w(TAG, "cleaning failed, falling back to plates", error)
			null
		}
	}

	companion object {
		private const val TAG = "CleaningRenderer"
	}
}
