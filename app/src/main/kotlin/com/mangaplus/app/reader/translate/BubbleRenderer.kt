package com.mangaplus.app.reader.translate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.mangaplus.app.R
import javax.inject.Inject

/**
 * Draws the translated text over the speech bubbles of the original page.
 *
 * Each detected text block is covered with a rounded translucent plate and the
 * translation is written on top of it, auto-shrunk until it fits the original area.
 */
class BubbleRenderer @Inject constructor() {

	fun render(source: Bitmap, bubbles: List<BubbleText>, style: BubbleStyle): Bitmap {
		val result = source.copy(Bitmap.Config.ARGB_8888, true)
			?: throw TranslationException(R.string.translation_error_render)
		val canvas = Canvas(result)
		val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply {
			color = Color.WHITE
			alpha = (style.backgroundAlpha.coerceIn(0f, 1f) * 255f).toInt()
			this.style = Paint.Style.FILL
		}
		val halo = Paint(plate).apply {
			this.style = Paint.Style.STROKE
			strokeWidth = (paddingFor(result) * 2f)
			alpha = (plate.alpha * 0.85f).toInt()
		}
		for (bubble in bubbles) {
			val text = bubble.text.trim()
			if (text.isEmpty()) {
				continue
			}
			val rect = bubbleRect(bubble, result, paddingFor(result)) ?: continue
			val radius = minOf(rect.width(), rect.height()) * 0.25f
			canvas.drawRoundRect(rect, radius, radius, plate)
			canvas.drawRoundRect(rect, radius, radius, halo)
			drawFittedText(canvas, text, rect, style, paddingFor(result))
		}
		return result
	}

	private fun bubbleRect(bubble: BubbleText, result: Bitmap, padding: Float): RectF? {
		val rect = RectF(
			bubble.left.toFloat(),
			bubble.top.toFloat(),
			bubble.right.toFloat(),
			bubble.bottom.toFloat(),
		)
		rect.inset(-padding, -padding)
		rect.left = rect.left.coerceAtLeast(0f)
		rect.top = rect.top.coerceAtLeast(0f)
		rect.right = rect.right.coerceAtMost(result.width.toFloat())
		rect.bottom = rect.bottom.coerceAtMost(result.height.toFloat())
		return rect.takeIf { it.width() > MIN_BOX_SIZE && it.height() > MIN_BOX_SIZE }
	}

	private fun drawFittedText(
		canvas: Canvas,
		text: String,
		rect: RectF,
		style: BubbleStyle,
		padding: Float,
	) {
		val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
			color = style.textColor
			typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
		}
		val layoutWidth = (rect.width() - padding * 4f).toInt().coerceAtLeast(MIN_LAYOUT_WIDTH.toInt())
		val layoutHeight = rect.height() - padding * 2f
		var textSize = (rect.height() * 0.55f * style.fontScale).coerceAtLeast(MIN_TEXT_SIZE)
		var layout: StaticLayout? = null
		while (textSize >= MIN_TEXT_SIZE) {
			paint.textSize = textSize
			val candidate = buildLayout(text, paint, layoutWidth, style.isRtl)
			if (candidate.height <= layoutHeight) {
				layout = candidate
				break
			}
			textSize *= 0.9f
		}
		val finalLayout = layout ?: run {
			paint.textSize = MIN_TEXT_SIZE
			buildLayout(text, paint, layoutWidth, style.isRtl)
		}
		canvas.save()
		canvas.translate(
			rect.centerX() - layoutWidth / 2f,
			rect.centerY() - finalLayout.height / 2f,
		)
		finalLayout.draw(canvas)
		canvas.restore()
	}

	private fun buildLayout(text: String, paint: TextPaint, width: Int, isRtl: Boolean): StaticLayout =
		StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
			.setAlignment(Layout.Alignment.ALIGN_CENTER)
			.setTextDirection(if (isRtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
			.setLineSpacing(0f, 1f)
			.setIncludePad(false)
			.build()

	private fun paddingFor(bitmap: Bitmap): Float =
		(minOf(bitmap.width, bitmap.height) * 0.004f).coerceIn(1.5f, 10f)

	companion object {
		private const val MIN_TEXT_SIZE = 8f
		private const val MIN_BOX_SIZE = 10f
		private const val MIN_LAYOUT_WIDTH = 16f
	}
}
