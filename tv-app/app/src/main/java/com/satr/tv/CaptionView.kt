// سطر — draws the subtitle lines (outline, shadow or box), used by the overlay and the built-in player.

package com.satr.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.view.View

object Fonts
{
	private val cache = HashMap<String, Typeface>()

	fun get(ctx: Context, name: String, bold: Boolean): Typeface = synchronized(cache) {
		cache.getOrPut("$name/$bold") { load(ctx, name, bold) }
	}

	private fun load(ctx: Context, name: String, bold: Boolean): Typeface
	{
		val fallback = Typeface.create(Typeface.SANS_SERIF, if(bold) Typeface.BOLD else Typeface.NORMAL)
		return try
		{
			when(name)
			{
				"tajawal" -> Typeface.createFromAsset(ctx.assets, if(bold) "fonts/Tajawal-Bold.ttf" else "fonts/Tajawal-Medium.ttf")
				"system" -> fallback
				else -> Typeface.Builder(ctx.assets, "fonts/Cairo.ttf")
					.setFontVariationSettings("'wght' ${if(bold) 700 else 500}")
					.build() ?: fallback
			}
		}
		catch(_: Exception) { fallback }
	}
}

fun parseColor(hex: String, alpha: Double = 1.0): Int
{
	val c = try { Color.parseColor(hex) } catch(_: Exception) { Color.WHITE }
	return Color.argb((alpha.coerceIn(0.0, 1.0) * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))
}

/**
 * Lesson 3: this view (and the overlay window) stay left-to-right so an Arabic system language
 * can't push it to the screen edge; only the text itself runs right-to-left.
 */
class CaptionView(ctx: Context) : View(ctx)
{
	private var text = ""
	private var style = Style()
	private val fill = TextPaint(Paint.ANTI_ALIAS_FLAG)
	private val stroke = TextPaint(Paint.ANTI_ALIAS_FLAG)
	private val box = Paint(Paint.ANTI_ALIAS_FLAG)
	private var lf: StaticLayout? = null
	private var ls: StaticLayout? = null
	private var builtFor = ""
	private var pad = 0f
	private var textW = 0
	/** Height used for sizing; the overlay uses the screen, the player its own height. */
	var refHeight = 0

	init
	{
		layoutDirection = LAYOUT_DIRECTION_LTR
		setWillNotDraw(false)
	}

	fun set(t: String, s: Style)
	{
		if(t == text && s == style) return
		val sizeChanged = (t.isEmpty() != text.isEmpty()) || t != text || s != style
		text = t
		style = s
		if(sizeChanged) requestLayout()
		invalidate()
	}

	private fun screenH(): Int = if(refHeight > 0) refHeight else resources.displayMetrics.heightPixels

	private fun build(width: Int)
	{
		val key = "$width|$text|$style|${screenH()}"
		if(key == builtFor) return
		builtFor = key
		val px = (style.size / 100.0 * screenH()).toFloat().coerceAtLeast(8f)
		val tf = Fonts.get(context, style.font, style.bold)
		for(p in listOf(fill, stroke))
		{
			p.textSize = px
			p.typeface = tf
		}
		fill.style = Paint.Style.FILL
		fill.color = parseColor(style.color)
		if(style.bg == "shadow")
			fill.setShadowLayer(px * 0.14f, 0f, px * 0.05f, Color.argb(230, 0, 0, 0))
		else
			fill.clearShadowLayer()
		stroke.style = Paint.Style.STROKE
		stroke.strokeJoin = Paint.Join.ROUND
		stroke.strokeWidth = (px * style.outlineWidth / 28.0).toFloat()
		stroke.color = parseColor(style.outlineColor)
		box.color = parseColor(style.bgColor, style.bgOpacity)
		pad = px * 0.28f
		textW = (width * 0.86f).toInt().coerceAtLeast(10)
		if(text.isEmpty()) { lf = null; ls = null; return }
		lf = layout(fill)
		ls = if(style.outline && style.outlineWidth > 0) layout(stroke) else null
	}

	private fun layout(p: TextPaint): StaticLayout =
		StaticLayout.Builder.obtain(text, 0, text.length, p, textW)
			.setAlignment(Layout.Alignment.ALIGN_CENTER)
			.setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
			.setLineSpacing(0f, 1.06f)
			.setIncludePad(true)
			.build()

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int)
	{
		val w = MeasureSpec.getSize(widthMeasureSpec).let { if(it > 0) it else resources.displayMetrics.widthPixels }
		build(w)
		val l = lf
		val h = if(l == null) 1 else (l.height + pad * 2).toInt()
		setMeasuredDimension(w, h)
	}

	override fun onDraw(canvas: Canvas)
	{
		build(width)
		val l = lf ?: return
		canvas.save()
		canvas.translate((width - textW) / 2f, pad)
		if(style.bg == "box")
		{
			val r = RectF()
			for(i in 0 until l.lineCount)
			{
				val left = l.getLineLeft(i)
				val right = l.getLineRight(i)
				if(right - left < 1f) continue
				r.set(left - pad, l.getLineTop(i).toFloat() - pad * 0.15f, right + pad, l.getLineBottom(i).toFloat() + pad * 0.15f)
				canvas.drawRoundRect(r, pad * 0.5f, pad * 0.5f, box)
			}
		}
		ls?.draw(canvas)
		l.draw(canvas)
		canvas.restore()
	}
}
