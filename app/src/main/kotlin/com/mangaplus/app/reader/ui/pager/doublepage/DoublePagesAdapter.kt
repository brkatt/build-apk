package com.mangaplus.app.reader.ui.pager.doublepage

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.lifecycle.LifecycleOwner
import com.mangaplus.app.core.exceptions.resolve.ExceptionResolver
import com.mangaplus.app.core.os.NetworkState
import com.mangaplus.app.databinding.ItemPageBinding
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.ui.TranslationViewModel
import com.mangaplus.app.reader.ui.config.ReaderSettings
import com.mangaplus.app.reader.ui.pager.BaseReaderAdapter

class DoublePagesAdapter(
	private val lifecycleOwner: LifecycleOwner,
	loader: PageLoader,
	readerSettingsProducer: ReaderSettings.Producer,
	networkState: NetworkState,
	exceptionResolver: ExceptionResolver,
	translationService: TranslationService,
	translationViewModel: TranslationViewModel,
) : BaseReaderAdapter<DoublePageHolder>(
	loader,
	readerSettingsProducer,
	networkState,
	exceptionResolver,
	translationService,
	translationViewModel,
) {

	override fun onBindViewHolder(holder: DoublePageHolder, position: Int) {
		val item = getItem(position)
		if (item.index < 0) {
			holder.bindSpacer()
		} else {
			super.onBindViewHolder(holder, position)
		}
	}

	override fun onCreateViewHolder(
		parent: ViewGroup,
		loader: PageLoader,
		readerSettingsProducer: ReaderSettings.Producer,
		networkState: NetworkState,
		exceptionResolver: ExceptionResolver,
		translationService: TranslationService,
		translationViewModel: TranslationViewModel,
	) = DoublePageHolder(
		owner = lifecycleOwner,
		binding = ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false),
		loader = loader,
		readerSettingsProducer = readerSettingsProducer,
		networkState = networkState,
		exceptionResolver = exceptionResolver,
		translationService = translationService,
		translationViewModel = translationViewModel,
	)
}
