package com.mangaplus.app.favourites.ui

import android.os.Bundle
import com.mangaplus.app.core.nav.AppRouter
import com.mangaplus.app.core.ui.FragmentContainerActivity
import com.mangaplus.app.favourites.ui.list.FavouritesListFragment

class FavouritesActivity : FragmentContainerActivity(FavouritesListFragment::class.java) {

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val categoryTitle = intent.getStringExtra(AppRouter.KEY_TITLE)
		if (categoryTitle != null) {
			title = categoryTitle
		}
	}
}
