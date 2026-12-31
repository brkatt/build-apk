package com.mangaplus.app.reader.translate

import com.mangaplus.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Translates a batch of bubble texts through a HTTP API chosen by the user.
 *
 * Only the recognised text is sent, never the page image, so the request stays tiny
 * and no artwork leaves the device.
 */
@Singleton
class AiTranslationApi @Inject constructor(
	@TranslationHttpClient private val client: OkHttpClient,
) {

	suspend fun translate(lines: List<String>, config: TranslationConfig): List<String> =
		withContext(Dispatchers.IO) {
			when (config.provider) {
				TranslationProvider.OPENAI -> openAiCompatible(lines, config)
				TranslationProvider.GEMINI -> gemini(lines, config)
				TranslationProvider.LIBRETRANSLATE -> libreTranslate(lines, config)
				TranslationProvider.MLKIT -> throw TranslationException(
					R.string.translation_error_generic,
					listOf("ML Kit is an on-device engine"),
				)
			}
		}

	private fun openAiCompatible(lines: List<String>, config: TranslationConfig): List<String> {
		val url = chatCompletionsUrl(config.resolvedBaseUrl)
		val messages = JSONArray().apply {
			put(JSONObject().put("role", "system").put("content", systemPrompt(config, lines.size)))
			put(JSONObject().put("role", "user").put("content", JSONArray(lines).toString()))
		}
		val body = JSONObject().apply {
			put("model", config.resolvedModel)
			put("messages", messages)
			put("temperature", 0.2)
			put("stream", false)
		}
		val request = Request.Builder()
			.url(url)
			.addHeader("Content-Type", JSON_MEDIA_TYPE.toString())
			.apply {
				config.apiKey.takeIf { it.isNotBlank() }?.let { addHeader("Authorization", "Bearer ${it.trim()}") }
			}
			.post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
			.build()
		val raw = execute(request)
		val choice = JSONObject(raw).optJSONArray("choices")?.optJSONObject(0)
		val content = choice?.optJSONObject("message")?.rawContent().orEmpty()
		return ResponseParser.parseLines(content, lines.size)
	}

	private fun gemini(lines: List<String>, config: TranslationConfig): List<String> {
		val base = config.resolvedBaseUrl
		val url = if (base.contains(":generateContent")) {
			base
		} else {
			"$base/models/${config.resolvedModel}:generateContent"
		}
		val prompt = buildString {
			append(systemPrompt(config, lines.size))
			append("\n\nInput:\n")
			append(JSONArray(lines).toString())
		}
		val body = JSONObject().apply {
			put(
				"contents",
				JSONArray().put(
					JSONObject()
						.put("role", "user")
						.put("parts", JSONArray().put(JSONObject().put("text", prompt))),
				),
			)
			put("generationConfig", JSONObject().put("temperature", 0.2))
		}
		val request = Request.Builder()
			.url(url)
			.addHeader("Content-Type", JSON_MEDIA_TYPE.toString())
			.apply {
				config.apiKey.takeIf { it.isNotBlank() }?.let { addHeader("x-goog-api-key", it.trim()) }
			}
			.post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
			.build()
		val raw = execute(request)
		val parts = JSONObject(raw)
			.optJSONArray("candidates")
			?.optJSONObject(0)
			?.optJSONObject("content")
			?.optJSONArray("parts")
		val content = if (parts == null) {
			""
		} else {
			(0 until parts.length()).joinToString("") { index ->
				parts.optJSONObject(index)?.optString("text").orEmpty()
			}
		}
		return ResponseParser.parseLines(content, lines.size)
	}

	private fun libreTranslate(lines: List<String>, config: TranslationConfig): List<String> {
		val base = config.resolvedBaseUrl
		if (base.isBlank()) {
			throw TranslationException(R.string.translation_error_no_base_url)
		}
		val body = JSONObject().apply {
			put("q", JSONArray(lines))
			put("source", if (config.fromLang.isBlank()) "auto" else TranslationConfig.normalizeCode(config.fromLang))
			put("target", TranslationConfig.normalizeCode(config.toLang))
			put("format", "text")
			config.apiKey.takeIf { it.isNotBlank() }?.let { put("api_key", it.trim()) }
		}
		val request = Request.Builder()
			.url("$base/translate")
			.addHeader("Content-Type", JSON_MEDIA_TYPE.toString())
			.post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
			.build()
		val raw = execute(request)
		val translated = runCatching { JSONObject(raw).opt("translatedText") }.getOrNull()
		val result = when (translated) {
			is JSONArray -> (0 until translated.length()).map { translated.optString(it) }
			is String -> if (lines.size <= 1) listOf(translated) else translated.split('\n')
			else -> emptyList()
		}
		if (result.size != lines.size) {
			throw TranslationException(R.string.translation_error_bad_response, listOf(lines.size, result.size))
		}
		return result
	}

	private fun execute(request: Request): String {
		val response = try {
			client.newCall(request).execute()
		} catch (e: SocketTimeoutException) {
			throw TranslationException(R.string.translation_error_timeout, emptyList(), e)
		} catch (e: IOException) {
			throw TranslationException(
				R.string.translation_error_network,
				listOf(e.message ?: e.javaClass.simpleName),
				e,
			)
		}
		response.use { resp ->
			val text = resp.body.string()
			if (!resp.isSuccessful) {
				val apiMessage = runCatching {
					JSONObject(text).optJSONObject("error")?.optString("message")
				}.getOrNull()?.takeIf { it.isNotBlank() }
				val description = if (apiMessage != null) "${resp.code}: $apiMessage" else resp.code.toString()
				throw TranslationException(R.string.translation_error_http, listOf(description))
			}
			return text
		}
	}

	private fun chatCompletionsUrl(base: String): String {
		val trimmed = base.trim().trimEnd('/')
		if (trimmed.isBlank()) {
			throw TranslationException(R.string.translation_error_no_base_url)
		}
		return when {
			trimmed.endsWith("/chat/completions") -> trimmed
			trimmed.endsWith("/v1") || trimmed.contains("/v1/") -> "$trimmed/chat/completions"
			else -> "$trimmed/v1/chat/completions"
		}
	}

	private fun systemPrompt(config: TranslationConfig, count: Int): String = buildString {
		val target = TranslationConfig.languageName(config.toLang)
		append("You are a professional manga translator working on speech bubbles.\n")
		append("Translate every string of the input JSON array from ")
		append(TranslationConfig.languageName(config.fromLang))
		append(" into ").append(target).append(". ")
		append("The input array contains ").append(count).append(" strings.\n")
		append("Rules:\n")
		append("1. Write natural, short ").append(target)
		append(" that fits inside a speech bubble, keep the character's tone and slang.\n")
		append("2. Translate everything, including sound effects and honorifics, into ").append(target).append(".\n")
		append("3. Never add notes, explanations, transliterations, quotes or numbering.\n")
		append("4. Answer with ONLY a JSON array of exactly ").append(count)
		append(" strings, in the same order as the input, for example: [\"...\",\"...\"].\n")
	}

	/** Some OpenAI-compatible servers answer with a content array instead of a string. */
	private fun JSONObject.rawContent(): String {
		val direct = optString("content", "")
		if (direct.isNotBlank()) {
			return direct
		}
		val parts = optJSONArray("content") ?: return ""
		return (0 until parts.length()).joinToString("") { index ->
			parts.optJSONObject(index)?.optString("text").orEmpty()
		}
	}

	companion object {
		private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
	}
}
