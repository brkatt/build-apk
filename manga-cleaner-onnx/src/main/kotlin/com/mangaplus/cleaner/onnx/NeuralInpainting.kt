package com.mangaplus.cleaner.onnx

import android.content.Context
import com.mangaplus.cleaner.inpaint.InpaintingBackend
import java.io.File

/**
 * Glue between the app and the optional neural backend.
 *
 * ```kotlin
 * val neural = NeuralInpaintingProvider(context, ModelStore(context))
 * // optional, user triggered:
 * neural.prepare(ModelRegistry.AOT) { p -> progressBar.progress = (p * 100).toInt() }
 * val backend = neural.backendOrNull()   // null ⇒ engine falls back to Kotlin inpainting
 * ```
 */
class NeuralInpaintingProvider(
	context: Context,
	private val store: ModelStore = ModelStore(context.applicationContext),
) {

	private var backend: InpaintingBackend? = null
	private var activeSpec: ModelSpec? = null

	/** Model chosen automatically for this device, or `null` when none is downloaded. */
	fun preferredSpec(): ModelSpec {
		val profile = store.deviceProfile()
		val usable = store.installed()
		usable.maxByOrNull { it.qualityScore }?.let { return it }
		return ModelRegistry.recommendedFor(profile.abi, profile.maxHeapMb / 2)
	}

	/** Downloads (if needed) and opens the model. */
	suspend fun prepare(spec: ModelSpec = preferredSpec(), onProgress: (Float) -> Unit = {}): Result<InpaintingBackend> {
		val file = store.ensure(spec, onProgress).getOrElse { return Result.failure(it) }
		return open(spec, file)
	}

	fun open(spec: ModelSpec, file: File): Result<InpaintingBackend> {
		close()
		val created = OnnxInpaintingBackend(file, spec)
		if (!created.isAvailable()) {
			return Result.failure(IllegalStateException("model not usable: ${file.absolutePath}"))
		}
		backend = created
		activeSpec = spec
		return Result.success(created)
	}

	/** Opens an already-downloaded model without touching the network. */
	fun backendOrNull(): InpaintingBackend? {
		backend?.let { return it }
		val spec = store.installed().maxByOrNull { it.qualityScore } ?: return null
		return open(spec, store.modelFile(spec)).getOrNull()
	}

	fun activeModelId(): String? = activeSpec?.id

	/** Always call from `onDestroy`/`onTrimMemory` — this releases ~100-800 MB of RSS. */
	fun close() {
		try {
			backend?.close()
		} catch (_: Throwable) {
		}
		backend = null
		activeSpec = null
	}

	fun deleteModel(spec: ModelSpec) {
		close()
		store.delete(spec)
	}
}
