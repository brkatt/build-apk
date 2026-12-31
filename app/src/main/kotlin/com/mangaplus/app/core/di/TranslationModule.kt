package com.mangaplus.app.core.di

import com.mangaplus.app.reader.translate.TranslationHttpClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object TranslationModule {

	/**
	 * Translation requests are small, but a local model or a slow API can take a while,
	 * so the read timeout is generous compared to the default manga client.
	 */
	@Provides
	@Singleton
	@TranslationHttpClient
	fun provideTranslationHttpClient(): OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(25, TimeUnit.SECONDS)
		.readTimeout(180, TimeUnit.SECONDS)
		.writeTimeout(60, TimeUnit.SECONDS)
		.retryOnConnectionFailure(true)
		.build()
}
