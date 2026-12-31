package com.mangaplus.cleaner.core

/**
 * Integer rectangle, [right] and [bottom] are exclusive.
 */
data class IntRect(
	val left: Int,
	val top: Int,
	val right: Int,
	val bottom: Int,
) {

	val width: Int get() = right - left
	val height: Int get() = bottom - top
	val area: Int get() = if (isEmpty) 0 else width * height
	val isEmpty: Boolean get() = right <= left || bottom <= top
	val centerX: Int get() = left + width / 2
	val centerY: Int get() = top + height / 2
	val longestSide: Int get() = maxOf(width, height)
	val shortestSide: Int get() = minOf(width, height)
	val aspectRatio: Float get() = if (isEmpty) 0f else width.toFloat() / height.toFloat()

	fun contains(x: Int, y: Int): Boolean = x >= left && x < right && y >= top && y < bottom

	fun contains(other: IntRect): Boolean =
		!other.isEmpty && other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom

	fun inflate(dx: Int, dy: Int = dx): IntRect =
		IntRect(left - dx, top - dy, right + dx, bottom + dy)

	fun inflateRelative(fx: Float, fy: Float = fx): IntRect {
		val dx = (width * fx).toInt()
		val dy = (height * fy).toInt()
		return IntRect(left - dx, top - dy, right + dx, bottom + dy)
	}

	fun inset(dx: Int, dy: Int = dx): IntRect =
		IntRect(left + dx, top + dy, right - dx, bottom - dy)

	fun intersect(other: IntRect): IntRect = IntRect(
		left = maxOf(left, other.left),
		top = maxOf(top, other.top),
		right = minOf(right, other.right),
		bottom = minOf(bottom, other.bottom),
	)

	fun union(other: IntRect): IntRect {
		if (isEmpty) return other
		if (other.isEmpty) return this
		return IntRect(
			left = minOf(left, other.left),
			top = minOf(top, other.top),
			right = maxOf(right, other.right),
			bottom = maxOf(bottom, other.bottom),
		)
	}

	fun clip(width: Int, height: Int): IntRect = IntRect(
		left = left.coerceIn(0, width),
		top = top.coerceIn(0, height),
		right = right.coerceIn(0, width),
		bottom = bottom.coerceIn(0, height),
	)

	fun clampInside(bounds: IntRect): IntRect {
		val w = minOf(width, bounds.width)
		val h = minOf(height, bounds.height)
		val l = left.coerceIn(bounds.left, bounds.right - w)
		val t = top.coerceIn(bounds.top, bounds.bottom - h)
		return IntRect(l, t, l + w, t + h)
	}

	override fun toString(): String = "[$left,$top-$right,$bottom ${width}x$height]"

	companion object {
		val EMPTY = IntRect(0, 0, 0, 0)

		fun ofSize(width: Int, height: Int): IntRect = IntRect(0, 0, width, height)
	}
}

/**
 * Immutable-ish ARGB image container used by the whole engine.
 *
 * Everything algorithmically heavy works on this plain pixel array, never on
 * `android.graphics.Bitmap`, so the core is unit testable on the JVM and can be
 * reused from a background service or a native binding.
 */
class ImageBuffer(
	val width: Int,
	val height: Int,
	val pixels: IntArray,
) {

	init {
		require(width > 0 && height > 0) { "ImageBuffer must not be empty" }
		require(pixels.size >= width * height) { "Pixel array is too small: ${pixels.size} < ${width * height}" }
	}

	constructor(width: Int, height: Int) : this(width, height, IntArray(width * height))

	val bounds: IntRect get() = IntRect.ofSize(width, height)
	val size: Int get() = width * height

	operator fun get(x: Int, y: Int): Int = pixels[y * width + x]

	operator fun set(x: Int, y: Int, color: Int) {
		pixels[y * width + x] = color
	}

	fun getOrNull(x: Int, y: Int): Int? =
		if (x in 0 until width && y in 0 until height) pixels[y * width + x] else null

	fun copy(): ImageBuffer = ImageBuffer(width, height, pixels.copyOf(width * height))

	fun luminanceAt(x: Int, y: Int): Int = ColorUtils.luminance(pixels[y * width + x])

	fun subImage(rect: IntRect): ImageBuffer {
		val r = rect.intersect(bounds)
		val out = ImageBuffer(maxOf(1, r.width), maxOf(1, r.height))
		for (y in 0 until out.height) {
			val srcRow = (r.top + y) * width + r.left
			System.arraycopy(pixels, srcRow, out.pixels, y * out.width, out.width)
		}
		return out
	}

	/** Copies [source] into this image at the given offset, optionally restricted by [mask]. */
	fun blit(source: ImageBuffer, offsetX: Int, offsetY: Int, mask: BitMask? = null) {
		val startX = maxOf(0, -offsetX)
		val startY = maxOf(0, -offsetY)
		val endX = minOf(source.width, width - offsetX)
		val endY = minOf(source.height, height - offsetY)
		if (endX <= startX || endY <= startY) return
		for (y in startY until endY) {
			val dstRow = (offsetY + y) * width + offsetX
			val srcRow = y * source.width
			if (mask == null) {
				System.arraycopy(source.pixels, srcRow + startX, pixels, dstRow + startX, endX - startX)
			} else {
				for (x in startX until endX) {
					if (mask[x, y]) {
						pixels[dstRow + x] = source.pixels[srcRow + x]
					}
				}
			}
		}
	}

	fun fill(rect: IntRect, color: Int) {
		val r = rect.intersect(bounds)
		for (y in r.top until r.bottom) {
			val row = y * width
			for (x in r.left until r.right) {
				pixels[row + x] = color
			}
		}
	}
}

