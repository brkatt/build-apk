package com.mangaplus.app.reader.translate

import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Bridges a Google Play Services [Task] into a suspending call.
 */
internal suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
	addOnCompleteListener { task ->
		if (!continuation.isActive) {
			return@addOnCompleteListener
		}
		val error = task.exception
		if (error != null) {
			continuation.resumeWithException(error)
		} else {
			continuation.resume(task.result)
		}
	}
}
