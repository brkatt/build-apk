package com.mangaplus.app.search.ui.multi.adapter

import android.annotation.SuppressLint
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView.RecycledViewPool
import com.hannesdorfmann.adapterdelegates4.ListDelegationAdapter
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import com.mangaplus.app.R
import com.mangaplus.app.core.model.UnknownMangaSource
import com.mangaplus.app.core.ui.list.AdapterDelegateClickListenerAdapter
import com.mangaplus.app.core.ui.list.OnListItemClickListener
import com.mangaplus.app.core.ui.list.decor.SpacingItemDecoration
import com.mangaplus.app.core.util.ext.getDisplayMessage
import com.mangaplus.app.core.util.ext.textAndVisible
import com.mangaplus.app.databinding.ItemListGroupBinding
import com.mangaplus.app.list.ui.MangaSelectionDecoration
import com.mangaplus.app.list.ui.adapter.mangaGridItemAD
import com.mangaplus.app.list.ui.model.ListModel
import com.mangaplus.app.list.ui.model.MangaListModel
import com.mangaplus.app.list.ui.size.ItemSizeResolver
import com.mangaplus.app.search.ui.multi.SearchResultsListModel
import com.mangaplus.app.sourcescore.ui.HotSourceMarker

@SuppressLint("NotifyDataSetChanged")
fun searchResultsAD(
	sharedPool: RecycledViewPool,
	sizeResolver: ItemSizeResolver,
	selectionDecoration: MangaSelectionDecoration,
	listener: OnListItemClickListener<MangaListModel>,
	itemClickListener: OnListItemClickListener<SearchResultsListModel>,
) = adapterDelegateViewBinding<SearchResultsListModel, ListModel, ItemListGroupBinding>(
	{ layoutInflater, parent -> ItemListGroupBinding.inflate(layoutInflater, parent, false) },
) {

	binding.recyclerView.setRecycledViewPool(sharedPool)
	val adapter = ListDelegationAdapter(mangaGridItemAD(sizeResolver, listener))
	binding.recyclerView.addItemDecoration(selectionDecoration)
	binding.recyclerView.adapter = adapter
	val spacing = context.resources.getDimensionPixelOffset(R.dimen.grid_spacing_outer)
	binding.recyclerView.addItemDecoration(SpacingItemDecoration(spacing, withBottomPadding = true))
	val eventListener = AdapterDelegateClickListenerAdapter(this, itemClickListener)
	binding.buttonMore.setOnClickListener(eventListener)
	val hotMarker = HotSourceMarker(context)

	bind {
		binding.textViewTitle.text = hotMarker.decorate(item.getTitle(context), item.isHot)
		binding.buttonMore.isVisible = item.source !== UnknownMangaSource
		adapter.items = item.list
		adapter.notifyDataSetChanged()
		binding.recyclerView.isGone = item.list.isEmpty()
		binding.textViewError.textAndVisible = item.error?.getDisplayMessage(context.resources)
	}
}
