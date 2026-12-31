package com.mangaplus.cleaner.core

/**
 * Minimal binary morphology + connected component analysis.
 *
 * Small square/disk kernels are used on purpose: they run in pure Kotlin with no
 * native dependency and are fast enough for a 2K manga page (masks are sparse).
 */
object Morphology {

	fun dilate(mask: BitMask, radius: Int): BitMask {
		if (radius <= 0) return mask.copy()
		val out = BitMask(mask.width, mask.height)
		val offsets = diskOffsets(radius)
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				for (i in offsets.indices step 2) {
					val nx = x + offsets[i]
					val ny = y + offsets[i + 1]
					if (nx in 0 until mask.width && ny in 0 until mask.height) {
						out.data[ny * mask.width + nx] = true
					}
				}
			}
		}
		return out
	}

	fun erode(mask: BitMask, radius: Int): BitMask {
		if (radius <= 0) return mask.copy()
		val out = BitMask(mask.width, mask.height)
		val offsets = diskOffsets(radius)
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				var keep = true
				for (i in offsets.indices step 2) {
					val nx = x + offsets[i]
					val ny = y + offsets[i + 1]
					if (nx !in 0 until mask.width || ny !in 0 until mask.height || !mask.data[ny * mask.width + nx]) {
						keep = false
						break
					}
				}
				if (keep) out.data[y * mask.width + x] = true
			}
		}
		return out
	}

	fun close(mask: BitMask, radius: Int): BitMask = erode(dilate(mask, radius), radius)

	fun open(mask: BitMask, radius: Int): BitMask = dilate(erode(mask, radius), radius)

	/** Erodes only inside the image, treating the outside as "set" so borders are not chewed away. */
	fun erodeClamped(mask: BitMask, radius: Int): BitMask {
		if (radius <= 0) return mask.copy()
		val out = BitMask(mask.width, mask.height)
		val offsets = diskOffsets(radius)
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				var keep = true
				for (i in offsets.indices step 2) {
					val nx = x + offsets[i]
					val ny = y + offsets[i + 1]
					if (nx !in 0 until mask.width || ny !in 0 until mask.height) continue
					if (!mask.data[ny * mask.width + nx]) {
						keep = false
						break
					}
				}
				if (keep) out.data[y * mask.width + x] = true
			}
		}
		return out
	}

	/**
	 * Fills the holes of a region: pixels enclosed by [mask] but not part of it.
	 *
	 * Bubble interiors are grown by tracking background colour, which naturally leaves the
	 * letters as holes. Those holes must belong to the balloon too, otherwise the text mask
	 * (dilated glyphs AND interior) would drop exactly the glyph cores we want to erase.
	 */
	fun fillHoles(mask: BitMask): BitMask {
		val width = mask.width
		val height = mask.height
		val outside = BooleanArray(width * height)
		val queue = IntArray(width * height)
		var head = 0
		var tail = 0

		fun enqueue(index: Int) {
			if (!mask.data[index] && !outside[index]) {
				outside[index] = true
				queue[tail++] = index
			}
		}

		for (x in 0 until width) {
			enqueue(x)
			enqueue((height - 1) * width + x)
		}
		for (y in 0 until height) {
			enqueue(y * width)
			enqueue(y * width + width - 1)
		}
		while (head < tail) {
			val index = queue[head++]
			val x = index % width
			val y = index / width
			if (x > 0) enqueue(index - 1)
			if (x < width - 1) enqueue(index + 1)
			if (y > 0) enqueue(index - width)
			if (y < height - 1) enqueue(index + width)
		}

		val out = BitMask(width, height)
		for (index in 0 until width * height) {
			out.data[index] = mask.data[index] || !outside[index]
		}
		return out
	}

	/**
	 * Largest axis-aligned rectangle fully contained in [mask] (maximal rectangle in a
	 * histogram, one pass per row, O(width · height)).
	 *
	 * Balloons are round, so the *bounding box* of the interior is a bad lettering area:
	 * Arabic text laid out in it would spill over the outline. The inscribed rectangle is
	 * the largest area a typesetter can actually use.
	 */
	fun largestInscribedRect(mask: BitMask): IntRect? {
		val width = mask.width
		val height = mask.height
		val heights = IntArray(width)
		val stack = IntArray(width + 1)
		var bestArea = 0
		var bestLeft = 0
		var bestTop = 0
		var bestRight = 0
		var bestBottom = 0
		for (y in 0 until height) {
			for (x in 0 until width) {
				heights[x] = if (mask.data[y * width + x]) heights[x] + 1 else 0
			}
			var top = 0
			for (x in 0..width) {
				val current = if (x < width) heights[x] else 0
				while (top > 0 && heights[stack[top - 1]] >= current) {
					val index = stack[--top]
					val barHeight = heights[index]
					val left = if (top > 0) stack[top - 1] + 1 else 0
					val area = barHeight * (x - left)
					if (area > bestArea) {
						bestArea = area
						bestLeft = left
						bestRight = x
						bestTop = y - barHeight + 1
						bestBottom = y + 1
					}
				}
				if (x < width) {
					stack[top++] = x
				}
			}
		}
		return if (bestArea > 0) IntRect(bestLeft, bestTop, bestRight, bestBottom) else null
	}

	private fun diskOffsets(radius: Int): IntArray {
		val list = ArrayList<Int>((radius * 2 + 1) * (radius * 2 + 1) * 2)
		val r2 = radius * radius
		for (dy in -radius..radius) {
			for (dx in -radius..radius) {
				if (dx * dx + dy * dy <= r2) {
					list.add(dx)
					list.add(dy)
				}
			}
		}
		return list.toIntArray()
	}
}

