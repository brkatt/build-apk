package com.mangaplus.app.reader.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.mangaplus.app.R
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationCache
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.translate.TranslationConfig
import com.mangaplus.app.reader.translate.resolveTranslationMessage
import com.mangaplus.app.reader.ui.pager.ReaderPage
import javax.inject.Inject

/**
 * Holds the translation state of the reader. Every reader mode (pager, webtoon,
 * double page, reversed) observes [translationState] and swaps the page image
 * for the translated one as soon as it is ready.
 */
@HiltViewModel
class TranslationViewModel @Inject constructor(
	private val translationService: TranslationService,
	private val settings: AppSettings,
	private val pageLoader: PageLoader,
	private val cache: TranslationCache,
	@ApplicationContext private val context: Context,
) : ViewModel() {

	sealed interface TranslationState {

		data object Idle : TranslationState

		data class Translating(val pageId: Long) : TranslationState

		data class Success(val pageId: Long, val uri: Uri) : TranslationState

		data class Error(val pageId: Long, val message: String) : TranslationState
	}

	private val _translationState = MutableStateFlow<TranslationState>(TranslationState.Idle)
	val translationState: StateFlow<TranslationState> = _translationState.asStateFlow()

	/** One-shot user visible messages (errors, "not enabled", …). */
	private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
	val messages: SharedFlow<String> = _messages.asSharedFlow()

	private val jobs = mutableMapOf<Long, Job>()

	fun translateCurrentPage(page: ReaderPage) = translatePage(page)

	/**
	 * Translates [page] in the background. Repeated calls for a page that is already
	 * being translated are ignored, so auto translate on bind does not spawn a queue.
	 */
	fun translatePage(page: ReaderPage) {
		if (!settings.isTranslationEnabled) {
			_messages.tryEmit(context.getString(R.string.translation_needs_enable))
			return
		}
		val cachedUri = cache.get(page.id)
		if (cachedUri != null) {
			_translationState.value = TranslationState.Success(page.id, cachedUri)
			return
		}
		synchronized(jobs) {
			if (jobs[page.id]?.isActive == true) {
				return
			}
			jobs[page.id] = viewModelScope.launch(Dispatchers.Default) {
				try {
					_translationState.value = TranslationState.Translating(page.id)
					val imageUri = pageLoader.loadPage(page.toMangaPage(), false)
					val config = TranslationConfig.from(settings)
					val translatedUri = translationService.translatePage(
						pageKey = page.url.ifBlank { "page-${page.id}" },
						imageUri = imageUri,
						config = config,
					)
					cache.put(page.id, translatedUri)
					_translationState.value = TranslationState.Success(page.id, translatedUri)
				} catch (e: CancellationException) {
					throw e
				} catch (e: Throwable) {
					val message = e.resolveTranslationMessage(context)
					_translationState.value = TranslationState.Error(page.id, message)
					_messages.tryEmit(message)
				} finally {
					synchronized(jobs) { jobs.remove(page.id) }
				}
			}
		}
	}

	/** Drops the in-memory translations and cancels running work; the page images are shown again. */
	fun clearTranslation() {
		cache.clear()
		synchronized(jobs) {
			jobs.values.forEach { it.cancel() }
			jobs.clear()
		}
		_translationState.value = TranslationState.Idle
	}

	/** Deletes the translated page images stored on disk. */
	fun clearDiskCache() {
		translationService.clearDiskCache()
		cache.clear()
		_translationState.value = TranslationState.Idle
	}

	fun diskCacheSize(): Long = translationService.diskCacheSize()

	fun isTranslationActive(page: ReaderPage): Boolean = cache.contains(page.id)

	fun getTranslatedUri(page: ReaderPage): Uri? = cache.get(page.id)

	fun isTranslating(page: ReaderPage): Boolean = synchronized(jobs) { jobs[page.id]?.isActive == true }

	fun isAutoTranslateEnabled(): Boolean = settings.translationAutoTranslate

	/** Runs a real request through the configured engine; used by the settings sheet. */
	suspend fun testConnection(): Result<String> = runCatching {
		translationService.testConnection()
	}

	companion object {
		const val DEFAULT_SOURCE_LANG = TranslationConfig.DEFAULT_SOURCE_LANG
		const val DEFAULT_TARGET_LANG = TranslationConfig.DEFAULT_TARGET_LANG
	}
}
