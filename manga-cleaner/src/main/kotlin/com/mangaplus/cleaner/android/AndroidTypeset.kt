package com.mangaplus.cleaner.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.mangaplus.cleaner.core.ColorUtils
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.style.HorizontalAlign
import com.mangaplus.cleaner.typeset.FontSpec
import com.mangaplus.cleaner.typeset.TextMeasurer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Bitmap ⇄ ImageBuffer bridge. Everything heavy happens on the plain int array.
 */
object AndroidImageAdapter {

	fun toBuffer(bitmap: Bitmap): ImageBuffer {
		val width = bitmap.width
		val height = bitmap.height
		val pixels = IntArray(width * height)
		bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
		return ImageBuffer(width, height, pixels)
	}

	fun toBitmap(buffer: ImageBuffer, reuse: Bitmap? = null): Bitmap {
		val bitmap = if (reuse != null && reuse.width == buffer.width && reuse.height == buffer.height) {
			reuse
		} else {
			Bitmap.createBitmap(buffer.width, buffer.height, Bitmap.Config.ARGB_8888)
		}
		bitmap.setPixels(buffer.pixels, 0, buffer.width, 0, 0, buffer.width, buffer.height)
		return bitmap
	}
}

/**
 * Real text measurement using Android's text stack, which means correct Arabic
 * shaping (HarfBuzz), bidi reordering and line breaking.
 */
class AndroidTextMeasurer(
	private val typefaceProvider: (bold: Boolean) -> Typeface = { bold ->
		Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
	},
) : TextMeasurer {

	override fun measure(request: TextMeasurer.Request, fontSize: Float): TextMeasurer.Measured {
		val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
			textSize = fontSize
			typeface = typefaceProvider(request.bold)
			letterSpacing = if (fontSize > 0f) request.letterSpacingEm else 0f
		}
		if (request.vertical) {
			return measureVertical(request, paint)
		}
		val layout = buildLayout(
			text = request.text,
			paint = paint,
			width = max(8, request.maxWidth),
			lineSpacingMultiplier = request.lineSpacingMultiplier,
			isRtl = request.isRtl,
			align = Layout.Alignment.ALIGN_CENTER,
		)
		var widest = 0f
		for (line in 0 until layout.lineCount) {
			widest = max(widest, layout.getLineWidth(line))
		}
		return TextMeasurer.Measured(
			width = widest.toInt(),
			height = layout.height,
			lineCount = layout.lineCount,
		)
	}

	/** CJK vertical text: one glyph per line, stacked downwards. */
	private fun measureVertical(request: TextMeasurer.Request, paint: TextPaint): TextMeasurer.Measured {
		val columns = request.text.filterNot { it == '\n' }
		if (columns.isEmpty()) return TextMeasurer.Measured(0, 0, 0)
		var longest = 0f
		for (char in columns) {
			longest = max(longest, paint.measureText(char.toString()))
		}
		val lineHeight = fontSizeLineHeight(paint, request.lineSpacingMultiplier)
		return TextMeasurer.Measured(
			width = longest.toInt(),
			height = (lineHeight * columns.length).toInt(),
			lineCount = columns.length,
		)
	}

	internal fun buildLayout(
		text: String,
		paint: TextPaint,
		width: Int,
		lineSpacingMultiplier: Float,
		isRtl: Boolean,
		align: Layout.Alignment,
	): StaticLayout = StaticLayout.Builder
		.obtain(text, 0, text.length, paint, width)
		.setAlignment(align)
		.setTextDirection(if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
		.setLineSpacing(0f, lineSpacingMultiplier)
		.setIncludePad(false)
		.build()

	internal fun fontSizeLineHeight(paint: TextPaint, multiplier: Float): Float {
		val fm = paint.fontMetrics
		return (fm.descent - fm.ascent) * multiplier
	}
}

/**
 * Draws the lettering plan on top of the reconstructed page.
 *
 * Stroke/outline is drawn first (`Paint.Style.STROKE`) and the fill second, exactly like
 * a letterer would do; `letterSpacing`, alignment and RTL come from the measured style.
 */
class AndroidTypesetRenderer(
	private val typefaceProvider: (bold: Boolean) -> Typeface = { bold ->
		Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
	},
) {

	private val measurer = AndroidTextMeasurer(typefaceProvider)

	fun draw(canvas: Canvas, spec: FontSpec) {
		if (spec.text.isBlank()) return
		val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
			textSize = spec.fontSize
			typeface = typefaceProvider(spec.bold)
			letterSpacing = spec.letterSpacingEm
			color = spec.color
			textLocale = if (spec.isRtl) Locale.forLanguageTag("ar") else Locale.ENGLISH
		}
		val boxWidth = max(8, spec.box.width)
		val layout = measurer.buildLayout(
			text = spec.text,
			paint = paint,
			width = boxWidth,
			lineSpacingMultiplier = spec.lineSpacingMultiplier,
			isRtl = spec.isRtl,
			align = when (spec.align) {
				HorizontalAlign.START -> if (spec.isRtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
				HorizontalAlign.END -> if (spec.isRtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
				HorizontalAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
			},
		)
		canvas.save()
		canvas.translate(spec.box.left.toFloat(), spec.box.centerY - layout.height / 2f)
		if (spec.strokeWidth > 0f) {
			val strokePaint = TextPaint(paint).apply {
				style = Paint.Style.STROKE
				strokeWidth = spec.strokeWidth * 2f
				strokeJoin = Paint.Join.ROUND
				strokeCap = Paint.Cap.ROUND
				color = spec.strokeColor
			}
			// Rebuild the layout with the stroke paint so the outline follows the glyphs.
			val strokeLayout = measurer.buildLayout(
				text = spec.text,
				paint = strokePaint,
				width = boxWidth,
				lineSpacingMultiplier = spec.lineSpacingMultiplier,
				isRtl = spec.isRtl,
				align = layout.alignment,
			)
			strokeLayout.draw(canvas)
		}
		layout.draw(canvas)
		canvas.restore()
	}

	fun drawTo(bitmap: Bitmap, specs: List<FontSpec>) {
		val canvas = Canvas(bitmap)
		for (spec in specs) {
			draw(canvas, spec)
		}
	}

	/** Optional debug overlay: shows exactly which pixels the engine cleaned. */
	fun drawDebugMasks(canvas: Canvas, masks: List<com.mangaplus.cleaner.core.BitMask>) {
		val paint = Paint().apply {
			color = ColorUtils.rgb(255, 0, 128)
			alpha = 90
			style = Paint.Style.FILL
		}
		for (mask in masks) {
			val rect = RectF()
			for (y in 0 until mask.height) {
				for (x in 0 until mask.width) {
					if (!mask.data[y * mask.width + x]) continue
					if (mask[x - 1, y] && mask[x + 1, y] && mask[x, y - 1] && mask[x, y + 1]) continue
					rect.set(x.toFloat(), y.toFloat(), x + 1f, y + 1f)
					canvas.drawRect(rect, paint)
				}
			}
		}
	}

	internal fun clampFontSize(size: Float, maxHeight: Int): Float = min(size, maxHeight.toFloat())
}
