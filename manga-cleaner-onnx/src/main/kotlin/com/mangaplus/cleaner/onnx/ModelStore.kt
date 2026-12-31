package com.mangaplus.cleaner.onnx

import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Downloads and caches model files in the app's private storage.
 *
 * - never touches the network unless [ensure] is called,
 * - verifies size and (when provided) SHA-256 before the file is used,
 * - deletes partial downloads so a killed process never leaves a corrupt model,
 * - refuses to download when free disk space is insufficient.
 */
class ModelStore(
	private val context: Context,
	private val downloader: ModelDownloader = OkHttpModelDownloader(),
) {

	private val directory: File
		get() = File(context.filesDir, "inpaint-models").apply { mkdirs() }

	fun modelFile(spec: ModelSpec): File = File(directory, "${spec.id}.onnx")

	fun isReady(spec: ModelSpec): Boolean {
		val file = modelFile(spec)
		return file.isFile && file.length() > spec.sizeBytes * 8 / 10
	}

	suspend fun ensure(
		spec: ModelSpec,
		onProgress: (Float) -> Unit = {},
	): Result<File> {
		if (isReady(spec)) return Result.success(modelFile(spec))
		if (!hasFreeSpace(spec.sizeBytes * 3 / 2)) {
			return Result.failure(IllegalStateException("مساحة غير كافية لتنزيل الموديل (${spec.sizeMb} MB)"))
		}
		val target = modelFile(spec)
		val temp = File(target.parentFile, target.name + ".part")
		if (temp.exists()) temp.delete()
		val result = downloader.download(spec.url, temp, onProgress)
		if (result.isFailure) {
			temp.delete()
			return Result.failure(result.exceptionOrNull() ?: IllegalStateException("download failed"))
		}
		if (spec.sha256.isNotBlank()) {
			val actual = sha256(temp)
			if (!actual.equals(spec.sha256, ignoreCase = true)) {
				temp.delete()
				return Result.failure(IllegalStateException("checksum mismatch: $actual"))
			}
		}
		if (temp.length() < spec.sizeBytes / 4) {
			temp.delete()
			return Result.failure(IllegalStateException("file too small: ${temp.length()} bytes"))
		}
		if (!temp.renameTo(target)) {
			temp.copyTo(target, overwrite = true)
			temp.delete()
		}
		return Result.success(target)
	}

	fun delete(spec: ModelSpec) {
		modelFile(spec).delete()
	}

	fun deleteAll() {
		directory.listFiles()?.forEach { it.delete() }
	}

	fun installed(): List<ModelSpec> = ModelRegistry.all.filter { isReady(it) }

	/** True when the CPU can run ONNX Runtime at a usable speed. */
	fun deviceProfile(): DeviceProfile {
		val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
		val runtime = Runtime.getRuntime()
		val maxMb = (runtime.maxMemory() / (1024 * 1024)).toInt()
		return DeviceProfile(
			abi = abi,
			is64Bit = abi.contains("arm64") || abi.contains("x86_64"),
			maxHeapMb = maxMb,
			cores = Runtime.getRuntime().availableProcessors(),
		)
	}

	private fun hasFreeSpace(bytes: Long): Boolean {
		val free = directory.usableSpace
		return free > bytes
	}

	private fun sha256(file: File): String {
		val digest = MessageDigest.getInstance("SHA-256")
		file.inputStream().use { stream ->
			val buffer = ByteArray(1 shl 16)
			while (true) {
				val read = stream.read(buffer)
				if (read <= 0) break
				digest.update(buffer, 0, read)
			}
		}
		return digest.digest().joinToString("") { "%02x".format(it) }
	}

	/** Creates the directory eagerly so the first download never fails on IO. */
	fun prepare() {
		val dir = directory
		if (!dir.exists() && !dir.mkdirs()) {
			throw IllegalStateException("cannot create ${dir.absolutePath}")
		}
	}

	private fun writeAll(stream: java.io.InputStream, target: File) {
		FileOutputStream(target).use { output ->
			stream.copyTo(output)
			output.flush()
		}
	}
}

data class DeviceProfile(
	val abi: String,
	val is64Bit: Boolean,
	val maxHeapMb: Int,
	val cores: Int,
) {
	override fun toString(): String = "$abi, ${cores} cores, heap ${maxHeapMb}MB"
}
