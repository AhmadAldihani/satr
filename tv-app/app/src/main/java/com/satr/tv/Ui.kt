// سطر — small helpers to build remote-friendly TV screens in code (Arabic, right-to-left).

package com.satr.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object Ui
{
	const val BG = 0xFF121317.toInt()
	const val CARD = 0xFF1C1E25.toInt()
	const val CARD_FOCUS = 0xFFD7263D.toInt()
	const val INK = 0xFFF2F2F4.toInt()
	const val MUTE = 0xFFA3A6B0.toInt()
	const val GOOD = 0xFF3DDC84.toInt()
	const val BAD = 0xFFFF6B6B.toInt()

	fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

	fun rounded(color: Int, radius: Float): GradientDrawable =
		GradientDrawable().apply { setColor(color); cornerRadius = radius }

	fun text(ctx: Context, s: CharSequence, sp: Float, color: Int = INK, bold: Boolean = false): TextView =
		TextView(ctx).apply {
			text = s
			textSize = sp
			setTextColor(color)
			typeface = Fonts.get(ctx, "cairo", bold)
			textDirection = View.TEXT_DIRECTION_ANY_RTL
			textAlignment = View.TEXT_ALIGNMENT_VIEW_START
		}

	/** A focusable "button" that lights up red when the remote is on it. */
	fun button(ctx: Context, label: CharSequence, sp: Float = 18f, onClick: () -> Unit): TextView
	{
		val r = dp(ctx, 14).toFloat()
		val v = text(ctx, label, sp, INK, true)
		v.background = StateListDrawable().apply {
			addState(intArrayOf(android.R.attr.state_focused), rounded(CARD_FOCUS, r))
			addState(intArrayOf(android.R.attr.state_pressed), rounded(CARD_FOCUS, r))
			addState(intArrayOf(), rounded(CARD, r))
		}
		v.gravity = Gravity.CENTER_VERTICAL or Gravity.START
		v.setPadding(dp(ctx, 20), dp(ctx, 10), dp(ctx, 20), dp(ctx, 10))
		v.minHeight = dp(ctx, 48)
		v.isFocusable = true
		v.isClickable = true
		v.setOnClickListener { onClick() }
		v.setOnFocusChangeListener { view, has ->
			view.animate().scaleX(if(has) 1.03f else 1f).scaleY(if(has) 1.03f else 1f).setDuration(120).start()
		}
		return v
	}

	fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
		orientation = LinearLayout.VERTICAL
		background = rounded(CARD, dp(ctx, 18).toFloat())
		setPadding(dp(ctx, 22), dp(ctx, 18), dp(ctx, 22), dp(ctx, 18))
	}

	fun vbox(ctx: Context): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
	fun hbox(ctx: Context): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

	fun lp(w: Int, h: Int, weight: Float = 0f, margin: Int = 0): LinearLayout.LayoutParams =
		LinearLayout.LayoutParams(w, h, weight).apply { setMargins(margin, margin, margin, margin) }

	fun qr(text: String, size: Int): Bitmap
	{
		val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
		val px = IntArray(size * size)
		for(y in 0 until size)
			for(x in 0 until size)
				px[y * size + x] = if(m.get(x, y)) Color.BLACK else Color.WHITE
		return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
	}

	fun clock(ms: Long): String
	{
		val neg = ms < 0
		val a = kotlin.math.abs(ms) / 1000
		val s = "%d:%02d:%02d".format(java.util.Locale.ROOT, a / 3600, a / 60 % 60, a % 60)
		return if(neg) "-$s" else s
	}
}
