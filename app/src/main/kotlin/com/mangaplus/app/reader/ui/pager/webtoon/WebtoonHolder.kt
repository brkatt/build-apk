package com.mangaplus.app.reader.ui.pager.webtoon

import android.annotation.SuppressLint
import android.view.View
import androidx.lifecycle.LifecycleOwner
import com.mangaplus.app.core.exceptions.resolve.ExceptionResolver
import com.mangaplus.app.core.os.NetworkState
import com.mangaplus.app.databinding.ItemPageWebtoonBinding
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.ui.config.ReaderSettings
import com.mangaplus.app.reader.ui.pager.BasePageHolder
import com.mangaplus.app.reader.ui.TranslationViewModel
import com.mangaplus.app.core.prefs.AppSettings
import com.davemorrissey.labs.subscaleview.ImageSource

class WebtoonHolder(
	owner: LifecycleOwner,
	binding: ItemPageWebtoonBinding,
	loader: PageLoader,
	readerSettingsProducer: ReaderSettings.Producer,
	networkState: NetworkState,
	exceptionResolver: ExceptionResolver,
	private val translationService: TranslationService,
	private val translationViewModel: TranslationViewModel,
) : BasePageHolder<ItemPageWebtoonBinding>(
	binding = binding,
	loader = loader,
	readerSettingsProducer = readerSettingsProducer,
	networkState = networkState,
	exceptionResolver = exceptionResolver,
	lifecycleOwner = owner,
) {

	override val ssiv = binding.ssiv

	private var scrollToRestore = 0
	private var isShowingTranslation = false
	private var originalImageSource: ImageSource? = null

	init {
		bindingInfo.progressBar.setVisibilityAfterHide(View.GONE)
		setupTranslationListener()
	}

	private fun setupTranslationListener() {
		val settings = AppSettings(context)
		if (settings.translationShowOriginalOnLongPress) {
			binding.ssiv.setOnLongClickListener {
				toggleTranslation()
				true
			}
		}
	}

	private fun toggleTranslation() {
		val page = boundData ?: return
		val isTranslationActive = translationViewModel.isTranslationActive(page)
		
		if (isShowingTranslation) {
			// Show original
			originalImageSource?.let { source ->
				binding.ssiv.setImage(source)
				isShowingTranslation = false
			}
		} else if (isTranslationActive) {
			// Show translated
			val translatedUri = translationViewModel.getTranslatedUri(page)
			translatedUri?.let { uri ->
				originalImageSource = binding.ssiv.getState()?.source
				binding.ssiv.setImage(ImageSource.uri(uri))
				isShowingTranslation = true
			}
		}
	}

	override fun onReady() {
		binding.ssiv.colorFilter = settings.colorFilter?.toColorFilter()
		with(binding.ssiv) {
			scrollTo(
				when {
					scrollToRestore != 0 -> scrollToRestore
					itemView.top < 0 -> getScrollRange()
					else -> 0
				},
			)
			scrollToRestore = 0
		}
	}

	override fun onConfigChanged(settings: ReaderSettings) {
		super.onConfigChanged(settings)
		
		// Update long press listener based on setting
		if (settings.translationShowOriginalOnLongPress) {
			binding.ssiv.setOnLongClickListener {
				toggleTranslation()
				true
			}
		} else {
			binding.ssiv.setOnLongClickListener(null)
		}
	}

	@SuppressLint("SetTextI18n")
	override fun onBind(data: ReaderPage) {
		super.onBind(data)
		
		// Reset translation state when binding new page
		isShowingTranslation = false
		originalImageSource = null
		
		// Auto-translate if enabled
		val settings = AppSettings(context)
		if (settings.translationAutoTranslate && translationViewModel.isAutoTranslateEnabled()) {
			if (!translationViewModel.isTranslationActive(data)) {
				translationViewModel.translateCurrentPage(data)
			}
		}
	}

	fun getScrollY() = binding.ssiv.getScroll()

	fun restoreScroll(scroll: Int) {
		if (binding.ssiv.isReady) {
			binding.ssiv.scrollTo(scroll)
		} else {
			scrollToRestore = scroll
		}
	}
}
