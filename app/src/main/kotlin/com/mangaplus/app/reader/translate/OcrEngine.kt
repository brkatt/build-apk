package com.mangaplus.app.reader.translate

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A rectangle of the page with the text recognised inside it. */
data class OcrBlock(
	val text: String,
	val bounds: Rect,
)

/**
 * On-device text recognition (ML Kit). Finds the speech bubbles of a manga page
 * without sending the image anywhere.
 *
 * Both recognizers are bundled in the APK: the latin one covers English and most
 * european languages, the japanese one also handles chinese, korean and devanagari.
 */
@Singleton
class OcrEngine @Inject constructor() {

	private val latinRecognizer: TextRecognizer by lazy {
		TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
	}

	private val cjkRecognizer: TextRecognizer by lazy {
		TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
	}

	suspend fun recognize(bitmap: Bitmap, script: OcrScript): List<OcrBlock> = withContext(Dispatchers.Default) {
		when (script) {
			OcrScript.LATIN -> runRecognizer(latinRecognizer, bitmap)
			OcrScript.JAPANESE -> runRecognizer(cjkRecognizer, bitmap)
			OcrScript.AUTO -> {
				val latin = runRecognizer(latinRecognizer, bitmap)
				if (latin.isNotEmpty()) latin else runRecognizer(cjkRecognizer, bitmap)
			}
		}
	}

	private suspend fun runRecognizer(recognizer: TextRecognizer, bitmap: Bitmap): List<OcrBlock> {
		val image = InputImage.fromBitmap(bitmap, 0)
		val result: Text = try {
			recognizer.process(image).awaitTask()
		} catch (e: Exception) {
			return emptyList()
		}
		return result.textBlocks.mapNotNull { it.toOcrBlock() }
	}

	private fun Text.TextBlock.toOcrBlock(): OcrBlock? {
		val rect = boundingBox ?: return null
		val value = text.trim()
		if (value.isEmpty() || rect.width() < 8 || rect.height() < 8) {
			return null
		}
		return OcrBlock(value, rect)
	}
}
