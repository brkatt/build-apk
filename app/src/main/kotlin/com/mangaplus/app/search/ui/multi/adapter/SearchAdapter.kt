package com.mangaplus.app.search.ui.multi.adapter

import android.content.Context
import androidx.recyclerview.widget.RecyclerView.RecycledViewPool
import com.mangaplus.app.core.ui.BaseListAdapter
import com.mangaplus.app.core.ui.list.OnListItemClickListener
import com.mangaplus.app.core.ui.list.fastscroll.FastScroller
import com.mangaplus.app.list.ui.MangaSelectionDecoration
import com.mangaplus.app.list.ui.adapter.ListItemType
import com.mangaplus.app.list.ui.adapter.MangaListListener
import com.mangaplus.app.list.ui.adapter.buttonFooterAD
import com.mangaplus.app.list.ui.adapter.emptyStateListAD
import com.mangaplus.app.list.ui.adapter.errorStateListAD
import com.mangaplus.app.list.ui.adapter.loadingFooterAD
import com.mangaplus.app.list.ui.adapter.loadingStateAD
import com.mangaplus.app.list.ui.model.ListModel
import com.mangaplus.app.list.ui.size.ItemSizeResolver
import com.mangaplus.app.search.ui.multi.SearchResultsListModel

class SearchAdapter(
	listener: MangaListListener,
	itemClickListener: OnListItemClickListener<SearchResultsListModel>,
	sizeResolver: ItemSizeResolver,
	selectionDecoration: MangaSelectionDecoration,
) : BaseListAdapter<ListModel>(), FastScroller.SectionIndexer {

	init {
		val pool = RecycledViewPool()
		addDelegate(
			ListItemType.MANGA_NESTED_GROUP,
			searchResultsAD(
				sharedPool = pool,
				sizeResolver = sizeResolver,
				selectionDecoration = selectionDecoration,
				listener = listener,
				itemClickListener = itemClickListener,
			),
		)
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
		addDelegate(ListItemType.FOOTER_LOADING, loadingFooterAD())
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(listener))
		addDelegate(ListItemType.STATE_ERROR, errorStateListAD(listener))
		addDelegate(ListItemType.FOOTER_BUTTON, buttonFooterAD(listener))
	}

	override fun getSectionText(context: Context, position: Int): CharSequence? {
		return (items.getOrNull(position) as? SearchResultsListModel)?.getTitle(context)
	}
}
