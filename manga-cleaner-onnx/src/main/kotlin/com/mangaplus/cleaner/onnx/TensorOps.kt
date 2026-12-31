package com.mangaplus.cleaner.onnx

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect

/** Bitmap-free tensor helpers: bilinear resize, CHW packing and unpacking. */
internal object TensorOps {

	/** Bilinear resize that keeps alpha opaque. */
	fun resize(source: ImageBuffer, width: Int, height: Int): ImageBuffer {
		if (source.width == width && source.height == height) return source.copy()
		val out = ImageBuffer(width, height)
		val sx = source.width.toFloat() / width
		val sy = source.height.toFloat() / height
		for (y in 0 until height) {
			val fy = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, source.height - 1f)
			val y0 = fy.toInt()
			val y1 = (y0 + 1).coerceAtMost(source.height - 1)
			val wy = fy - y0
			for (x in 0 until width) {
				val fx = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, source.width - 1f)
				val x0 = fx.toInt()
				val x1 = (x0 + 1).coerceAtMost(source.width - 1)
				val wx = fx - x0
				val c00 = source[x0, y0]
				val c10 = source[x1, y0]
				val c01 = source[x0, y1]
				val c11 = source[x1, y1]
				val r = bilerp(ColorUtils.red(c00), ColorUtils.red(c10), ColorUtils.red(c01), ColorUtils.red(c11), wx, wy)
				val g = bilerp(ColorUtils.green(c00), ColorUtils.green(c10), ColorUtils.green(c01), ColorUtils.green(c11), wx, wy)
				val b = bilerp(ColorUtils.blue(c00), ColorUtils.blue(c10), ColorUtils.blue(c01), ColorUtils.blue(c11), wx, wy)
				out[x, y] = ColorUtils.rgb(r, g, b)
			}
		}
		return out
	}

	private fun bilerp(c00: Int, c10: Int, c01: Int, c11: Int, wx: Float, wy: Float): Int {
		val top = c00 + (c10 - c00) * wx
		val bottom = c01 + (c11 - c01) * wx
		return (top + (bottom - top) * wy).toInt().coerceIn(0, 255)
	}

	/** Nearest resize for binary masks (no grey halo). */
	fun resizeMask(source: BitMask, width: Int, height: Int): BitMask {
		if (source.width == width && source.height == height) return source.copy()
		val out = BitMask(width, height)
		for (y in 0 until height) {
			val sy = (y.toFloat() / height * source.height).toInt().coerceIn(0, source.height - 1)
			for (x in 0 until width) {
				val sx = (x.toFloat() / width * source.width).toInt().coerceIn(0, source.width - 1)
				out[x, y] = source[sx, sy]
			}
		}
		return out
	}

	/** Pack an RGB image into a CHW float array normalised to 0..1. */
	fun toChw(source: ImageBuffer, out: FloatArray = FloatArray(source.width * source.height * 3)): FloatArray {
		val plane = source.width * source.height
		for (y in 0 until source.height) {
			for (x in 0 until source.width) {
				val index = y * source.width + x
				val pixel = source[x, y]
				out[index] = ColorUtils.red(pixel) / 255f
				out[plane + index] = ColorUtils.green(pixel) / 255f
				out[2 * plane + index] = ColorUtils.blue(pixel) / 255f
			}
		}
		return out
	}

	/** Pack a mask into a single 0/1 channel. */
	fun maskToChannel(mask: BitMask, out: FloatArray = FloatArray(mask.width * mask.height)): FloatArray {
		for (index in out.indices) {
			out[index] = if (mask.data[index]) 1f else 0f
		}
		return out
	}

	/** Unpack a CHW plane (RGB, any range) into an ImageBuffer. */
	fun fromChw(data: FloatArray, width: Int, height: Int, range: OutputRange): ImageBuffer {
		val out = ImageBuffer(width, height)
		val plane = width * height
		for (y in 0 until height) {
			for (x in 0 until width) {
				val index = y * width + x
				val r = toByte(data[index], range)
				val g = toByte(data[plane + index], range)
				val b = toByte(data[2 * plane + index], range)
				out[x, y] = ColorUtils.rgb(r, g, b)
			}
		}
		return out
	}

	private fun toByte(value: Float, range: OutputRange): Int = when (range) {
		OutputRange.UNIT -> (value * 255f).toInt()
		OutputRange.BYTE -> value.toInt()
		OutputRange.SYMMETRIC -> (value * 127.5f + 127.5f).toInt()
	}.coerceIn(0, 255)

	/** Composite [patch] onto [base] only where [mask] is set. */
	fun blend(base: ImageBuffer, patch: ImageBuffer, mask: BitMask, originLeft: Int, originTop: Int) {
		for (y in 0 until mask.height) {
			val ty = originTop + y
			if (ty !in 0 until base.height) continue
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				val tx = originLeft + x
				if (tx !in 0 until base.width) continue
				base[tx, ty] = patch[x, y]
			}
		}
	}

	/**
	 * Splits a wide or tall region into overlapping square tiles so a 512px model can
	 * still handle a webtoon text column without stretching it to mush.
	 */
	fun planTiles(bounds: IntRect, modelSize: Int, maxTiles: Int = 8): List<IntRect> {
		val horizontal = bounds.width >= bounds.height
		val axis = if (horizontal) bounds.width else bounds.height
		val cross = if (horizontal) bounds.height else bounds.width
		if (axis <= modelSize * 2 || maxTiles <= 1) return listOf(square(bounds, modelSize))
		val tiles = ((axis + modelSize - 1) / modelSize).coerceIn(2, maxTiles)
		val step = axis.toFloat() / tiles
		// 60% overlap: enough for the network to see context across the seam.
		val length = (step * 1.6f).toInt().coerceAtLeast(cross).coerceAtMost(axis)
		val result = ArrayList<IntRect>(tiles)
		for (index in 0 until tiles) {
			val center = ((index + 0.5f) * step).toInt()
			val start = (center - length / 2).coerceIn(0, (axis - length).coerceAtLeast(0))
			val rect = if (horizontal) {
				IntRect(bounds.left + start, bounds.top, bounds.left + start + length, bounds.bottom)
			} else {
				IntRect(bounds.left, bounds.top + start, bounds.right, bounds.top + start + length)
			}
			result.add(square(rect, modelSize))
		}
		return result
	}

	/** Grows a rectangle to a square of side [size], keeping it inside [bounds] when possible. */
	private fun square(rect: IntRect, size: Int): IntRect {
		val side = maxOf(rect.width, rect.height, size)
		val cx = rect.centerX
		val cy = rect.centerY
		return IntRect(cx - side / 2, cy - side / 2, cx + (side + 1) / 2, cy + (side + 1) / 2)
	}
}
