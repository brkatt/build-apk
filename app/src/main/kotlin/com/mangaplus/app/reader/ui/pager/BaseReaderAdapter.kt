package com.mangaplus.app.reader.ui.pager

import android.view.ViewGroup
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.mangaplus.app.core.exceptions.resolve.ExceptionResolver
import com.mangaplus.app.core.os.NetworkState
import com.mangaplus.app.core.util.ext.resetTransformations
import com.mangaplus.app.reader.domain.PageLoader
import com.mangaplus.app.reader.domain.TranslationResult
import com.mangaplus.app.reader.domain.TranslationService
import com.mangaplus.app.reader.ui.config.ReaderSettings
import com.mangaplus.app.reader.ui.TranslationViewModel
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@Suppress("LeakingThis")
abstract class BaseReaderAdapter<H : BasePageHolder<*>>(
	private val loader: PageLoader,
	private val readerSettingsProducer: ReaderSettings.Producer,
	private val networkState: NetworkState,
	private val exceptionResolver: ExceptionResolver,
	private val translationService: TranslationService,
	private val translationViewModel: TranslationViewModel,
) : RecyclerView.Adapter<H>() {

	private val differ = AsyncListDiffer(this, DiffCallback())

	// Translation cache per page
	private val translationCache = mutableMapOf<Int, TranslationResult>()

	val hasItems: Boolean
		get() = itemCount != 0

	init {
		stateRestorationPolicy = StateRestorationPolicy.PREVENT
	}

	override fun onBindViewHolder(holder: H, position: Int) {
		holder.bind(differ.currentList[position])
	}

	override fun onViewRecycled(holder: H) {
		holder.onRecycled()
		holder.itemView.resetTransformations()
		super.onViewRecycled(holder)
	}

	override fun onViewAttachedToWindow(holder: H) {
		super.onViewAttachedToWindow(holder)
		holder.onAttachedToWindow()
	}

	override fun onViewDetachedFromWindow(holder: H) {
		holder.onDetachedFromWindow()
		super.onViewDetachedFromWindow(holder)
	}

	open fun getItem(position: Int): ReaderPage = differ.currentList[position]

	open fun getItemOrNull(position: Int) = differ.currentList.getOrNull(position)

	final override fun getItemCount() = differ.currentList.size

	final override fun onCreateViewHolder(
		parent: ViewGroup,
		viewType: Int,
	): H = onCreateViewHolder(
			parent,
			loader,
			readerSettingsProducer,
			networkState,
			exceptionResolver,
			translationService,
			translationViewModel,
		)

	suspend fun setItems(items: List<ReaderPage>) = suspendCoroutine { cont ->
		differ.submitList(items) {
			cont.resume(Unit)
		}
	}

	protected abstract fun onCreateViewHolder(
		parent: ViewGroup,
		loader: PageLoader,
		readerSettingsProducer: ReaderSettings.Producer,
		networkState: NetworkState,
		exceptionResolver: ExceptionResolver,
		translationService: TranslationService,
		translationViewModel: TranslationViewModel,
	): H

	// Translation cache accessors
	fun getTranslationCache(pageIndex: Int): TranslationResult? = translationCache[pageIndex]

	fun putTranslationCache(pageIndex: Int, result: TranslationResult) {
		translationCache[pageIndex] = result
	}

	fun clearTranslationCache() {
		translationCache.clear()
	}

	fun isPageTranslated(pageIndex: Int): Boolean = translationCache.containsKey(pageIndex)

	private class DiffCallback : DiffUtil.ItemCallback<ReaderPage>() {

		override fun areItemsTheSame(oldItem: ReaderPage, newItem: ReaderPage): Boolean {
			return oldItem.id == newItem.id && oldItem.chapterId == newItem.chapterId
		}

		override fun areContentsTheSame(oldItem: ReaderPage, newItem: ReaderPage): Boolean {
			return oldItem == newItem
		}
	}
}
