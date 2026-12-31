package com.mangaplus.app.favourites.domain

import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import com.mangaplus.app.core.db.MangaDatabase
import com.mangaplus.app.core.db.entity.toManga
import com.mangaplus.app.core.db.entity.toMangaTags
import com.mangaplus.app.favourites.data.FavouriteManga
import com.mangaplus.app.list.domain.ListFilterOption
import com.mangaplus.app.list.domain.ListSortOrder
import com.mangaplus.app.local.data.index.LocalMangaIndex
import com.mangaplus.app.local.domain.LocalObserveMapper
import org.koitharu.kotatsu.parsers.model.Manga
import javax.inject.Inject

@Reusable
class LocalFavoritesObserver @Inject constructor(
	localMangaIndex: LocalMangaIndex,
	private val db: MangaDatabase,
) : LocalObserveMapper<FavouriteManga, Manga>(localMangaIndex) {

	fun observeAll(
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	): Flow<List<Manga>> = db.getFavouritesDao().observeAll(order, filterOptions, limit).mapToLocal()

	fun observeAll(
		categoryId: Long,
		order: ListSortOrder,
		filterOptions: Set<ListFilterOption>,
		limit: Int
	): Flow<List<Manga>> = db.getFavouritesDao().observeAll(categoryId, order, filterOptions, limit).mapToLocal()

	override fun toManga(e: FavouriteManga) = e.manga.toManga(e.tags.toMangaTags(), null)

	override fun toResult(e: FavouriteManga, manga: Manga) = manga
}
