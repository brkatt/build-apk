package com.mangaplus.app.reader.translate

import com.mangaplus.app.core.prefs.AppSettings

/**
 * Text translation engines supported by the reader translator.
 *
 * [MLKIT] runs completely on device (OCR + translation, no key, no internet after the
 * first language pack download), the other engines talk to a HTTP API chosen by the user.
 */
enum class TranslationProvider(
	val id: String,
	val requiresApiKey: Boolean,
	val defaultBaseUrl: String,
	val defaultModel: String,
) {

	/** Google ML Kit on-device translation. Free, private, works offline. */
	MLKIT("mlkit", false, "", ""),

	/** Any OpenAI-compatible chat completions API: OpenAI, OpenRouter, Groq, DeepSeek, Ollama, LM Studio… */
	OPENAI("openai", true, "https://api.openai.com/v1", "gpt-4o-mini"),

	/** Google Gemini generateContent API. */
	GEMINI("gemini", true, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.0-flash"),

	/** Self-hosted LibreTranslate / similar simple REST translation server. */
	LIBRETRANSLATE("libretranslate", false, "", "libretranslate"),
	;

	companion object {

		/** Maps the persisted (possibly legacy) provider id onto a provider. */
		fun fromId(id: String?): TranslationProvider = when (id?.trim()?.lowercase()) {
			"openai", "ai", "custom", "openrouter", "groq", "deepseek", "ollama", "lmstudio" -> OPENAI
			"gemini", "google", "google-ai" -> GEMINI
			"libretranslate", "libre", "server", "mangaforge" -> LIBRETRANSLATE
			else -> MLKIT
		}
	}
}

/** Script used by the on-device OCR stage. */
enum class OcrScript(val id: String) {

	/** Latin first, CJK when the Latin recognizer finds nothing. */
	AUTO("auto"),

	LATIN("latin"),

	/** Japanese, Chinese, Korean and Devanagari recognizer. */
	JAPANESE("japanese"),
	;

	companion object {
		fun fromId(id: String?): OcrScript = entries.firstOrNull { it.id == id?.trim()?.lowercase() } ?: AUTO
	}
}

/**
 * Immutable snapshot of the translation settings, so a translation job keeps working with the
 * settings that were active when it started even if the user changes them meanwhile.
 */
data class TranslationConfig(
	val fromLang: String = DEFAULT_SOURCE_LANG,
	val toLang: String = DEFAULT_TARGET_LANG,
	val provider: TranslationProvider = TranslationProvider.MLKIT,
	val apiBaseUrl: String = "",
	val apiKey: String = "",
	val model: String = "",
	val ocrScript: OcrScript = OcrScript.AUTO,
	val fontScale: Float = 1f,
	val bubbleAlpha: Int = DEFAULT_BUBBLE_ALPHA,
	val cacheEnabled: Boolean = true,
	val cleaningEnabled: Boolean = true,
	val keepSourceStyle: Boolean = true,
	val translateSfx: Boolean = false,
) {

	val resolvedBaseUrl: String
		get() = apiBaseUrl.trim().trimEnd('/').ifBlank { provider.defaultBaseUrl }

	val resolvedModel: String
		get() = model.trim().ifBlank { provider.defaultModel }

	val isRtlTarget: Boolean
		get() = isRtlLang(toLang)

	/** Everything that affects the rendered result, used to key the on-disk cache. */
	val renderKey: String
		get() = buildString {
			append(provider.id).append('|')
			append(fromLang).append('|')
			append(toLang).append('|')
			append(resolvedBaseUrl).append('|')
			append(resolvedModel).append('|')
			append(ocrScript.id).append('|')
			append(fontScale).append('|')
			append(bubbleAlpha).append('|')
			append(if (cleaningEnabled) "clean" else "plate").append('|')
			append(if (keepSourceStyle) "style" else "plain").append('|')
			append(if (translateSfx) "sfx" else "nosfx")
		}

	companion object {

		const val DEFAULT_SOURCE_LANG = "en"
		const val DEFAULT_TARGET_LANG = "ar"
		const val DEFAULT_BUBBLE_ALPHA = 235

		private val RTL_LANGUAGES = setOf("ar", "he", "fa", "ur", "yi", "dv", "ps", "ku")

		fun isRtlLang(code: String): Boolean = code.substringBefore('-').lowercase() in RTL_LANGUAGES

		fun from(settings: AppSettings): TranslationConfig = TranslationConfig(
			fromLang = settings.translationSourceLang,
			toLang = settings.translationTargetLang,
			provider = TranslationProvider.fromId(settings.translationProvider),
			apiBaseUrl = settings.translationApiBaseUrl,
			apiKey = settings.translationApiKey,
			model = settings.translationModel.orEmpty(),
			ocrScript = OcrScript.fromId(settings.translationOcrScript),
			fontScale = settings.translationFontScale,
			bubbleAlpha = settings.translationBubbleAlpha,
			cacheEnabled = settings.translationCacheEnabled,
			cleaningEnabled = settings.translationCleaningEnabled,
			keepSourceStyle = settings.translationKeepSourceStyle,
			translateSfx = settings.translationTranslateSfx,
		)

		/** Human readable language name used inside the AI prompt. */
		fun languageName(code: String): String = when (code.substringBefore('-').lowercase()) {
			"auto" -> "the original language"
			"ar" -> "Arabic"
			"en" -> "English"
			"ja" -> "Japanese"
			"ko" -> "Korean"
			"zh" -> "Chinese"
			"fr" -> "French"
			"de" -> "German"
			"es" -> "Spanish"
			"it" -> "Italian"
			"pt" -> "Portuguese"
			"ru" -> "Russian"
			"tr" -> "Turkish"
			"vi" -> "Vietnamese"
			"th" -> "Thai"
			"id" -> "Indonesian"
			"ms" -> "Malay"
			"hi" -> "Hindi"
			"bn" -> "Bengali"
			"fa" -> "Persian"
			"ur" -> "Urdu"
			"he" -> "Hebrew"
			"pl" -> "Polish"
			"nl" -> "Dutch"
			"uk" -> "Ukrainian"
			"ro" -> "Romanian"
			"el" -> "Greek"
			"cs" -> "Czech"
			"hu" -> "Hungarian"
			"sv" -> "Swedish"
			"da" -> "Danish"
			"fi" -> "Finnish"
			"no" -> "Norwegian"
			"fil" -> "Filipino"
			else -> code
		}

		/** ML Kit only accepts short ISO codes, e.g. `zh` instead of `zh-CN`. */
		fun normalizeCode(code: String): String {
			val short = code.trim().substringBefore('-').substringBefore('_').lowercase()
			return when (short) {
				"zh", "cmn" -> "zh"
				"iw" -> "he"
				"in" -> "id"
				"ji" -> "yi"
				"nb", "nn" -> "no"
				"mun" -> "hi"
				else -> short
			}
		}
	}
}

/** A rectangle of the page with the text that has to be drawn over it. */
data class BubbleText(
	val left: Int,
	val top: Int,
	val right: Int,
	val bottom: Int,
	val text: String,
)

/** Visual style of the translated bubbles. */
data class BubbleStyle(
	val backgroundAlpha: Float = 235f / 255f,
	val textColor: Int = android.graphics.Color.BLACK,
	val fontScale: Float = 1f,
	val isRtl: Boolean = true,
)
