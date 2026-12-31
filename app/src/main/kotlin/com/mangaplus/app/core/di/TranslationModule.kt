package com.mangaplus.app.core.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object TranslationModule {

	@Provides
	@Singleton
	@TranslationServerUrl
	fun provideTranslationServerUrl(@ApplicationContext context: Context): String {
		// This will be overridden by AppSettings at runtime, but we need a default for DI
		return com.mangaplus.app.reader.domain.TranslationService.DEFAULT_SERVER_URL
	}

	@Provides
	@Singleton
	@MangaForgeHttpClient
	fun provideMangaForgeHttpClient(): OkHttpClient {
		return OkHttpClient.Builder()
			.connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
			.readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
			.writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
			.build()
	}

	@Provides
	@Singleton
	fun provideTranslationService(
		@MangaForgeHttpClient client: OkHttpClient,
		@TranslationServerUrl serverUrl: String,
	): com.mangaplus.app.reader.domain.TranslationService {
		return com.mangaplus.app.reader.domain.TranslationService(client, serverUrl)
	}
}

// Qualifier annotations
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MangaForgeHttpClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class TranslationServerUrl