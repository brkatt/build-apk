package com.mangaplus.app.reader.translate

import com.mangaplus.app.R
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single entry point that translates a batch of text lines with the engine
 * selected in the settings.
 */
@Singleton
class LineTranslator @Inject constructor(
	private val onDevice: MlKitOnDeviceTranslator,
	private val api: AiTranslationApi,
) {

	suspend fun translate(lines: List<String>, config: TranslationConfig): List<String> {
		if (lines.isEmpty()) {
			return emptyList()
		}
		if (config.provider.requiresApiKey && config.apiKey.isBlank()) {
			throw TranslationException(R.string.translation_error_no_api_key)
		}
		val result = when (config.provider) {
			TranslationProvider.MLKIT -> onDevice.translate(lines, config.fromLang, config.toLang)
			else -> api.translate(lines, config)
		}
		return if (result.size == lines.size) result else lines
	}

	/**
	 * Sends a probe through the configured engine and returns what came back,
	 * so the settings sheet can show a real success/failure state.
	 */
	suspend fun test(config: TranslationConfig): String {
		val probe = "Hello, how are you?"
		val translated = translate(listOf(probe), config).firstOrNull()?.trim().orEmpty()
		if (translated.isBlank() || translated == probe) {
			throw TranslationException(R.string.translation_error_bad_response, listOf(1, 0))
		}
		return translated
	}
}
