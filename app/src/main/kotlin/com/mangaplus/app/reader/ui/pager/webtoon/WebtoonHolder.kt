package com.mangaplus.app.reader.ui.pager.webtoon

import android.annotation.SuppressLint
import android.net.Uri
import android.view.View
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.mangaplus.app.core.exceptions.resolve.ExceptionResolver
import com.mangaplus.app.core.os.NetworkState
import com.mangaplus.app.databinding.ItemPageWebtoonBinding
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.ui.config.ReaderSettings
import com.mangaplus.app.reader.ui.pager.BasePageHolder
import com.mangaplus.app.reader.ui.pager.ReaderPage
import com.mangaplus.app.reader.ui.pager.vm.PageState
import com.mangaplus.app.reader.ui.TranslationViewModel
import com.mangaplus.app.core.prefs.AppSettings
import com.davemorrissey.labs.subscaleview.ImageSource
import kotlinx.coroutines.launch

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

	init {
		bindingInfo.progressBar.setVisibilityAfterHide(View.GONE)
		applyLongPressSetting()
	}

	override fun onCreate() {
		super.onCreate()
		observeTranslation()
	}

	private fun applyLongPressSetting() {
		if (AppSettings(context).translationShowOriginalOnLongPress) {
			binding.ssiv.setOnLongClickListener {
				toggleTranslation()
				true
			}
		} else {
			binding.ssiv.setOnLongClickListener(null)
		}
	}

	private fun observeTranslation() {
		lifecycleScope.launch {
			translationViewModel.translationState.collect { state ->
				val page = boundData ?: return@collect
				if (state is TranslationViewModel.TranslationState.Success && state.pageId == page.id) {
					showTranslated(state.uri)
				}
			}
		}
	}

	private fun translatedUriForBoundPage(): Uri? {
		val page = boundData ?: return null
		return translationViewModel.getTranslatedUri(page)
	}

	private fun showTranslated(uri: Uri) {
		isShowingTranslation = true
		bindingInfo.layoutError.isVisible = false
		bindingInfo.layoutProgress.isGone = true
		ssiv.setImage(ImageSource.uri(uri))
	}

	private fun showOriginal() {
		val state = viewModel.state.value
		val source = when (state) {
			is PageState.Loaded -> state.source
			is PageState.Shown -> state.source
			else -> null
		} ?: return
		isShowingTranslation = false
		ssiv.setImage(source)
	}

	private fun toggleTranslation() {
		val uri = translatedUriForBoundPage() ?: return
		if (isShowingTranslation) {
			showOriginal()
		} else {
			showTranslated(uri)
		}
	}

	override fun onStateChanged(state: PageState) {
		if (state is PageState.Loaded) {
			val uri = translatedUriForBoundPage()
			if (uri != null && isShowingTranslation) {
				showTranslated(uri)
				return
			}
		}
		super.onStateChanged(state)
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
		applyLongPressSetting()
	}

	@SuppressLint("SetTextI18n")
	override fun onBind(data: ReaderPage) {
		super.onBind(data)

		// Reset translation state when binding new page
		isShowingTranslation = false
		applyLongPressSetting()

		val translationSettings = AppSettings(context)
		if (translationSettings.isTranslationEnabled &&
			translationSettings.translationAutoTranslate &&
			!translationViewModel.isTranslationActive(data)
		) {
			translationViewModel.translateCurrentPage(data)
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
