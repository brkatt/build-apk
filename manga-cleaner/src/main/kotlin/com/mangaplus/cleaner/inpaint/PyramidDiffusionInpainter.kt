package com.mangaplus.cleaner.inpaint

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import kotlin.math.sqrt

/**
 * Multiscale "push-pull" reconstruction followed by harmonic relaxation.
 *
 * How it works:
 * 1. the masked region is cropped together with a context ring;
 * 2. a Gaussian pyramid is built where masked pixels are "invalid";
 * 3. going up the pyramid every invalid pixel takes the weighted mean of valid
 *    neighbours (*push*), going back down the coarse solution seeds the finer level (*pull*);
 * 4. on the finest level a few Jacobi/SOR passes solve the Laplace equation inside the
 *    mask with the real surrounding pixels as Dirichlet boundary. The result continues
 *    the shading, gradients and paper tone of the bubble instead of a flat rectangle;
 * 5. the residual high frequency energy of the ring is measured and re-synthesised as
 *    low amplitude grain so the cleaned area matches the surrounding paper texture;
 * 6. completely flat regions are snapped to the exact ring colour (a pristine white bubble);
 * 7. only masked pixels are written back, with a one pixel feather to hide the seam.
 */
class PyramidDiffusionInpainter : InpaintingBackend {

	override val id: String = "diffusion-pyramid"

	override fun inpaint(image: ImageBuffer, mask: BitMask, options: InpaintOptions): ImageBuffer {
		val context = contextBounds(mask, options.contextPadding) ?: return image
		val crop = image.subImage(context)
		val cropMask = mask.crop(context)
		// Coordinates are crop-relative from here on, including the forbidden mask.
		val forbiddenCrop = options.forbidden?.crop(context)
		// Forbidden pixels (other text blocks) are unknown territory too: solving over them
		// prevents ink from bleeding into the hole as a grey halo.
		val unknown = if (forbiddenCrop != null) {
			cropMask.copy().apply { orInPlace(forbiddenCrop) }
		} else {
			cropMask
		}
		val filled = fillOnly(crop, cropMask, unknown, options.withForbidden(forbiddenCrop))
		val out = image.copy()
		out.blit(filled, context.left, context.top, cropMask)
		return out
	}

	/** Fills [mask] inside [crop] and returns the crop-sized result; never blits. */
	internal fun fillOnly(
		crop: ImageBuffer,
		mask: BitMask,
		unknown: BitMask = mask,
		options: InpaintOptions = InpaintOptions(),
	): ImageBuffer {
		val width = crop.width
		val height = crop.height
		val size = width * height
		val ring = ringStatistics(crop, mask, options.forbidden)

		val result = crop.copy()
		if (mask.isEmpty()) return result

		if (options.snapFlatAreas && ring.deviation <= options.flatThreshold) {
			// The bubble interior is a flat colour: restore it exactly.
			for (y in 0 until height) {
				for (x in 0 until width) {
					if (!mask.data[y * width + x]) continue
					result[x, y] = ring.medianColor
				}
			}
			feather(result, crop, mask, width, height)
			return result
		}

		// --- 1. pyramid push-pull -------------------------------------------------
		val pyramid = ArrayList<Level>()
		pyramid.add(Level.fromImage(crop, unknown))
		val maskLevels = ArrayList<BitMask>()
		maskLevels.add(unknown)
		while (pyramid.last().width > 8 && pyramid.last().height > 8 && pyramid.size < 8) {
			pyramid.add(pyramid.last().downsample())
			maskLevels.add(maskLevels.last().downsample())
		}

		// push: fill invalid pixels of the coarsest level with the valid mean
		val coarsest = pyramid.last()
		coarsest.fillInvalidFromValid()

		// pull: refine upwards
		for (levelIndex in pyramid.size - 2 downTo 0) {
			val level = pyramid[levelIndex]
			val coarse = pyramid[levelIndex + 1]
			level.pullFrom(coarse)
			level.relax(maskLevels[levelIndex].data, iterations = if (levelIndex == 0) options.maxIterations else 6)
		}

		val level0 = pyramid.first()
		for (y in 0 until height) {
			for (x in 0 until width) {
				if (!mask.data[y * width + x]) continue
				val index = y * width + x
				val color = level0.colorAt(index)
				// 2. grain matching the measured ring texture (bounded: paper grain is subtle)
				val grained = if (options.grain && ring.deviation in 2.5f..40f) {
					val amplitude = (ring.deviation * 0.5f * options.textureStrength).coerceAtMost(7f)
					applyDelta(color, hashNoise(x, y) * amplitude)
				} else {
					color
				}
				result[x, y] = grained
			}
		}

		feather(result, crop, mask, width, height)
		return result
	}

