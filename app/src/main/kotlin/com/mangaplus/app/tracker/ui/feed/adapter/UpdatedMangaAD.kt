package com.mangaplus.app.tracker.ui.feed.adapter

import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import com.mangaplus.app.R
import com.mangaplus.app.core.ui.BaseListAdapter
import com.mangaplus.app.core.ui.list.OnListItemClickListener
import com.mangaplus.app.databinding.ItemListGroupBinding
import com.mangaplus.app.list.ui.adapter.ListHeaderClickListener
import com.mangaplus.app.list.ui.adapter.ListItemType
import com.mangaplus.app.list.ui.adapter.mangaGridItemAD
import com.mangaplus.app.list.ui.model.ListHeader
import com.mangaplus.app.list.ui.model.ListModel
import com.mangaplus.app.list.ui.model.MangaListModel
import com.mangaplus.app.list.ui.size.ItemSizeResolver
import com.mangaplus.app.tracker.ui.feed.model.UpdatedMangaHeader

fun updatedMangaAD(
	sizeResolver: ItemSizeResolver,
	listener: OnListItemClickListener<MangaListModel>,
	headerClickListener: ListHeaderClickListener,
) = adapterDelegateViewBinding<UpdatedMangaHeader, ListModel, ItemListGroupBinding>(
	{ layoutInflater, parent -> ItemListGroupBinding.inflate(layoutInflater, parent, false) },
) {

	val adapter = BaseListAdapter<ListModel>()
		.addDelegate(ListItemType.MANGA_GRID, mangaGridItemAD(sizeResolver, listener))
	binding.recyclerView.adapter = adapter
	binding.buttonMore.setOnClickListener { v ->
		headerClickListener.onListHeaderClick(ListHeader(0, payload = item), v)
	}
	binding.textViewTitle.setText(R.string.updates)
	binding.buttonMore.setText(R.string.more)

	bind {
		adapter.items = item.list
	}
}
