package com.mangaplus.app.details.ui.scrobbling

import com.mangaplus.app.core.nav.AppRouter
import com.mangaplus.app.core.ui.BaseListAdapter
import com.mangaplus.app.list.ui.model.ListModel

class ScrollingInfoAdapter(
	router: AppRouter,
) : BaseListAdapter<ListModel>() {

	init {
		delegatesManager.addDelegate(scrobblingInfoAD(router))
	}
}
