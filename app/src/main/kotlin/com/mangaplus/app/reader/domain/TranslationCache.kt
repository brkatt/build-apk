package com.mangaplus.app.reader.domain

import android.net.Uri
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory store of translated page images, keyed by page id.
 * Survives view model re-creation while the process lives.
 */
@Singleton
class TranslationCache @Inject constructor() {

	private val results = ConcurrentHashMap<Long, Uri>()

	fun get(pageId: Long): Uri? = results[pageId]

	fun put(pageId: Long, uri: Uri) {
		results[pageId] = uri
	}

	fun contains(pageId: Long): Boolean = results.containsKey(pageId)

	fun clear() = results.clear()

	fun remove(pageId: Long) {
		results.remove(pageId)
	}
}
