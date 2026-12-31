package com.mangaplus.app.reader.domain

import android.net.Uri
import androidx.annotation.WorkerThread
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.reader.translate.LineTranslator
import com.mangaplus.app.reader.translate.PageTranslator
import com.mangaplus.app.reader.translate.TranslationConfig
import com.mangaplus.app.reader.translate.TranslationDiskCache
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Facade used by the reader UI. The heavy lifting lives in `com.mangaplus.app.reader.translate`:
 *
 * - [PageTranslator] – decode + OCR + translate + draw the translated page
 * - [LineTranslator] – on-device ML Kit or the AI API configured by the user
 */
@Singleton
class TranslationService @Inject constructor(
	private val pageTranslator: PageTranslator,
	private val lineTranslator: LineTranslator,
	private val diskCache: TranslationDiskCache,
	private val settings: AppSettings,
) {

	/**
	 * Translates a single reader page and returns the uri of the translated image.
	 *
	 * @param pageKey stable identifier of the page (its url), used as disk cache key.
	 */
	@WorkerThread
	suspend fun translatePage(
		pageKey: String,
		imageUri: Uri,
		config: TranslationConfig = TranslationConfig.from(settings),
	): Uri = pageTranslator.translate(pageKey, imageUri, config)

	/** Translates a plain string, used for titles/descriptions and for the connection test. */
	suspend fun translateText(
		text: String,
		config: TranslationConfig = TranslationConfig.from(settings),
	): String = lineTranslator.translate(listOf(text), config).firstOrNull() ?: text

	/**
	 * Runs a real probe request through the configured engine.
	 * @return the translated sample text, throws [com.mangaplus.app.reader.translate.TranslationException] on failure.
	 */
	suspend fun testConnection(config: TranslationConfig = TranslationConfig.from(settings)): String =
		lineTranslator.test(config)

	fun clearDiskCache() = diskCache.clear()

	fun diskCacheSize(): Long = diskCache.size()
}