	/**
	 * Soft one-pixel transition between the reconstruction and the untouched pixels.
	 *
	 * The original is only blended back when it is close to the reconstruction. Blending
	 * blindly would paint the anti-aliased rim of the removed letters back in, which is
	 * exactly the "ghost outline" artefact.
	 */
	private fun feather(result: ImageBuffer, original: ImageBuffer, mask: BitMask, width: Int, height: Int) {
		for (y in 0 until height) {
			for (x in 0 until width) {
				if (!mask.data[y * width + x]) continue
				val nearEdge = !mask[x - 1, y] || !mask[x + 1, y] || !mask[x, y - 1] || !mask[x, y + 1]
				if (!nearEdge) continue
				val filledColor = result[x, y]
				val sourceColor = original[x, y]
				if (ColorUtils.distance(filledColor, sourceColor) > 24) continue
				result[x, y] = mix(filledColor, sourceColor, 0.25f)
			}
		}
	}

	private fun InpaintOptions.withForbidden(mask: BitMask?): InpaintOptions =
		if (mask == null) this else copy(forbidden = mask)

	private fun ringStatistics(crop: ImageBuffer, mask: BitMask, forbidden: BitMask? = null): RingStats {
		val narrow = ringStatisticsOnce(crop, mask, forbidden, 2)
		if (narrow.count >= 64) return narrow.stats
		val wide = ringStatisticsOnce(crop, mask, forbidden, 6)
		return if (wide.count > narrow.count) wide.stats else narrow.stats
	}

	private data class RingSample(val stats: RingStats, val count: Int)

	private fun ringStatisticsOnce(
		crop: ImageBuffer,
		mask: BitMask,
		forbidden: BitMask?,
		radius: Int,
	): RingSample {
		val colors = IntArray(4096)
		var count = 0
		var sum = 0.0
		var sumSq = 0.0
		val width = crop.width
		val height = crop.height
		for (y in 0 until height) {
			for (x in 0 until width) {
				if (mask.data[y * width + x]) continue
				if (forbidden != null && forbidden[x, y]) continue
				var nearMask = false
				for (dy in -radius..radius) {
					for (dx in -radius..radius) {
						if (mask[x + dx, y + dy]) {
							nearMask = true
							break
						}
					}
					if (nearMask) break
				}
				if (!nearMask) continue
				val color = crop[x, y]
				if (count < colors.size) colors[count] = color
				count++
				val l = ColorUtils.luminance(color).toDouble()
				sum += l
				sumSq += l * l
			}
		}
		if (count == 0) return RingSample(RingStats(0f, 255f, 0xFFFFFFFF.toInt()), 0)
		val mean = sum / count
		val variance = (sumSq / count) - mean * mean
		val deviation = if (variance <= 0.0) 0f else sqrt(variance).toFloat()
		return RingSample(
			RingStats(deviation, mean.toFloat(), ColorUtils.medianColor(colors, count.coerceAtMost(colors.size))),
			count,
		)
	}

	private fun mix(a: Int, b: Int, weightB: Float): Int {
		val wa = 1f - weightB
		val r = (ColorUtils.red(a) * wa + ColorUtils.red(b) * weightB).toInt()
		val g = (ColorUtils.green(a) * wa + ColorUtils.green(b) * weightB).toInt()
		val bl = (ColorUtils.blue(a) * wa + ColorUtils.blue(b) * weightB).toInt()
		return ColorUtils.rgb(ColorUtils.clamp(r), ColorUtils.clamp(g), ColorUtils.clamp(bl))
	}

	private fun applyDelta(color: Int, delta: Float): Int {
		val r = ColorUtils.clamp(ColorUtils.red(color) + delta.toInt())
		val g = ColorUtils.clamp(ColorUtils.green(color) + delta.toInt())
		val b = ColorUtils.clamp(ColorUtils.blue(color) + delta.toInt())
		return ColorUtils.rgb(r, g, b)
	}

	private fun hashNoise(x: Int, y: Int): Float {
		var h = x * 374761393 + y * 668265263
		h = (h xor (h shr 13)) * 1274126177
		h = h xor (h shr 16)
		return ((h and 0xFFFF).toFloat() / 32767.5f) - 1f
	}

	private data class RingStats(val deviation: Float, val mean: Float, val medianColor: Int)

