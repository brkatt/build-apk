package com.mangaplus.app.history.ui

import android.content.Context
import com.mangaplus.app.core.ui.list.fastscroll.FastScroller
import com.mangaplus.app.list.ui.adapter.MangaListAdapter
import com.mangaplus.app.list.ui.adapter.MangaListListener
import com.mangaplus.app.list.ui.size.ItemSizeResolver

class HistoryListAdapter(
	listener: MangaListListener,
	sizeResolver: ItemSizeResolver,
) : MangaListAdapter(listener, sizeResolver), FastScroller.SectionIndexer {

	override fun getSectionText(context: Context, position: Int): CharSequence? {
		return findHeader(position)?.getText(context)
	}
}
