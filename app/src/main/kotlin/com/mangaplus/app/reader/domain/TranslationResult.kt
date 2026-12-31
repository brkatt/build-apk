package com.mangaplus.app.reader.domain

import android.net.Uri

/**
 * Result of translating a single manga page.
 */
data class TranslationResult(
	val pageId: Long,
	val pageUrl: String,
	val translatedUri: Uri,
	val fromLang: String,
	val toLang: String,
)
