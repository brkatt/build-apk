package com.mangaplus.app.core.di

import android.content.Context
import com.mangaplus.app.core.prefs.AppSettings
import com.mangaplus.app.reader.domain.MangaForgeHttpClient
import com.mangaplus.app.reader.domain.TranslationServerUrl
import com.mangaplus.app.reader.domain.TranslationService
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
	fun provideTranslationServerUrl(): String {
		return TranslationService.DEFAULT_SERVER_URL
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
}