/** A connected component (8-connectivity) of a binary mask. */
data class MaskComponent(
	val label: Int,
	val area: Int,
	val bounds: IntRect,
	val centerX: Float,
	val centerY: Float,
) {
	val fillRatio: Float get() = if (bounds.area == 0) 0f else area.toFloat() / bounds.area
}

class LabeledComponents(
	val labels: IntArray,
	val components: List<MaskComponent>,
	val width: Int,
	val height: Int,
) {

	fun labelAt(x: Int, y: Int): Int {
		if (x !in 0 until width || y !in 0 until height) return 0
		return labels[y * width + x]
	}
}

object ConnectedComponents {

	/**
	 * Labels the mask with 8-connectivity. Label 0 means "not set".
	 */
	fun label(mask: BitMask, minArea: Int = 1): LabeledComponents {
		val width = mask.width
		val height = mask.height
		val labels = IntArray(width * height)
		val components = ArrayList<MaskComponent>()
		val stack = IntArray(width * height)
		var nextLabel = 1
		for (y in 0 until height) {
			for (x in 0 until width) {
				val index = y * width + x
				if (!mask.data[index] || labels[index] != 0) continue
				var top = 0
				stack[top++] = index
				labels[index] = nextLabel
				var area = 0
				var left = x
				var right = x
				var minY = y
				var maxY = y
				var sumX = 0L
				var sumY = 0L
				while (top > 0) {
					val current = stack[--top]
					val cy = current / width
					val cx = current - cy * width
					area++
					sumX += cx
					sumY += cy
					if (cx < left) left = cx
					if (cx > right) right = cx
					if (cy < minY) minY = cy
					if (cy > maxY) maxY = cy
					for (dy in -1..1) {
						val ny = cy + dy
						if (ny < 0 || ny >= height) continue
						for (dx in -1..1) {
							if (dx == 0 && dy == 0) continue
							val nx = cx + dx
							if (nx < 0 || nx >= width) continue
							val nIndex = ny * width + nx
							if (mask.data[nIndex] && labels[nIndex] == 0) {
								labels[nIndex] = nextLabel
								stack[top++] = nIndex
							}
						}
					}
				}
				if (area >= minArea) {
					components.add(
						MaskComponent(
							label = nextLabel,
							area = area,
							bounds = IntRect(left, minY, right + 1, maxY + 1),
							centerX = sumX.toFloat() / area,
							centerY = sumY.toFloat() / area,
						),
					)
				} else {
					for (i in 0 until width * height) {
						if (labels[i] == nextLabel) labels[i] = 0
					}
				}
				nextLabel++
			}
		}
		return LabeledComponents(labels, components, width, height)
	}

	/** Keeps only the pixels of components that satisfy [predicate]. */
	fun filter(mask: BitMask, minArea: Int = 1, predicate: (MaskComponent) -> Boolean): BitMask {
		val labeled = label(mask, minArea)
		val keep = HashSet<Int>()
		for (component in labeled.components) {
			if (predicate(component)) {
				keep.add(component.label)
			}
		}
		val out = BitMask(mask.width, mask.height)
		for (i in mask.data.indices) {
			val label = labeled.labels[i]
			if (label != 0 && keep.contains(label)) {
				out.data[i] = true
			}
		}
		return out
	}
}
