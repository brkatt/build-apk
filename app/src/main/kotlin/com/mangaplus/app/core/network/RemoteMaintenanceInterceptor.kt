package com.mangaplus.app.core.network

import okhttp3.Interceptor
import okhttp3.Response
import com.mangaplus.app.core.firebase.RemoteControlState
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RemoteMaintenanceInterceptor @Inject constructor(
	private val remoteControlState: RemoteControlState,
) : Interceptor {

	override fun intercept(chain: Interceptor.Chain): Response {
		val snapshot = remoteControlState.snapshot
		if (snapshot.maintenanceMode) {
			throw IOException(snapshot.maintenanceMessage.ifBlank { "Manga Plus is temporarily in maintenance mode" })
		}
		return chain.proceed(chain.request())
	}
}
