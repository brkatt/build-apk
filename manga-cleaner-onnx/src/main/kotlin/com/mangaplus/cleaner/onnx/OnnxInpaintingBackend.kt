package com.mangaplus.cleaner.onnx

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.inpaint.InpaintOptions
import com.mangaplus.cleaner.inpaint.InpaintingBackend
import com.mangaplus.cleaner.inpaint.contextBounds
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ONNX Runtime inpainting backend (LaMa / AOT-GAN / MI-GAN).
 *
 * Design notes that matter on a phone:
 * - one session per model, created lazily and closed as soon as the page is done,
 * - the model runs on a crop around the text, tiled for very long regions,
 * - only pixels inside the mask are written back, so untouched artwork is bit-identical,
 * - INT8 models are preferred on `armeabi-v7a`, where fp32 inference is ~4x slower.
 */
class OnnxInpaintingBackend(
	private val modelFile: File,
	private val spec: ModelSpec,
	private val threads: Int = spec.recommendedThreads,
) : InpaintingBackend {

	override val id: String = "onnx:${spec.id}"

	private var environment: OrtEnvironment? = null
	private var session: OrtSession? = null
	private val closed = AtomicBoolean(false)

	override fun isAvailable(): Boolean = modelFile.isFile && modelFile.length() > 1024

	private fun ensureSession(): OrtSession? {
		if (closed.get() || !isAvailable()) return null
		session?.let { return it }
		return try {
			val env = environment ?: OrtEnvironment.getEnvironment().also { environment = it }
			val options = OrtSession.SessionOptions().apply {
				setIntraOpNumThreads(threads.coerceIn(1, 4))
				setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
			}
			val created = env.createSession(modelFile.absolutePath, options)
			session = created
			created
		} catch (error: Throwable) {
			null
		}
	}

	override fun inpaint(image: ImageBuffer, mask: BitMask, options: InpaintOptions): ImageBuffer {
		val ortSession = ensureSession() ?: return image
		val context = contextBounds(mask, options.contextPadding * 2) ?: return image
		val crop = image.subImage(context)
		val cropMask = mask.crop(context)
		if (cropMask.isEmpty()) return image
		if (cropMask.count() > MAX_NEURAL_PIXELS) return image

		val result = crop.copy()
		val tiles = TensorOps.planTiles(IntRect(0, 0, crop.width, crop.height), spec.nativeSize)
		var filled = false
		for (tile in tiles) {
			val tileMask = cropMask.crop(tile)
			if (tileMask.isEmpty()) continue
			val patch = runTile(ortSession, crop, cropMask, tile) ?: continue
			TensorOps.blend(result, patch, tileMask, tile.left, tile.top)
			filled = true
		}
		if (!filled) return image

		val out = image.copy()
		out.blit(result, context.left, context.top, cropMask)
		return out
	}

	/** Runs one square tile through the model and returns a tile-sized RGB image. */
	private fun runTile(session: OrtSession, crop: ImageBuffer, mask: BitMask, tile: IntRect): ImageBuffer? {
		val size = spec.nativeSize
		val region = ImageBuffer(tile.width, tile.height)
		for (y in 0 until tile.height) {
			val sy = (tile.top + y).coerceIn(0, crop.height - 1)
			for (x in 0 until tile.width) {
				val sx = (tile.left + x).coerceIn(0, crop.width - 1)
				region[x, y] = crop[sx, sy]
			}
		}
		val regionMask = BitMask(tile.width, tile.height)
		for (y in 0 until tile.height) {
			val sy = (tile.top + y).coerceIn(0, mask.height - 1)
			for (x in 0 until tile.width) {
				val sx = (tile.left + x).coerceIn(0, mask.width - 1)
				regionMask[x, y] = mask[sx, sy]
			}
		}

		val resized = TensorOps.resize(region, size, size)
		// Dilate the mask slightly so the network never sees the anti-aliased glyph edge.
		val resizedMask = com.mangaplus.cleaner.core.Morphology.dilate(TensorOps.resizeMask(regionMask, size, size), 3)
		val chw = TensorOps.toChw(resized)
		val maskChannel = TensorOps.maskToChannel(resizedMask)

		val shape = longArrayOf(1, 3, size.toLong(), size.toLong())
		val maskShape = longArrayOf(1, 1, size.toLong(), size.toLong())

		return try {
			val inputs = HashMap<String, OnnxTensor>()
			try {
				when (spec.inputMode) {
					ModelInputMode.IMAGE_AND_MASK -> {
						val imageName = spec.inputNames.getOrElse(0) { "image" }
						val maskName = spec.inputNames.getOrElse(1) { "mask" }
						inputs[imageName] = OnnxTensor.createTensor(env(), FloatBuffer.wrap(chw), shape)
						inputs[maskName] = OnnxTensor.createTensor(env(), FloatBuffer.wrap(maskChannel), maskShape)
					}
					ModelInputMode.FOUR_CHANNEL -> {
						val merged = FloatArray(chw.size + maskChannel.size)
						System.arraycopy(chw, 0, merged, 0, chw.size)
						System.arraycopy(maskChannel, 0, merged, chw.size, maskChannel.size)
						val mergedShape = longArrayOf(1, 4, size.toLong(), size.toLong())
						inputs[spec.inputNames.firstOrNull() ?: "input"] =
							OnnxTensor.createTensor(env(), FloatBuffer.wrap(merged), mergedShape)
					}
				}
				session.run(inputs).use { outputs ->
					val tensor = outputs.get(0) as? OnnxTensor ?: return null
					val buffer = tensor.floatBuffer
					val data = FloatArray(size * size * 3)
					buffer.get(data)
					val filledTile = TensorOps.fromChw(data, size, size, spec.outputRange)
					TensorOps.resize(filledTile, tile.width, tile.height)
				}
			} finally {
				inputs.values.forEach { it.close() }
			}
		} catch (error: Throwable) {
			null
		}
	}

	private fun env(): OrtEnvironment =
		environment ?: OrtEnvironment.getEnvironment().also { environment = it }

	override fun close() {
		closed.set(true)
		try {
			session?.close()
		} catch (_: Throwable) {
		}
		session = null
		// The environment is a process-wide singleton; never close it here.
	}

	private companion object {
		/** Above this the neural pass is skipped in favour of the Kotlin backends. */
		const val MAX_NEURAL_PIXELS = 160_000
	}
}
