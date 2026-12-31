package com.mangaplus.app.reader.translate

import android.content.Context
import androidx.annotation.StringRes
import com.mangaplus.app.R

/**
 * Translation failure that carries a localisable message instead of a raw throwable,
 * so the reader can show something meaningful in the user language.
 */
class TranslationException(
	@StringRes val messageRes: Int,
	val args: List<Any> = emptyList(),
	cause: Throwable? = null,
) : Exception(cause?.message, cause) {

	constructor(rawMessage: String) : this(R.string.translation_error_generic, listOf(rawMessage))
}

fun Throwable.resolveTranslationMessage(context: Context): String = when (this) {
	is TranslationException -> runCatching {
		context.getString(messageRes, *args.toTypedArray())
	}.getOrElse { context.getString(R.string.translation_failed) }

	else -> message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.translation_failed)
}
