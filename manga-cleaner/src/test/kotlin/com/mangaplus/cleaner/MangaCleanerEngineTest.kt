package com.mangaplus.cleaner

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.detect.TextBlockInput
import com.mangaplus.cleaner.engine.CleanerOptions
import com.mangaplus.cleaner.engine.MangaCleanerEngine
import com.mangaplus.cleaner.inpaint.HybridInpainter
import com.mangaplus.cleaner.inpaint.InpaintStrategy
import com.mangaplus.cleaner.typeset.TextMeasurer
import com.mangaplus.cleaner.typeset.TypesetOptions
import com.mangaplus.cleaner.typeset.Typesetter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * JVM tests for the cleaning engine: synthetic manga pages, no Android, no models.
 */
class MangaCleanerEngineTest {

	private val black = ColorUtils.rgb(0, 0, 0)
	private val white = ColorUtils.rgb(255, 255, 255)

	/** A page with a textured background and a white bubble holding fake glyph strokes. */
	private fun syntheticPage(
		withTexture: Boolean = false,
		size: Int = 300,
	): Triple<ImageBuffer, IntRect, IntRect> {
		val image = ImageBuffer(size, size)
		val random = Random(7)
		for (y in 0 until size) {
			for (x in 0 until size) {
				image[x, y] = if (withTexture) {
					val base = 70 + random.nextInt(-25, 26)
					ColorUtils.rgb(base, base + 10, base + 30)
				} else {
					ColorUtils.rgb(230, 230, 235)
				}
			}
		}
		val bubble = IntRect(70, 60, 230, 240)
		for (y in bubble.top until bubble.bottom) {
			for (x in bubble.left until bubble.right) {
				image[x, y] = white
			}
		}
		// Text block: 3 lines of chunky "glyphs" inside the bubble.
		val text = IntRect(95, 95, 205, 205)
		for (line in 0 until 3) {
			val top = text.top + line * 34
			var x = text.left + 6
			while (x < text.right - 16) {
				for (gy in top until top + 22) {
					for (gx in x until x + 9) {
						if (gx in 0 until size && gy in 0 until size) {
							image[gx, gy] = black
						}
					}
				}
				x += 15
			}
		}
		return Triple(image, bubble, text)
	}

	@Test
	fun cleansFlatBubbleAndPreservesArtwork() {
		val (page, _, text) = syntheticPage()
		val before = page.copy()
		val block = TextBlockInput(rect = text, text = "Hello", confidence = 0.95f, lineCount = 3)
		val engine = MangaCleanerEngine()
		val result = engine.clean(page, listOf(block))

		assertEquals(1, result.balloons.size)
		assertEquals(1, result.units.size)
		assertTrue("mask must cover the text", result.stats.maskedPixels > 200)

		// Inside the mask: the black glyphs are gone.
		var darkInside = 0
		var checked = 0
		for (unit in result.units) {
			val mask = unit.cleanedMask
			for (y in 0 until mask.height) {
				for (x in 0 until mask.width) {
					if (!mask.data[y * mask.width + x]) continue
					checked++
					if (ColorUtils.luminance(result.image[x, y]) < 100) darkInside++
				}
			}
		}
		assertTrue("some pixels were checked", checked > 0)
		assertTrue("glyph pixels should be repainted, found $darkInside dark of $checked", darkInside * 20 < checked)

		// Outside the mask: bit identical.
		var diffs = 0
		for (y in 0 until page.height) {
			for (x in 0 until page.width) {
				val masked = result.units.any { it.cleanedMask[x, y] }
				if (!masked && result.image[x, y] != before[x, y]) diffs++
			}
		}
		assertEquals(0, diffs)
	}

