package com.mangaplus.app.favourites.ui.categories.adapter

import com.mangaplus.app.core.ui.ReorderableListAdapter
import com.mangaplus.app.favourites.ui.categories.FavouriteCategoriesListListener
import com.mangaplus.app.list.ui.adapter.ListItemType
import com.mangaplus.app.list.ui.adapter.ListStateHolderListener
import com.mangaplus.app.list.ui.adapter.emptyStateListAD
import com.mangaplus.app.list.ui.adapter.loadingStateAD
import com.mangaplus.app.list.ui.model.ListModel

class CategoriesAdapter(
	onItemClickListener: FavouriteCategoriesListListener,
	listListener: ListStateHolderListener,
) : ReorderableListAdapter<ListModel>() {

	init {
		addDelegate(ListItemType.CATEGORY_LARGE, categoryAD(onItemClickListener))
		addDelegate(ListItemType.NAV_ITEM, allCategoriesAD(onItemClickListener))
		addDelegate(ListItemType.STATE_EMPTY, emptyStateListAD(listListener))
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
	}
}
