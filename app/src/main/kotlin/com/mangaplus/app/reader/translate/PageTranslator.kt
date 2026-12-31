package com.mangaplus.app.reader.translate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.WorkerThread
import com.mangaplus.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Full page pipeline: decode → OCR → translate → render translated bubbles.
 *
 * The result is a new image with the arabic (or any target language) text drawn
 * inside the original speech bubbles; it is stored in the disk cache and returned
 * as a `file://` uri that the reader can display directly.
 */
@Singleton
class PageTranslator @Inject constructor(
	@ApplicationContext private val context: Context,
	private val ocrEngine: OcrEngine,
	private val lineTranslator: LineTranslator,
	private val renderer: BubbleRenderer,
	private val cleaningRenderer: CleaningBubbleRenderer,
	private val diskCache: TranslationDiskCache,
) {

	@WorkerThread
	suspend fun translate(pageKey: String, imageUri: Uri, config: TranslationConfig): Uri =
		withContext(Dispatchers.Default) {
			val cacheKey = diskCache.key(pageKey, config.renderKey)
			if (config.cacheEnabled) {
				diskCache.get(cacheKey)?.let { return@withContext it }
			}
			val source = decodeBitmap(imageUri) ?: throw TranslationException(R.string.translation_error_decode)
			try {
				val blocks = ocrEngine.recognize(source, config.ocrScript)
				if (blocks.isEmpty()) {
					throw TranslationException(R.string.translation_error_no_text)
				}
				val lines = blocks.map { it.text.replace('\n', ' ').trim() }
				val translated = lineTranslator.translate(lines, config)
				val bubbles = blocks.mapIndexed { index, block ->
					BubbleText(
						left = block.bounds.left,
						top = block.bounds.top,
						right = block.bounds.right,
						bottom = block.bounds.bottom,
						text = translated.getOrElse(index) { block.text },
					)
				}
				val style = BubbleStyle(
					backgroundAlpha = config.bubbleAlpha / 255f,
					fontScale = config.fontScale,
					isRtl = config.isRtlTarget,
				)
				// Preferred path: real cleaning + typesetting. Fallback: translucent plates.
				val cleaned = if (config.cleaningEnabled) {
					cleaningRenderer.render(source, bubbles, style, config)
				} else {
					null
				}
				val rendered = cleaned ?: renderer.render(source, bubbles, style)
				try {
					diskCache.put(cacheKey, rendered)
				} finally {
					rendered.recycle()
				}
			} finally {
				source.recycle()
			}
		}

	private fun decodeBitmap(uri: Uri): Bitmap? {
		val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		openStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
		val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
		if (longestSide <= 0) {
			return null
		}
		var sampleSize = 1
		while (longestSide / (sampleSize * 2) >= MAX_SIDE) {
			sampleSize *= 2
		}
		val options = BitmapFactory.Options().apply {
			inSampleSize = sampleSize
			inPreferredConfig = Bitmap.Config.ARGB_8888
		}
		return openStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
	}

	private fun openStream(uri: Uri): InputStream? = runCatching {
		when (uri.scheme) {
			null, "file" -> uri.path?.let { File(it).inputStream() }
			else -> context.contentResolver.openInputStream(uri)
		}
	}.getOrNull()

	companion object {
		/** Pages bigger than this are downscaled before OCR to keep memory and CPU sane. */
		private const val MAX_SIDE = 2048
	}
}