/**
 * Simple bit mask over an image. `true` means "affected" (text to remove / area of interest).
 */
class BitMask(
	val width: Int,
	val height: Int,
	val data: BooleanArray = BooleanArray(width * height),
) {

	val bounds: IntRect get() = IntRect.ofSize(width, height)

	operator fun get(x: Int, y: Int): Boolean =
		x in 0 until width && y in 0 until height && data[y * width + x]

	operator fun set(x: Int, y: Int, value: Boolean) {
		if (x in 0 until width && y in 0 until height) {
			data[y * width + x] = value
		}
	}

	fun isSetUnchecked(x: Int, y: Int): Boolean = data[y * width + x]

	fun setUnchecked(x: Int, y: Int, value: Boolean) {
		data[y * width + x] = value
	}

	fun count(): Int {
		var n = 0
		for (value in data) if (value) n++
		return n
	}

	fun isEmpty(): Boolean = data.none { it }

	fun clear() = data.fill(false)

	fun copy(): BitMask = BitMask(width, height, data.copyOf())

	fun orInPlace(other: BitMask) {
		val n = minOf(data.size, other.data.size)
		for (i in 0 until n) {
			if (other.data[i]) data[i] = true
		}
	}

	fun andInPlace(other: BitMask) {
		val n = minOf(data.size, other.data.size)
		for (i in 0 until n) {
			if (!other.data[i]) data[i] = false
		}
	}

	fun invertInPlace() {
		for (i in data.indices) data[i] = !data[i]
	}

	/** Bounding box of all set pixels, or null when the mask is empty. */
	fun contentBounds(): IntRect? {
		var left = width
		var top = height
		var right = -1
		var bottom = -1
		for (y in 0 until height) {
			val row = y * width
			for (x in 0 until width) {
				if (data[row + x]) {
					if (x < left) left = x
					if (x > right) right = x
					if (y < top) top = y
					if (y > bottom) bottom = y
				}
			}
		}
		return if (right < 0) null else IntRect(left, top, right + 1, bottom + 1)
	}

	fun crop(rect: IntRect): BitMask {
		val r = rect.intersect(bounds)
		val out = BitMask(maxOf(1, r.width), maxOf(1, r.height))
		for (y in 0 until out.height) {
			for (x in 0 until out.width) {
				out.data[y * out.width + x] = this[r.left + x, r.top + y]
			}
		}
		return out
	}

	fun blit(source: BitMask, offsetX: Int, offsetY: Int) {
		for (y in 0 until source.height) {
			for (x in 0 until source.width) {
				if (source.data[y * source.width + x]) {
					this[offsetX + x, offsetY + y] = true
				}
			}
		}
	}
}

object ColorUtils {

	@Suppress("MagicNumber")
	fun luminance(color: Int): Int {
		val r = (color shr 16) and 0xFF
		val g = (color shr 8) and 0xFF
		val b = color and 0xFF
		return (r * 299 + g * 587 + b * 114) / 1000
	}

	fun alpha(color: Int): Int = (color ushr 24) and 0xFF

