package com.mangaplus.app.reader.ui.pager.webtoon

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.lifecycle.LifecycleOwner
import com.mangaplus.app.core.exceptions.resolve.ExceptionResolver
import com.mangaplus.app.core.os.NetworkState
import com.mangaplus.app.databinding.ItemPageWebtoonBinding
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.ui.config.ReaderSettings
import com.mangaplus.app.reader.ui.pager.BaseReaderAdapter
import com.mangaplus.app.reader.ui.TranslationViewModel
import javax.inject.Inject

class WebtoonAdapter @Inject constructor(
	private val lifecycleOwner: LifecycleOwner,
	loader: PageLoader,
	readerSettingsProducer: ReaderSettings.Producer,
	networkState: NetworkState,
	exceptionResolver: ExceptionResolver,
	private val translationService: TranslationService,
	private val translationViewModel: TranslationViewModel,
) : BaseReaderAdapter<WebtoonHolder>(
	loader = loader,
	readerSettingsProducer = readerSettingsProducer,
	networkState = networkState,
	exceptionResolver = exceptionResolver,
	translationService = translationService,
	translationViewModel = translationViewModel,
) {

	override fun onCreateViewHolder(
		parent: ViewGroup,
		loader: PageLoader,
		readerSettingsProducer: ReaderSettings.Producer,
		networkState: NetworkState,
		exceptionResolver: ExceptionResolver,
		translationService: TranslationService,
		translationViewModel: TranslationViewModel,
	) = WebtoonHolder(
		owner = lifecycleOwner,
		binding = ItemPageWebtoonBinding.inflate(
			LayoutInflater.from(parent.context),
			parent,
			false,
		),
		loader = loader,
		readerSettingsProducer = readerSettingsProducer,
		networkState = networkState,
		exceptionResolver = exceptionResolver,
		translationService = translationService,
		translationViewModel = translationViewModel,
	)
}
