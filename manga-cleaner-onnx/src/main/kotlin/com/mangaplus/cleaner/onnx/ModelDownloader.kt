package com.mangaplus.cleaner.onnx

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** Downloads a model file to disk, reporting progress in `0..1`. */
fun interface ModelDownloader {
	suspend fun download(url: String, target: File, onProgress: (Float) -> Unit): Result<File>
}

/**
 * OkHttp implementation with resumable-friendly chunked writing.
 * Large files (up to ~200 MB) stream straight to disk, never into memory.
 */
class OkHttpModelDownloader(
	private val client: OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(30, TimeUnit.SECONDS)
		.readTimeout(120, TimeUnit.SECONDS)
		.retryOnConnectionFailure(true)
		.build(),
) : ModelDownloader {

	override suspend fun download(url: String, target: File, onProgress: (Float) -> Unit): Result<File> {
		return runCatching {
			val request = Request.Builder().url(url).header("Accept", "application/octet-stream").build()
			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) {
					throw IllegalStateException("HTTP ${response.code} for $url")
				}
				val body = response.body ?: throw IllegalStateException("empty body")
				val total = body.contentLength()
				target.parentFile?.mkdirs()
				FileOutputStream(target).use { output ->
					body.byteStream().use { input ->
						val buffer = ByteArray(1 shl 16)
						var written = 0L
						var lastReport = 0L
						while (true) {
							val read = input.read(buffer)
							if (read <= 0) break
							output.write(buffer, 0, read)
							written += read
							val now = System.currentTimeMillis()
							if (total > 0 && now - lastReport > 250) {
								onProgress((written.toFloat() / total).coerceIn(0f, 1f))
								lastReport = now
							}
						}
						if (total > 0) onProgress(1f)
					}
				}
			}
			target
		}
	}
}
