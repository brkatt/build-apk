package com.mangaplus.app.reader.domain

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import androidx.annotation.WorkerThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import com.mangaplus.app.core.prefs.AppSettings
import java.io.File
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton

@Singleton
class TranslationService @Inject constructor(
	@MangaForgeHttpClient private val client: OkHttpClient,
	@TranslationServerUrl private val defaultServerUrl: String,
	private val settings: AppSettings,
) {

	private val serverUrl: String
		get() = settings.translationServerUrl.ifBlank { defaultServerUrl }

	companion object {
		const val DEFAULT_SERVER_URL = "http://127.0.0.1:8199"
	}

	/**
	 * Translate a page image using MangaForge server.
	 * Returns the translated image URI (cached locally) or null on failure.
	 */
	@SuppressLint("NewApi")
	@WorkerThread
	suspend fun translatePage(
		context: Context,
		imageUri: Uri,
		fromLang: String,
		toLang: String,
		provider: String = "offline",
		model: String? = null,
		cache: Boolean = true,
	): Uri? = withContext(Dispatchers.IO) {
		try {
			val imageBytes = imageUri.let { uri ->
				if (uri.scheme == "file") {
					java.io.File(uri.path).readBytes()
				} else {
					// For content URIs, we need to open input stream
					context.contentResolver.openInputStream(uri)?.readBytes() ?: return@withContext null
				}
			}

			val base64Image = android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP)
			val json = JSONObject().apply {
				put("image", "data:image/png;base64,$base64Image")
				put("from", fromLang)
				put("to", toLang)
				put("provider", provider)
				if (model != null) put("model", model)
				put("returnMeta", true)
				put("cache", cache)
			}

			val requestBody = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
			val request = Request.Builder()
				.url("$serverUrl/v1/translate")
				.post(requestBody)
				.build()

			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) {
					throw RuntimeException("Translation failed: ${response.code} ${response.message}")
				}
				val responseBody = response.body?.string() ?: return@withContext null
				val result = JSONObject(responseBody)

				// Get translated image as base64
				val imageBase64 = result.getString("image_base64")
				val translatedBytes = android.util.Base64.decode(imageBase64, android.util.Base64.NO_WRAP)

				// Save to cache
				val cacheDir = File(context.cacheDir, "translations").apply { mkdirs() }
				val cacheFile = File(cacheDir, "page_${System.currentTimeMillis()}.webp")
				cacheFile.writeBytes(translatedBytes)
				Uri.fromFile(cacheFile)
			}
		} catch (e: Exception) {
			e.printStackTrace()
			null
		}
	}

	/**
	 * Check if translation server is available.
	 */
	suspend fun isServerAvailable(): Boolean = withContext(Dispatchers.IO) {
		try {
			val request = Request.Builder()
				.url("$serverUrl/health")
				.get()
				.build()
			client.newCall(request).execute().use { response ->
				response.isSuccessful
			}
		} catch (e: Exception) {
			false
		}
	}

	/**
	 * Get supported languages from server.
	 */
	suspend fun getSupportedLanguages(): List<String> = withContext(Dispatchers.IO) {
		try {
			val request = Request.Builder()
				.url("$serverUrl/v1/languages")
				.get()
				.build()
			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) return@withContext emptyList()
				val responseBody = response.body?.string() ?: return@withContext emptyList()
				val result = JSONObject(responseBody)
				val langs = result.getJSONArray("languages")
				(0 until langs.length()).map { langs.getString(it) }
			}
		} catch (e: Exception) {
			e.printStackTrace()
			emptyList()
		}
	}

	/**
	 * Get provider status from server.
	 */
	suspend fun getProviderStatus(): Map<String, Any> = withContext(Dispatchers.IO) {
		try {
			val request = Request.Builder()
				.url("$serverUrl/health")
				.get()
				.build()
			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) return@withContext emptyMap()
				val responseBody = response.body?.string() ?: return@withContext emptyMap()
				JSONObject(responseBody).toMap()
			}
		} catch (e: Exception) {
			e.printStackTrace()
			emptyMap()
		}
	}
}

private fun JSONObject.toMap(): Map<String, Any> = buildMap {
	put("engine", optString("engine"))
	put("provider", optString("provider"))
	val ocr = optJSONArray("ocr")
	put("ocr", if (ocr != null) (0 until ocr.length()).map { ocr.optString(it) } else emptyList<String>())
}

// Qualifier annotations
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MangaForgeHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class TranslationServerUrl