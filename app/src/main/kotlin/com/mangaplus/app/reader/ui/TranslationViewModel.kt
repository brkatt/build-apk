package com.mangaplus.app.reader.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationCache
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.ui.pager.ReaderPage
import javax.inject.Inject

@HiltViewModel
class TranslationViewModel @Inject constructor(
	private val translationService: TranslationService,
	private val settings: AppSettings,
	private val pageLoader: PageLoader,
	private val cache: TranslationCache,
	@ApplicationContext private val context: Context,
) : ViewModel() {

	sealed interface TranslationState {
		data class Translating(val pageId: Long) : TranslationState
		data class Success(val pageId: Long, val uri: Uri) : TranslationState
		data class Error(val pageId: Long, val message: String) : TranslationState
		object Idle : TranslationState
	}

	private val _translationState = MutableStateFlow<TranslationState>(TranslationState.Idle)
	val translationState: StateFlow<TranslationState> = _translationState.asStateFlow()

	private val translatingPages = mutableSetOf<Long>()

	/**
	 * Translate the given page and remember the result so every reader mode
	 * (pager, webtoon, double page, reversed) can show it.
	 */
	fun translateCurrentPage(page: ReaderPage) {
		if (cache.contains(page.id) || synchronized(translatingPages) { !translatingPages.add(page.id) }) {
			return
		}
		_translationState.value = TranslationState.Translating(page.id)
		viewModelScope.launch(Dispatchers.IO) {
			try {
				val localUri = pageLoader.loadPage(page.toMangaPage(), false)
				val translatedUri = translationService.translatePage(
					context = context,
					imageUri = localUri,
					fromLang = getSourceLanguage(),
					toLang = getTargetLanguage(),
					provider = getProvider(),
					model = getModel(),
					cache = isCacheEnabled(),
				)
				if (translatedUri != null) {
					cache.put(page.id, translatedUri)
					_translationState.value = TranslationState.Success(page.id, translatedUri)
				} else {
					_translationState.value = TranslationState.Error(page.id, "Translation failed")
				}
			} catch (e: Exception) {
				_translationState.value = TranslationState.Error(page.id, e.message ?: "Translation error")
			} finally {
				synchronized(translatingPages) { translatingPages.remove(page.id) }
			}
		}
	}

	/**
	 * Forget every cached translation result.
	 */
	fun clearTranslation() {
		cache.clear()
		_translationState.value = TranslationState.Idle
	}

	/**
	 * Check if a translation result exists for the given page.
	 */
	fun isTranslationActive(page: ReaderPage): Boolean = cache.contains(page.id)

	/**
	 * Get the translated URI for the given page if available.
	 */
	fun getTranslatedUri(page: ReaderPage): Uri? = cache.get(page.id)

	fun isTranslating(page: ReaderPage): Boolean = synchronized(translatingPages) { page.id in translatingPages }

	private fun getSourceLanguage(): String = settings.translationSourceLang

	private fun getTargetLanguage(): String = settings.translationTargetLang

	private fun getProvider(): String = settings.translationProvider

	private fun getModel(): String? = settings.translationModel?.takeUnless { it.isBlank() }

	private fun isCacheEnabled(): Boolean = settings.translationCacheEnabled

	fun isAutoTranslateEnabled(): Boolean = settings.translationAutoTranslate

	/**
	 * Check if server is available (blocking, returns result).
	 */
	suspend fun checkServerAvailabilityBlocking(): Boolean {
		return translationService.isServerAvailable()
	}

	companion object {
		// Default languages
		const val DEFAULT_SOURCE_LANG = "en"
		const val DEFAULT_TARGET_LANG = "ar"
		const val DEFAULT_PROVIDER = "offline"
	}
}
