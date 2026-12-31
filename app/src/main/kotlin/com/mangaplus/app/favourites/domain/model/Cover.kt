package com.mangaplus.app.favourites.domain.model

import com.mangaplus.app.core.model.MangaSource

data class Cover(
	val url: String?,
	val source: String,
) {
	val mangaSource by lazy { MangaSource(source) }
}
