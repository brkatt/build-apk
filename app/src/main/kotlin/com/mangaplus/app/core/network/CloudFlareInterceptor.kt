package com.mangaplus.app.core.network

import okhttp3.Interceptor
import okhttp3.Response
import okio.IOException
import com.mangaplus.app.core.exceptions.CloudFlareBlockedException
import com.mangaplus.app.core.exceptions.CloudFlareProtectedException
import org.koitharu.kotatsu.parsers.model.MangaSource
import org.koitharu.kotatsu.parsers.network.CloudFlareHelper

class CloudFlareInterceptor : Interceptor {

	override fun intercept(chain: Interceptor.Chain): Response {
		val request = chain.request()
		val response = chain.proceed(request)
		val protectionState = CloudFlareHelper.checkResponseForProtection(response)
		if (protectionState == CloudFlareHelper.PROTECTION_BLOCKED) {
			response.closeThrowing(
				CloudFlareBlockedException(
					url = request.url.toString(),
					source = request.tag(MangaSource::class.java),
				),
			)
		} else if (protectionState == CloudFlareHelper.PROTECTION_CAPTCHA || isCloudFlareChallenge(response)) {
			response.closeThrowing(
				CloudFlareProtectedException(
					url = request.url.toString(),
					source = request.tag(MangaSource::class.java),
					headers = request.headers,
				),
			)
		}
		return response
	}

	private fun isCloudFlareChallenge(response: Response): Boolean {
		val code = response.code
		if (code != 403 && code != 503) return false
		val server = response.header("Server") ?: ""
		if (server.contains("cloudflare", ignoreCase = true)) return true
		if (response.header("cf-ray") != null || response.header("cf-cache-status") != null) return true
		return true
	}

	private fun Response.closeThrowing(error: IOException): Nothing {
		try {
			close()
		} catch (e: Exception) {
			error.addSuppressed(e)
		}
		throw error
	}
}