	fun rgb(r: Int, g: Int, b: Int): Int =
		(0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

	fun red(color: Int): Int = (color shr 16) and 0xFF
	fun green(color: Int): Int = (color shr 8) and 0xFF
	fun blue(color: Int): Int = color and 0xFF

	fun clamp(value: Int): Int = when {
		value < 0 -> 0
		value > 255 -> 255
		else -> value
	}

	fun distance(a: Int, b: Int): Int {
		val dr = red(a) - red(b)
		val dg = green(a) - green(b)
		val db = blue(a) - blue(b)
		return kotlin.math.abs(dr) + kotlin.math.abs(dg) + kotlin.math.abs(db)
	}

	/** Contrast ratio between two colors, 1..21. */
	fun contrastRatio(a: Int, b: Int): Float {
		val la = relativeLuminance(a)
		val lb = relativeLuminance(b)
		val lighter = maxOf(la, lb)
		val darker = minOf(la, lb)
		return (lighter + 0.05f) / (darker + 0.05f)
	}

	private fun relativeLuminance(color: Int): Float {
		fun channel(c: Int): Float {
			val s = c / 255f
			return if (s <= 0.03928f) s / 12.92f else Math.pow(((s + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
		}
		return 0.2126f * channel(red(color)) + 0.7152f * channel(green(color)) + 0.0722f * channel(blue(color))
	}

	fun medianColor(colors: IntArray, count: Int = colors.size): Int {
		if (count <= 0) return 0xFFFFFFFF.toInt()
		val r = IntArray(count)
		val g = IntArray(count)
		val b = IntArray(count)
		for (i in 0 until count) {
			val c = colors[i]
			r[i] = red(c)
			g[i] = green(c)
			b[i] = blue(c)
		}
		r.sort()
		g.sort()
		b.sort()
		val mid = count / 2
		return rgb(r[mid], g[mid], b[mid])
	}

	fun averageColor(colors: IntArray, count: Int = colors.size): Int {
		if (count <= 0) return 0xFF000000.toInt()
		var r = 0L
		var g = 0L
		var b = 0L
		for (i in 0 until count) {
			val c = colors[i]
			r += red(c)
			g += green(c)
			b += blue(c)
		}
		return rgb((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
	}
}

/**
 * Summed-area table used for O(1) local statistics (mean / standard deviation),
 * the backbone of the adaptive text thresholding.
 */
class IntegralImage(
	val width: Int,
	val height: Int,
) {

	private val stride = width + 1
	private val sums = LongArray(stride * (height + 1))

	fun add(x: Int, y: Int, value: Long) {
		sums[(y + 1) * stride + (x + 1)] = value
	}

	fun build() {
		for (y in 0 until height) {
			var rowSum = 0L
			val rowOffset = (y + 1) * stride
			val prevOffset = y * stride
			for (x in 0 until width) {
				rowSum += sums[rowOffset + x + 1]
				sums[rowOffset + x + 1] = sums[prevOffset + x + 1] + rowSum
			}
		}
	}

	/** Sum over the inclusive-exclusive rectangle. */
	fun sum(rect: IntRect): Long {
		val l = rect.left.coerceIn(0, width)
		val t = rect.top.coerceIn(0, height)
		val r = rect.right.coerceIn(0, width)
		val b = rect.bottom.coerceIn(0, height)
		if (r <= l || b <= t) return 0
		return sums[b * stride + r] - sums[t * stride + r] - sums[b * stride + l] + sums[t * stride + l]
	}

	fun mean(rect: IntRect): Float {
		val a = rect.area
		return if (a <= 0) 0f else sum(rect).toFloat() / a
	}

	companion object {

		fun ofLuminance(image: ImageBuffer): IntegralImage {
			val ii = IntegralImage(image.width, image.height)
			for (y in 0 until image.height) {
				for (x in 0 until image.width) {
					ii.add(x, y, ColorUtils.luminance(image[x, y]).toLong())
				}
			}
			ii.build()
			return ii
		}

		fun ofLuminanceSquared(image: ImageBuffer): IntegralImage {
			val ii = IntegralImage(image.width, image.height)
			for (y in 0 until image.height) {
				for (x in 0 until image.width) {
					val l = ColorUtils.luminance(image[x, y]).toLong()
					ii.add(x, y, l * l)
				}
			}
			ii.build()
			return ii
		}
	}
}

/** Local window statistics helper built on two integral images. */
class LocalStats(
	private val sums: IntegralImage,
	private val squares: IntegralImage,
	val width: Int,
	val height: Int,
) {

	fun meanAt(x: Int, y: Int, radius: Int): Float {
		val rect = window(x, y, radius)
		return sums.mean(rect)
	}

	fun stdAt(x: Int, y: Int, radius: Int): Float {
		val rect = window(x, y, radius)
		val area = rect.area
		if (area <= 0) return 0f
		val mean = sums.sum(rect).toDouble() / area
		val meanSq = squares.sum(rect).toDouble() / area
		val variance = meanSq - mean * mean
		return if (variance <= 0.0) 0f else kotlin.math.sqrt(variance).toFloat()
	}

	private fun window(x: Int, y: Int, radius: Int): IntRect = IntRect(
		(x - radius).coerceAtLeast(0),
		(y - radius).coerceAtLeast(0),
		(x + radius + 1).coerceAtMost(width),
		(y + radius + 1).coerceAtMost(height),
	)

	companion object {
		fun of(image: ImageBuffer): LocalStats = LocalStats(
			sums = IntegralImage.ofLuminance(image),
			squares = IntegralImage.ofLuminanceSquared(image),
			width = image.width,
			height = image.height,
		)
	}
}
