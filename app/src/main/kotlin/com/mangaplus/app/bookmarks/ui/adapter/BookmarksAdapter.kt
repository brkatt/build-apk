package com.mangaplus.app.bookmarks.ui.adapter

import android.content.Context
import com.mangaplus.app.bookmarks.domain.Bookmark
import com.mangaplus.app.core.ui.BaseListAdapter
import com.mangaplus.app.core.ui.list.OnListItemClickListener
import com.mangaplus.app.core.ui.list.fastscroll.FastScroller
import com.mangaplus.app.list.ui.adapter.ListHeaderClickListener
import com.mangaplus.app.list.ui.adapter.ListItemType
import com.mangaplus.app.list.ui.adapter.emptyStateListAD
import com.mangaplus.app.list.ui.adapter.errorStateListAD
import com.mangaplus.app.list.ui.adapter.listHeaderAD
import com.mangaplus.app.list.ui.adapter.loadingFooterAD
import com.mangaplus.app.list.ui.adapter.loadingStateAD
import com.mangaplus.app.list.ui.model.ListModel

class BookmarksAdapter(
	clickListener: OnListItemClickListener<Bookmark>,
	headerClickListener: ListHeaderClickListener?,
) : BaseListAdapter<ListModel>(), FastScroller.SectionIndexer {

	init {
		addDelegate(ListItemType.PAGE_THUMB, bookmarkLargeAD(clickListener))
		addDelegate(ListItemType.HEADER, listHeaderAD(headerClickListener))
		addDelegate(ListItemType.STATE_ERROR, errorStateListAD(null))
		addDelegate(ListItemType.FOOTER_LOADING, loadingFooterAD())
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(null))
	}

	override fun getSectionText(context: Context, position: Int): CharSequence? {
		return findHeader(position)?.getText(context)
	}
}
