package com.mangaplus.app.reader.translate

import com.mangaplus.app.R
import org.json.JSONArray

/**
 * Parses the answer of an AI translation engine.
 *
 * Engines are asked to answer with a JSON array of strings, but real life answers
 * come wrapped in markdown fences, preceded by a sentence, or as a numbered list.
 * Every reasonable shape is accepted as long as the line count matches.
 */
internal object ResponseParser {

	private val CODE_FENCE = Regex("```[a-zA-Z]*")
	private val NUMBERING = Regex("^\\s*\\d+\\s*[.)\\-:]\\s*")
	private val BULLET = Regex("^\\s*[-*•]\\s*")

	fun parseLines(raw: String, expected: Int): List<String> {
		val cleaned = raw.replace(CODE_FENCE, "").trim()
		parseJsonArray(cleaned, expected)?.let { return it }
		parsePlainLines(cleaned, expected)?.let { return it }
		throw TranslationException(
			R.string.translation_error_bad_response,
			listOf(expected, countCandidateLines(cleaned)),
		)
	}

	private fun parseJsonArray(raw: String, expected: Int): List<String>? {
		val start = raw.indexOf('[')
		val end = raw.lastIndexOf(']')
		if (start < 0 || end <= start) {
			return null
		}
		val array = runCatching { JSONArray(raw.substring(start, end + 1)) }.getOrNull() ?: return null
		if (array.length() != expected) {
			return null
		}
		return (0 until array.length()).map { index -> array.optString(index, "") }
	}

	private fun parsePlainLines(raw: String, expected: Int): List<String>? {
		val lines = raw.lineSequence()
			.map { it.trim() }
			.filter { it.isNotEmpty() }
			.map { it.removePrefix("\"").removeSuffix("\"").trim() }
			.map { NUMBERING.replace(it, "") }
			.map { BULLET.replace(it, "") }
			.map { it.trim().trim(',', '"').trim() }
			.filter { it.isNotEmpty() }
			.toList()
		return when {
			lines.size == expected -> lines
			expected == 1 && lines.isNotEmpty() -> listOf(lines.joinToString(" "))
			else -> null
		}
	}

	private fun countCandidateLines(raw: String): Int = raw.lineSequence().count { it.isNotBlank() }
}
