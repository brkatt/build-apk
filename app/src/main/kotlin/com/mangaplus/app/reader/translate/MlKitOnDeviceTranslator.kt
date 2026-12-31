package com.mangaplus.app.reader.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.mangaplus.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device translation with ML Kit. Completely free and private: the language
 * packs are downloaded once (~30 MB per language) and then work offline.
 */
@Singleton
class MlKitOnDeviceTranslator @Inject constructor() {

	private val translators = ConcurrentHashMap<String, Translator>()

	private val languageIdentifier: LanguageIdentifier by lazy {
		LanguageIdentification.getClient()
	}

	suspend fun detectLanguage(sample: String): String? {
		if (sample.isBlank()) {
			return null
		}
		val code = runCatching {
			languageIdentifier.identifyLanguage(sample.take(MAX_SAMPLE_LENGTH)).awaitTask()
		}.getOrNull() ?: return null
		if (code.isBlank() || code == "und") {
			return null
		}
		return TranslationConfig.normalizeCode(code)
	}

	suspend fun translate(lines: List<String>, from: String, to: String): List<String> = withContext(Dispatchers.Default) {
		val target = TranslationConfig.normalizeCode(to)
		val source = if (from.isBlank() || from == "auto") {
			detectLanguage(lines.joinToString(" "))
				?: throw TranslationException(R.string.translation_error_detect_language)
		} else {
			TranslationConfig.normalizeCode(from)
		}
		if (source == target) {
			return@withContext lines
		}
		val translator = try {
			translatorFor(source, target)
		} catch (e: Exception) {
			throw TranslationException(R.string.translation_error_unsupported_pair, listOf(source, target), e)
		}
		try {
			translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitTask()
		} catch (e: Exception) {
			throw TranslationException(R.string.translation_error_model_download, listOf("$source → $target"), e)
		}
		lines.map { line ->
			if (line.isBlank()) {
				line
			} else {
				runCatching { translator.translate(line).awaitTask() }.getOrElse { line }
			}
		}
	}

	fun release() {
		translators.values.forEach { runCatching { it.close() } }
		translators.clear()
	}

	private fun translatorFor(from: String, to: String): Translator = translators.getOrPut("$from-$to") {
		Translation.getClient(
			TranslatorOptions.Builder()
				.setSourceLanguage(from)
				.setTargetLanguage(to)
				.build(),
		)
	}

	companion object {
		private const val MAX_SAMPLE_LENGTH = 400
	}
}
