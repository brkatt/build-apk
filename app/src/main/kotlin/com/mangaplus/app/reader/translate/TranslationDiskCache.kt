package com.mangaplus.app.reader.translate

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.mangaplus.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the already translated pages on disk, so re-opening a chapter or rotating
 * the screen does not translate (and pay) again.
 */
@Singleton
class TranslationDiskCache @Inject constructor(
	@ApplicationContext private val context: Context,
) {

	private val directory: File
		get() = File(context.cacheDir, DIR_NAME).apply { if (!isDirectory) mkdirs() }

	fun key(pageKey: String, configKey: String): String = sha256("$pageKey|$configKey")

	fun get(key: String): Uri? = File(directory, "$key.$EXTENSION")
		.takeIf { it.isFile && it.length() > 0L }
		?.let(Uri::fromFile)

	fun put(key: String, bitmap: Bitmap): Uri {
		val file = File(directory, "$key.$EXTENSION")
		try {
			file.outputStream().use { stream ->
				@Suppress("DEPRECATION")
				bitmap.compress(Bitmap.CompressFormat.WEBP, WEBP_QUALITY, stream)
			}
		} catch (e: Exception) {
			throw TranslationException(R.string.translation_error_render, emptyList(), e)
		}
		return Uri.fromFile(file)
	}

	fun clear() {
		directory.listFiles()?.forEach { it.delete() }
	}

	fun size(): Long = directory.listFiles()?.sumOf { it.length() } ?: 0L

	private fun sha256(value: String): String {
		val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
		return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
	}

	companion object {
		private const val DIR_NAME = "translations"
		private const val EXTENSION = "webp"
		private const val WEBP_QUALITY = 92
	}
}
