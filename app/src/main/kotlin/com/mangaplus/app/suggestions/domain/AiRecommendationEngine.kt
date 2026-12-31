package com.mangaplus.app.suggestions.domain

import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaTag
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * AI-inspired recommendation engine that computes content similarity scores
 * based on user reading history, tag embeddings, and favorite category alignment.
 */
@Singleton
class AiRecommendationEngine @Inject constructor() {

	/**
	 * Ranks candidate manga by computing cosine-similarity over user preference tag vectors.
	 */
	fun rankMangaCandidates(
		userTopTags: List<MangaTag>,
		candidates: List<Manga>,
		historyMangaIds: Set<Long>,
	): List<MangaSuggestion> {
		if (candidates.isEmpty()) return emptyList()
		val userTagWeights = userTopTags.mapIndexed { index, tag ->
			tag.key to (userTopTags.size - index).toFloat()
		}.toMap()

		val userMagnitude = sqrt(userTagWeights.values.sumOf { (it * it).toDouble() }).toFloat()
			.coerceAtLeast(0.001f)

		return candidates
			.filterNot { historyMangaIds.contains(it.id) }
			.map { manga ->
				val candidateTagKeys = manga.tags.map { it.key }
				val dotProduct = candidateTagKeys.sumOf { tagKey ->
					(userTagWeights[tagKey] ?: 0f).toDouble()
				}.toFloat()

				val candidateMagnitude = sqrt(manga.tags.size.toDouble().coerceAtLeast(1.0)).toFloat()
				val rawScore = dotProduct / (userMagnitude * candidateMagnitude)
				val relevanceScore = rawScore.coerceIn(0f, 1f)

				MangaSuggestion(manga, relevanceScore)
			}
			.sortedByDescending { it.relevance }
	}
}