	/** One pyramid level holding linear RGB + validity. */
	private class Level(
		val width: Int,
		val height: Int,
		val rgb: FloatArray,
		val valid: BooleanArray,
	) {

		fun colorAt(index: Int): Int {
			val o = index * 3
			return ColorUtils.rgb(
				ColorUtils.clamp(rgb[o].toInt()),
				ColorUtils.clamp(rgb[o + 1].toInt()),
				ColorUtils.clamp(rgb[o + 2].toInt()),
			)
		}

		fun fillInvalidFromValid() {
			var r = 0f
			var g = 0f
			var b = 0f
			var count = 0
			for (i in 0 until width * height) {
				if (!valid[i]) continue
				val o = i * 3
				r += rgb[o]
				g += rgb[o + 1]
				b += rgb[o + 2]
				count++
			}
			if (count == 0) return
			r /= count
			g /= count
			b /= count
			for (i in 0 until width * height) {
				if (valid[i]) continue
				val o = i * 3
				rgb[o] = r
				rgb[o + 1] = g
				rgb[o + 2] = b
			}
		}

		fun pullFrom(coarse: Level) {
			for (y in 0 until height) {
				for (x in 0 until width) {
					val index = y * width + x
					if (valid[index]) continue
					val cx = (x * coarse.width / width).coerceIn(0, coarse.width - 1)
					val cy = (y * coarse.height / height).coerceIn(0, coarse.height - 1)
					val cIndex = cy * coarse.width + cx
					val o = index * 3
					val c = cIndex * 3
					rgb[o] = coarse.rgb[c]
					rgb[o + 1] = coarse.rgb[c + 1]
					rgb[o + 2] = coarse.rgb[c + 2]
					valid[index] = true
				}
			}
		}

		/**
		 * In-place SOR relaxation solving the Laplace equation inside the masked area.
		 *
		 * Gauss-Seidel with over-relaxation (ω = 1.9) converges in a few dozen sweeps and,
		 * unlike plain Jacobi, cannot oscillate; values are clamped every step so a large hole
		 * can never leak black or white ringing into the reconstruction.
		 */
		fun relax(mask: BooleanArray, iterations: Int) {
			val omega = OMEGA
			for (iteration in 0 until iterations) {
				var maxDelta = 0f
				for (y in 1 until height - 1) {
					for (x in 1 until width - 1) {
						val index = y * width + x
						if (!mask[index]) continue
						val o = index * 3
						for (channel in 0 until 3) {
							val left = rgb[(index - 1) * 3 + channel]
							val right = rgb[(index + 1) * 3 + channel]
							val up = rgb[(index - width) * 3 + channel]
							val down = rgb[(index + width) * 3 + channel]
							val average = (left + right + up + down) * 0.25f
							val current = rgb[o + channel]
							val updated = (current + omega * (average - current)).coerceIn(0f, 255f)
							val delta = kotlin.math.abs(updated - current)
							if (delta > maxDelta) maxDelta = delta
							rgb[o + channel] = updated
						}
					}
				}
				if (maxDelta < 0.04f) break
			}
		}

		fun downsample(): Level {
			val halfW = maxOf(1, width / 2)
			val halfH = maxOf(1, height / 2)
			val out = Level(halfW, halfH, FloatArray(halfW * halfH * 3), BooleanArray(halfW * halfH))
			for (y in 0 until halfH) {
				for (x in 0 until halfW) {
					var r = 0f
					var g = 0f
					var b = 0f
					var count = 0
					for (dy in 0..1) {
						for (dx in 0..1) {
							val sx = x * 2 + dx
							val sy = y * 2 + dy
							if (sx >= width || sy >= height) continue
							val sIndex = sy * width + sx
							if (!valid[sIndex]) continue
							val o = sIndex * 3
							r += rgb[o]
							g += rgb[o + 1]
							b += rgb[o + 2]
							count++
						}
					}
					val index = y * halfW + x
					if (count > 0) {
						val o = index * 3
						out.rgb[o] = r / count
						out.rgb[o + 1] = g / count
						out.rgb[o + 2] = b / count
						out.valid[index] = true
					}
				}
			}
			return out
		}

		companion object {
			private const val OMEGA = 1.9f

			fun fromImage(image: ImageBuffer, mask: BitMask): Level {
				val width = image.width
				val height = image.height
				val rgb = FloatArray(width * height * 3)
				val valid = BooleanArray(width * height) { !mask.data[it] }
				for (y in 0 until height) {
					for (x in 0 until width) {
						val index = y * width + x
						val color = image[x, y]
						val o = index * 3
						rgb[o] = ColorUtils.red(color).toFloat()
						rgb[o + 1] = ColorUtils.green(color).toFloat()
						rgb[o + 2] = ColorUtils.blue(color).toFloat()
					}
				}
				return Level(width, height, rgb, valid)
			}
		}
	}

	private fun BitMask.downsample(): BitMask {
		val halfW = maxOf(1, width / 2)
		val halfH = maxOf(1, height / 2)
		val out = BitMask(halfW, halfH)
		for (y in 0 until halfH) {
			for (x in 0 until halfW) {
				val set = this[x * 2, y * 2] || this[x * 2 + 1, y * 2] || this[x * 2, y * 2 + 1] || this[x * 2 + 1, y * 2 + 1]
				out.data[y * halfW + x] = set
			}
		}
		return out
	}
}
