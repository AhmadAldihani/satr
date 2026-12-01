// سطر — the home screen on the TV: how to connect the phone, permissions, the library,
// "continue where you stopped", the subtitle controls while a film runs, and updates.

package com.satr.tv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : SatrActivity()
{
	private val handler = Handler(Looper.getMainLooper())
	private lateinit var content: LinearLayout
	private var builtActive: Boolean? = null
	private var builtUrl = ""
	private var timeText: TextView? = null
	private var lineText: TextView? = null
	private var playButton: TextView? = null
	private var offsetText: TextView? = null
	private var overlayRow: TextView? = null
	private var syncRow: TextView? = null
	private var updateText: TextView? = null
	private var updateButton: TextView? = null
	private val ticker = object : Runnable
	{
		override fun run()
		{
			refresh()
			handler.postDelayed(this, 500)
		}
	}

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		Core.init(this)
		OverlayService.start(this)
		val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG); isFillViewport = true }
		content = Ui.vbox(this).apply {
			layoutDirection = View.LAYOUT_DIRECTION_RTL
			setPadding(Ui.dp(context, 48), Ui.dp(context, 28), Ui.dp(context, 48), Ui.dp(context, 28))
		}
		scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
		setContentView(scroll)
	}

	override fun onResume()
	{
		super.onResume()
		Playback.suspended = false
		builtActive = null
		handler.post(ticker)
	}

	override fun onPause()
	{
		handler.removeCallbacks(ticker)
		super.onPause()
	}

	private fun build()
	{
		content.removeAllViews()
		val ctx = this
		builtActive = Playback.active
		builtUrl = Core.url()

		// ----- header -----
		val header = Ui.hbox(ctx)
		val logo = Ui.text(ctx, "سطر", 30f, Ui.INK, true).apply {
			gravity = Gravity.CENTER
			background = Ui.rounded(Ui.CARD_FOCUS, Ui.dp(ctx, 16).toFloat())
		}
		header.addView(logo, Ui.lp(Ui.dp(ctx, 96), Ui.dp(ctx, 64)))
		val titles = Ui.vbox(ctx).apply { setPadding(Ui.dp(ctx, 18), 0, Ui.dp(ctx, 18), 0) }
		titles.addView(Ui.text(ctx, "ترجمة عربية فوق أي فلم أو مسلسل", 22f, Ui.INK, true))
		titles.addView(Ui.text(ctx, "الإصدار ${Updater.current(ctx)}", 14f, Ui.MUTE))
		header.addView(titles)
		content.addView(header)

		val columns = Ui.hbox(ctx).apply { gravity = Gravity.TOP }
		content.addView(columns, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 20) })

		// ----- right column (start): what to do -----
		val actions = Ui.vbox(ctx)
		columns.addView(actions, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f).apply { marginEnd = Ui.dp(ctx, 24) })

		var first: View? = null
		if(Playback.active)
		{
			val c = controls()
			actions.addView(c)
			first = c.findViewWithTag("first")
		}

		val libBtn = Ui.button(ctx, "المكتبة: أفلامي ومسلسلاتي", 20f) { startActivity(Intent(ctx, LibraryActivity::class.java)) }
		actions.addView(libBtn, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(ctx, 12) })
		if(first == null) first = libBtn

		val recent = try { Core.library.recent(3) } catch(_: Exception) { emptyList() }
		if(recent.isNotEmpty())
		{
			actions.addView(Ui.text(ctx, "كمّل من حيث وقفت", 16f, Ui.MUTE).apply { setPadding(0, Ui.dp(ctx, 8), 0, Ui.dp(ctx, 6)) })
			for(f in recent)
			{
				val label = if(f.pos > 5000) "${f.name}   ·   من ${Ui.clock(f.pos)}" else f.name
				actions.addView(Ui.button(ctx, label, 17f) { Launch.chooseHow(ctx, f) },
					Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(ctx, 8) })
			}
		}

		// updates
		val upd = Ui.card(ctx)
		updateText = Ui.text(ctx, "", 15f, Ui.MUTE)
		upd.addView(updateText)
		updateButton = Ui.button(ctx, "البحث عن تحديث", 16f) { onUpdateClick() }
		upd.addView(updateButton, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 8) })
		actions.addView(upd, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 14) })

		// ----- left column (end): connect the phone + permissions -----
		val side = Ui.vbox(ctx)
		columns.addView(side, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
		val conn = Ui.card(ctx)
		conn.addView(Ui.text(ctx, "افتح الموقع من جوالك", 18f, Ui.INK, true))
		conn.addView(Ui.text(ctx, "صوّر الرمز، أو اكتب العنوان في المتصفح (لازم نفس الواي فاي)", 14f, Ui.MUTE))
		val row = Ui.hbox(ctx).apply { setPadding(0, Ui.dp(ctx, 10), 0, 0) }
		val qr = ImageView(ctx)
		try { qr.setImageBitmap(Ui.qr("${builtUrl}/#pin=${Core.pin}", 360)) } catch(_: Exception) { }
		row.addView(qr, Ui.lp(Ui.dp(ctx, 132), Ui.dp(ctx, 132)))
		val info = Ui.vbox(ctx).apply { setPadding(Ui.dp(ctx, 16), 0, Ui.dp(ctx, 16), 0) }
		info.addView(Ui.text(ctx, "رمز الربط", 14f, Ui.MUTE))
		info.addView(Ui.text(ctx, Core.pin.chunked(3).joinToString(" "), 30f, Ui.INK, true).apply { textDirection = View.TEXT_DIRECTION_LTR })
		row.addView(info)
		conn.addView(row)
		conn.addView(Ui.text(ctx, builtUrl.removePrefix("http://"), 20f, Ui.INK, true).apply {
			textDirection = View.TEXT_DIRECTION_LTR
			setSingleLine(true)
			setPadding(0, Ui.dp(ctx, 10), 0, 0)
		})
		side.addView(conn, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(ctx, 14) })

		val perms = Ui.card(ctx)
		perms.addView(Ui.text(ctx, "الأذونات", 18f, Ui.INK, true))
		overlayRow = Ui.text(ctx, "", 16f)
		syncRow = Ui.text(ctx, "", 16f)
		perms.addView(overlayRow)
		perms.addView(syncRow)
		perms.addView(Ui.button(ctx, "شلون أفعّلها؟", 15f) { showPermissionHelp() },
			Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(ctx, 8) })
		side.addView(perms, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

		(first ?: libBtn).requestFocus()
	}

	/** The subtitle controls shown while a film is running (lesson: the overlay can't get remote keys). */
	private fun controls(): LinearLayout
	{
		val ctx = this
		val c = Ui.card(ctx)
		c.addView(Ui.text(ctx, "شغّال الحين: ${Playback.title}", 18f, Ui.INK, true))
		timeText = Ui.text(ctx, "", 16f, Ui.MUTE)
		c.addView(timeText)
		lineText = Ui.text(ctx, "", 16f, Ui.INK)
		c.addView(lineText)
		val r1 = Ui.hbox(ctx).apply { setPadding(0, Ui.dp(ctx, 10), 0, 0) }
		val play = Ui.button(ctx, "تشغيل", 16f) { Playback.toggle(); refresh() }
		play.tag = "first"
		playButton = play
		r1.addView(play, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(ctx, 8) })
		for((label, d) in listOf("قدّم ٥ ث" to -5000L, "قدّم ½ ث" to -500L, "أخّر ½ ث" to 500L, "أخّر ٥ ث" to 5000L))
			r1.addView(Ui.button(ctx, label, 16f) { Playback.shift(d); saveOffset(); refresh() },
				Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(ctx, 8) })
		c.addView(r1)
		offsetText = Ui.text(ctx, "", 14f, Ui.MUTE)
		c.addView(offsetText)
		val r2 = Ui.hbox(ctx).apply { setPadding(0, Ui.dp(ctx, 8), 0, 0) }
		r2.addView(Ui.button(ctx, "إخفاء/إظهار", 15f) { Playback.hidden = !Playback.hidden },
			Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(ctx, 8) })
		r2.addView(Ui.button(ctx, "إيقاف الترجمة", 15f) { Playback.stop(); build() },
			Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(ctx, 8) })
		r2.addView(Ui.button(ctx, "رجوع للفلم", 15f) { moveTaskToBack(true) },
			Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
		c.addView(r2)
		c.layoutParams = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(ctx, 14) }
		return c
	}

	private fun saveOffset()
	{
		val p = Playback.path ?: return
		val pos = Playback.mediaTime()
		val off = Playback.offset
		val sc = Playback.scale
		Thread { try { Core.library.progress(p, pos, off, false, sc) } catch(_: Exception) { } }.start()
	}

	private fun refresh()
	{
		if(builtActive != Playback.active || builtUrl != Core.url())
			build()
		overlayRow?.let {
			val ok = Core.canOverlay()
			it.text = if(ok) "✓  العرض فوق التطبيقات: مفعّل" else "✗  العرض فوق التطبيقات: مو مفعّل (لازم)"
			it.setTextColor(if(ok) Ui.GOOD else Ui.BAD)
		}
		syncRow?.let {
			val ok = Playback.syncGranted
			it.text = if(ok) "✓  التزامن التلقائي: مفعّل" else "✗  التزامن التلقائي: مو مفعّل (اختياري)"
			it.setTextColor(if(ok) Ui.GOOD else Ui.MUTE)
		}
		if(Playback.active)
		{
			val running = if(Playback.mode == "player") Playback.playerPlaying else Playback.running
			playButton?.text = if(running) "إيقاف مؤقت" else "تشغيل"
			val sync = if(Playback.autoSync && Playback.syncApp != null && Playback.mode == "overlay")
				"   ·   متزامن مع ${Playback.syncApp}" else ""
			timeText?.text = "الوقت ${Ui.clock(Playback.mediaTime())}$sync"
			lineText?.text = Playback.caption().ifEmpty { "…" }
			val off = Playback.offset
			offsetText?.text = when
			{
				off == 0L -> "فرق التوقيت: صفر"
				off < 0 -> "الترجمة مقدّمة ${"%.1f".format(java.util.Locale.ROOT, -off / 1000.0)} ث"
				else -> "الترجمة مأخّرة ${"%.1f".format(java.util.Locale.ROOT, off / 1000.0)} ث"
			}
		}
		updateText?.text = when(Updater.status)
		{
			"checking" -> "أدوّر على تحديث…"
			"downloading" -> "أنزّل التحديث…"
			"ready" -> "فيه تحديث جاهز (الإصدار ${Updater.latest})"
			"installing" -> "أثبّت التحديث…"
			"up_to_date" -> "عندك آخر إصدار"
			"error" -> "ما قدرت أشيّك على التحديث: ${Updater.error ?: ""}"
			else -> "التحديث تلقائي"
		}
		updateButton?.text = if(Updater.status == "ready") "تثبيت التحديث الحين" else "البحث عن تحديث"
	}

	private fun onUpdateClick()
	{
		if(Updater.status == "ready")
		{
			if(!Updater.install(this))
				Launch.message(this, "التحديث", "فعّل «تثبيت التطبيقات غير المعروفة» لتطبيق سطر من الصفحة اللي انفتحت، وبعدها ارجع واضغط «تثبيت التحديث الحين».")
		}
		else Updater.checkAsync(this, force = true)
	}

	private fun showPermissionHelp()
	{
		if(!Core.canOverlay())
		{
			try
			{
				startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
				return
			}
			catch(_: Exception) { }
		}
		else if(!Playback.syncGranted)
		{
			try
			{
				startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
				return
			}
			catch(_: Exception) { }
		}
		Launch.message(this, "تفعيل الأذونات",
			"من إعدادات التلفزيون:\n" +
			"الإعدادات ← التطبيقات ← وصول خاص للتطبيقات ←\n" +
			"• العرض فوق التطبيقات الأخرى ← سطر ← شغّله (لازم)\n" +
			"• الوصول إلى الإشعارات ← سطر ← شغّله (للتزامن التلقائي)\n\n" +
			"إذا تلفزيونك ما فيه هالصفحات، تتفعّل من الكمبيوتر بالأوامر:\n" +
			"adb shell appops set com.satr.tv SYSTEM_ALERT_WINDOW allow\n" +
			"adb shell cmd notification allow_listener com.satr.tv/com.satr.tv.MediaListener\n\n" +
			"الأول لازم (يطلّع الترجمة فوق التطبيقات)، والثاني للتزامن التلقائي مع نتفلكس وغيره.")
	}
}
