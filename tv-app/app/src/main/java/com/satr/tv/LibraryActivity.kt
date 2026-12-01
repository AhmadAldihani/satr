// سطر — browsing the subtitle library on the TV with the remote: folders, then files.

package com.satr.tv

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

class LibraryActivity : SatrActivity()
{
	companion object { const val EXTRA_PATH = "path" }

	private lateinit var list: LinearLayout
	private var path = ""

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		Core.init(this)
		path = intent.getStringExtra(EXTRA_PATH) ?: ""
		val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG); isFillViewport = true }
		list = Ui.vbox(this).apply {
			layoutDirection = View.LAYOUT_DIRECTION_RTL
			setPadding(Ui.dp(context, 64), Ui.dp(context, 28), Ui.dp(context, 64), Ui.dp(context, 28))
		}
		scroll.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
		setContentView(scroll)
	}

	override fun onResume()
	{
		super.onResume()
		build()
	}

	private fun row() = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(this@LibraryActivity, 10) }

	private fun build()
	{
		list.removeAllViews()
		val title = if(path.isEmpty()) "المكتبة" else path.replace("/", "  ›  ")
		list.addView(Ui.text(this, title, 26f, Ui.INK, true).apply { setPadding(0, 0, 0, Ui.dp(context, 14)) })
		val listing = try { Core.library.list(path) } catch(e: Exception) {
			list.addView(Ui.text(this, e.message ?: "خطأ", 18f, Ui.BAD))
			return
		}
		var first: View? = null
		for(d in listing.folders)
		{
			val b = Ui.button(this, "▸  ${d.name}   (${d.count})", 19f) {
				startActivity(Intent(this, LibraryActivity::class.java).putExtra(EXTRA_PATH, d.path))
			}
			list.addView(b, row())
			if(first == null) first = b
		}
		for(f in listing.files)
		{
			val extra = when
			{
				f.pos > 5000 -> "   ·   وقفت عند ${Ui.clock(f.pos)}"
				f.cues > 0 -> "   ·   ${f.cues} جملة"
				else -> ""
			}
			val b = Ui.button(this, "${f.name}$extra", 18f) { Launch.chooseHow(this, f) }
			list.addView(b, row())
			if(first == null) first = b
		}
		if(listing.folders.isEmpty() && listing.files.isEmpty())
		{
			list.addView(Ui.text(this, "ما فيه شي هنا للحين.", 20f, Ui.INK, true))
			list.addView(Ui.text(this, "ارفع ملفات الترجمة من جوالك أو اللابتوب:\n${Core.url()}\nرمز الربط: ${Core.pin}", 18f, Ui.MUTE)
				.apply { setPadding(0, Ui.dp(context, 8), 0, 0) })
			val back = Ui.button(this, "رجوع", 18f) { finish() }
			list.addView(back, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(this@LibraryActivity, 16) })
			first = back
		}
		first?.requestFocus()
	}
}
