package com.mangaplus.cleaner.onnx

/** How a model wants its inputs and how it returns pixels. */
enum class ModelInputMode {
	/** `image [1,3,S,S]` + `mask [1,1,S,S]` — LaMa, MI-GAN two-input exports. */
	IMAGE_AND_MASK,

	/** `[1,4,S,S]` with the mask stacked as 4th channel — AOT-GAN, MI-GAN single input. */
	FOUR_CHANNEL,
}

enum class OutputRange {
	/** 0..1 float output. */
	UNIT,

	/** 0..255 float output. */
	BYTE,

	/** -1..1 float output (typical GAN decoder + 127.5 scale). */
	SYMMETRIC,
}

/**
 * Description of one downloadable inpainting model.
 *
 * The defaults are deliberately permissive-licence, small and fast enough for phones:
 * AOT-GAN (5.7 M params, MIT) is the recommended default, MI-GAN next, LaMa only for
 * high quality on flagship devices.
 */
data class ModelSpec(
	val id: String,
	val displayName: String,
	val url: String,
	val sha256: String,
	val sizeBytes: Long,
	val license: String,
	val inputNames: List<String> = listOf("image", "mask"),
	val inputMode: ModelInputMode = ModelInputMode.IMAGE_AND_MASK,
	val outputRange: OutputRange = OutputRange.BYTE,
	val nativeSize: Int = 512,
	val minTileSize: Int = 192,
	val recommendedThreads: Int = 4,
	val qualityScore: Int = 0,
) {
	val sizeMb: Int get() = (sizeBytes / (1024L * 1024L)).toInt()
}

/**
 * Built-in registry. Nothing is bundled: a model becomes available only after the user
 * (or the app on first use) downloads it, which keeps the APK small and the licensing
 * story clean.
 */
object ModelRegistry {

	const val AOT = "aot-gan-512"

	val all: List<ModelSpec> = listOf(
		ModelSpec(
			id = AOT,
			displayName = "AOT-GAN (سريع، موصى به)",
			url = "https://huggingface.co/mayocream/aot-inpainting/resolve/main/aot.onnx",
			sha256 = "",
			sizeBytes = 23L * 1024 * 1024,
			license = "MIT",
			inputMode = ModelInputMode.FOUR_CHANNEL,
			inputNames = listOf("input"),
			outputRange = OutputRange.SYMMETRIC,
			nativeSize = 512,
			minTileSize = 192,
			qualityScore = 70,
		),
		ModelSpec(
			id = "mi-gan-512",
			displayName = "MI-GAN (توازن)",
			url = "https://huggingface.co/andraniksargsyan/migan/resolve/main/migan_pipeline_v2.onnx",
			sha256 = "",
			sizeBytes = 28L * 1024 * 1024,
			license = "Apache-2.0",
			inputMode = ModelInputMode.FOUR_CHANNEL,
			inputNames = listOf("input"),
			outputRange = OutputRange.SYMMETRIC,
			nativeSize = 512,
			minTileSize = 192,
			qualityScore = 80,
		),
		ModelSpec(
			id = "lama-manga-512",
			displayName = "LaMa (أعلى جودة، أبطأ)",
			url = "https://huggingface.co/ogkalu/lama-manga-onnx-dynamic/resolve/main/model.onnx",
			sha256 = "",
			sizeBytes = 206L * 1024 * 1024,
			license = "Apache-2.0",
			inputMode = ModelInputMode.IMAGE_AND_MASK,
			inputNames = listOf("image", "mask"),
			outputRange = OutputRange.BYTE,
			nativeSize = 512,
			minTileSize = 256,
			recommendedThreads = 4,
			qualityScore = 95,
		),
	)

	fun byId(id: String): ModelSpec? = all.firstOrNull { it.id == id }

	/**
	 * Picks a model for the device: 64-bit devices can take the big LaMa, 32-bit devices
	 * get the small one (armeabi-v7a seems ~4x slower per ONNX Runtime benchmarks).
	 */
	fun recommendedFor(abi: String, availableMemoryMb: Int): ModelSpec {
		val is64 = abi.contains("arm64") || abi.contains("x86_64")
		return when {
			is64 && availableMemoryMb > 512 -> byId("lama-manga-512") ?: all.first()
			is64 -> byId("mi-gan-512") ?: all.first()
			else -> byId(AOT) ?: all.first()
		}
	}
}
