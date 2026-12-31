package com.mangaplus.app.reader.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asLiveData
import kotlinx.coroutines.launch
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.core.prefs.AppSettings
import org.koitharu.kotatsu.parsers.model.MangaPage
import com.mangaplus.app.reader.ui.pager.ReaderPage
import javax.inject.Inject

@HiltViewModel
class TranslationViewModel @Inject constructor(
	private val translationService: TranslationService,
	private val settings: AppSettings,
	private val context: Context,
) : ViewModel() {

	private val _translationState = MutableStateFlow<TranslationState>(TranslationState.Idle)
	val translationState: LiveData<TranslationState> = _translationState.asLiveData()

	private val _currentTranslatedUri = MutableLiveData<Uri?>()
	val currentTranslatedUri: LiveData<Uri?> = _currentTranslatedUri

	private var currentPage: ReaderPage? = null
	private var isTranslating = false

	sealed interface TranslationState {
		data class Translating(val progress: Int) : TranslationState
		data class Success(val uri: Uri, val meta: Map<String, Any>?) : TranslationState
		data class Error(val message: String) : TranslationState
		object Idle : TranslationState
		object NotAvailable : TranslationState
	}

	/**
	 * Translate the current page.
	 */
	fun translateCurrentPage(page: ReaderPage) {
		if (isTranslating) return
		currentPage = page
		isTranslating = true
		_translationState.value = TranslationState.Translating(0)

		val fromLang = getSourceLanguage()
		val toLang = getTargetLanguage()
		val provider = getProvider()
		val model = getModel()
		val cache = isCacheEnabled()

		viewModelScope.launch(Dispatchers.IO) {
			try {
				val translatedUri = translationService.translatePage(
					context = context,
					imageUri = page.url,
					fromLang = fromLang,
					toLang = toLang,
					provider = provider,
					model = model,
					cache = cache,
				)
				withContext(Dispatchers.Main) {
					isTranslating = false
					translatedUri?.let { uri ->
						_currentTranslatedUri.value = uri
						_translationState.value = TranslationState.Success(uri, null)
					} ?: run {
						_translationState.value = TranslationState.Error("Translation failed")
					}
				}
			} catch (e: Exception) {
				withContext(Dispatchers.Main) {
					isTranslating = false
					_translationState.value = TranslationState.Error(e.message ?: "Translation error")
				}
			}
		}
	}

	/**
	 * Clear the current translation.
	 */
	fun clearTranslation() {
		_currentTranslatedUri.value = null
		_translationState.value = TranslationState.Idle
		currentPage = null
	}

	/**
	 * Check if translation is active for the current page.
	 */
	fun isTranslationActive(page: ReaderPage): Boolean {
		return currentPage?.id == page.id && _currentTranslatedUri.value != null
	}

	/**
	 * Get the translated URI for the current page if available.
	 */
	fun getTranslatedUri(page: ReaderPage): Uri? {
		return if (isTranslationActive(page)) _currentTranslatedUri.value else null
	}

	/**
	 * Get source language from settings.
	 */
	private fun getSourceLanguage(): String {
		return settings.translationSourceLang
	}

	/**
	 * Get target language from settings.
	 */
	private fun getTargetLanguage(): String {
		return settings.translationTargetLang
	}

	/**
	 * Get provider from settings.
	 */
	private fun getProvider(): String {
		return settings.translationProvider
	}

	/**
	 * Get model from settings.
	 */
	private fun getModel(): String? {
		return settings.translationModel?.takeUnless { it.isBlank() }
	}

	/**
	 * Check if cache is enabled.
	 */
	private fun isCacheEnabled(): Boolean {
		return settings.translationCacheEnabled
	}

	/**
	 * Check if auto-translate is enabled.
	 */
	fun isAutoTranslateEnabled(): Boolean {
		return settings.translationAutoTranslate
	}

	/**
	 * Check if server is available (non-blocking, updates state).
	 */
	fun checkServerAvailability() {
		viewModelScope.launch(Dispatchers.IO) {
			val available = translationService.isServerAvailable()
			withContext(Dispatchers.Main) {
				if (!available) {
					_translationState.value = TranslationState.NotAvailable
				}
			}
		}
	}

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