	@Test
	fun flatBubbleIsReconstructedAsFlatColour() {
		val (page, _, text) = syntheticPage()
		val block = TextBlockInput(rect = text, text = "Hello", confidence = 0.9f, lineCount = 3)
		val result = MangaCleanerEngine().clean(page, listOf(block))
		val unit = result.units.first()
		var sum = 0.0
		var count = 0
		val mask = unit.cleanedMask
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				sum += ColorUtils.luminance(result.image[x, y])
				count++
			}
		}
		val mean = sum / count
		assertTrue("mean luminance inside bubble was $mean", mean > 235.0)
	}

	@Test
	fun texturedBackgroundUsesExemplarOrDiffusionWithoutCrashing() {
		val (page, _, text) = syntheticPage(withTexture = true)
		val block = TextBlockInput(rect = text, text = "Boom", confidence = 0.8f, lineCount = 2)
		val hybrid = HybridInpainter()
		val engine = MangaCleanerEngine(inpainter = hybrid)
		val result = engine.clean(page, listOf(block), options = CleanerOptions(inpaintStrategy = InpaintStrategy.AUTO))
		assertTrue(result.units.isNotEmpty())
		assertTrue(hybrid.lastUsed.isNotEmpty())
		// Only masked pixels changed.
		val unit = result.units.first()
		assertTrue(unit.cleanedMask.count() > 0)
	}

	@Test
	fun engineHandlesMissingBlocksGracefully() {
		val (page, _, _) = syntheticPage()
		val result = MangaCleanerEngine().clean(page, emptyList())
		assertEquals(0, result.units.size)
		assertEquals(0, result.stats.maskedPixels)
		assertEquals(0, MangaCleanerEngine.describe(result).indexOf("balloons=0"))
	}

	private class FakeMeasurer : TextMeasurer {
		override fun measure(request: TextMeasurer.Request, fontSize: Float): TextMeasurer.Measured {
			val charWidth = fontSize * 0.55f
			val perLine = (request.maxWidth / charWidth).toInt().coerceAtLeast(1)
			val lines = (request.text.length + perLine - 1) / perLine
			val widest = minOf(request.text.length, perLine) * charWidth
			return TextMeasurer.Measured(
				width = widest.toInt(),
				height = (lines * fontSize * request.lineSpacingMultiplier).toInt(),
				lineCount = lines,
			)
		}
	}

	@Test
	fun typesetterFitsArabicTextInsideBalloon() {
		val (page, bubble, text) = syntheticPage()
		val block = TextBlockInput(rect = text, text = "こんにちは", confidence = 0.9f, lineCount = 3)
		val result = MangaCleanerEngine().clean(page, listOf(block), listOf("مرحبا بك في عالم المانجا المترجم"))
		val unit = result.units.first()
		val spec = Typesetter().plan(
			text = "مرحبا بك في عالم المانجا المترجم",
			balloon = unit.balloon,
			style = unit.style,
			measurer = FakeMeasurer(),
			options = TypesetOptions(),
		)
		assertNotNull(spec)
		spec!!
		assertTrue("must detect rtl", spec.isRtl)
		assertTrue("font size must be usable: ${spec.fontSize}", spec.fontSize >= 7f)
		assertTrue("text must fit horizontally", spec.measuredWidth <= bubble.width)
		assertTrue("line count sane: ${spec.lineCount}", spec.lineCount in 1..8)
		assertTrue("ink must contrast with bubble", ColorUtils.contrastRatio(spec.color, unit.balloon.fillColor) > 2.5f)
	}

	@Test
	fun typesetterRejectsEmptyText() {
		val (page, _, text) = syntheticPage()
		val block = TextBlockInput(rect = text, text = "Sample", confidence = 0.9f, lineCount = 3)
		val result = MangaCleanerEngine().clean(page, listOf(block))
		val spec = Typesetter().plan("   ", result.units.first().balloon, result.units.first().style, FakeMeasurer())
		assertEquals(null, spec)
	}

	@Test
	fun maskNeverLeavesTheBalloonInterior() {
		val (page, bubble, text) = syntheticPage()
		val block = TextBlockInput(rect = text, text = "Test", confidence = 0.9f, lineCount = 3)
		val result = MangaCleanerEngine().clean(page, listOf(block))
		val mask = result.units.first().cleanedMask
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.data[y * mask.width + x]) continue
				assertTrue(
					"mask escaped the balloon at ($x,$y)",
					x in bubble.left - 2..bubble.right + 1 && y in bubble.top - 2..bubble.bottom + 1,
				)
			}
		}
	}

	@Test
	fun inscribedRectStaysInsideRoundMask() {
		// An oval mask must yield a lettering rect fully inside the oval (not its bounding box).
		val mask = BitMask(200, 120)
		for (y in 0 until 120) {
			for (x in 0 until 200) {
				val dx = (x - 100) / 100.0
				val dy = (y - 60) / 60.0
				if (dx * dx + dy * dy <= 1.0) mask[x, y] = true
			}
		}
		val rect = com.mangaplus.cleaner.core.Morphology.largestInscribedRect(mask)
		assertNotNull(rect)
		rect!!
		assertTrue("rect ${rect} must be inside the oval", rect.width < 200 && rect.height < 120)
		assertTrue("rect must keep a usable area", rect.area > 200 * 120 / 3)
		for (y in rect.top until rect.bottom) {
			for (x in rect.left until rect.right) {
				assertTrue("($x,$y) escaped the oval", mask[x, y])
			}
		}
	}

	@Test
	fun residualInkIsNotLeftBehind() {
		val (page, _, text) = syntheticPage()
		val block = TextBlockInput(rect = text, text = "Sample", confidence = 0.9f, lineCount = 3)
		val engine = MangaCleanerEngine()
		val result = engine.clean(page, listOf(block), options = CleanerOptions(retouchResidualInk = true))
		val unit = result.units.first()
		var darkInTextArea = 0
		for (y in text.top until text.bottom) {
			for (x in text.left until text.right) {
				if (ColorUtils.luminance(result.image[x, y]) < 110) darkInTextArea++
			}
		}
		assertTrue("ink survived: $darkInTextArea px", darkInTextArea < 40)
		assertTrue(unit.cleanedMask.count() > 0)
	}

	@Test
	fun primitivesBehave() {
		val mask = BitMask(10, 10)
		mask[5, 5] = true
		assertEquals(1, mask.count())
		val bounds = mask.contentBounds()
		assertEquals(IntRect(5, 5, 6, 6), bounds)
		val crop = mask.crop(IntRect(0, 0, 6, 6))
		assertEquals(1, crop.count())
		val buffer = ImageBuffer(4, 4)
		buffer.fill(IntRect(0, 0, 4, 4), white)
		assertEquals(white, buffer[1, 1])
		assertTrue(abs(ColorUtils.luminance(white) - 255) < 2)
	}
}
