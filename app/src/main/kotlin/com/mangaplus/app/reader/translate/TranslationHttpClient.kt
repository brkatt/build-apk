package com.mangaplus.app.reader.translate

import javax.inject.Qualifier

/** OkHttp client dedicated to translation APIs (long read timeout, no shared cookies). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class TranslationHttpClient
