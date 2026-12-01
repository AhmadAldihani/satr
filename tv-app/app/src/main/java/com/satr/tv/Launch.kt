// سطر — what happens when you pick a subtitle on the TV: run it over another app (and open that app),
// or play a video from the TV / USB stick in the built-in player.

package com.satr.tv

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.View
import android.widget.Toast

/** Base for TV screens: forwards the storage-permission answer back to [Launch]. */
open class SatrActivity : Activity()
{
	override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray)
	{
		super.onRequestPermissionsResult(requestCode, permissions, grantResults)
		if(requestCode == Launch.REQ_VIDEO) Launch.afterPermission(this, grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED)
	}
}

object Launch
{
	const val REQ_VIDEO = 71
	private var pending: Pair<Library.FileInfo, Boolean>? = null

	/** Apps people usually watch films in; shown first in the list. */
	private val known = listOf(
		"com.netflix.ninja", "com.netflix.mediaclient", "net.mbc.shahid.androidtv", "net.mbc.shahid",
		"com.google.android.youtube.tv", "com.osn.go", "com.osnplus.androidtv", "com.starzplayarabia.tv",
		"com.disney.disneyplus", "com.amazon.amazonvideo.livingroom", "com.tod.tv", "com.weyyak.tv",
		"com.plexapp.android", "org.videolan.vlc", "org.xbmc.kodi")

	private fun rtl(d: AlertDialog) { d.window?.decorView?.layoutDirection = View.LAYOUT_DIRECTION_RTL }

	fun message(a: Activity, title: String, text: String)
	{
		val d = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
			.setTitle(title).setMessage(text).setPositiveButton("تمام", null).create()
		d.show()
		rtl(d)
	}

	fun chooseHow(a: Activity, f: Library.FileInfo)
	{
		val resumable = f.pos > 5000
		val labels = ArrayList<String>()
		val actions = ArrayList<() -> Unit>()
		labels.add("شغّل فوق تطبيق ثاني (نتفلكس، شاهد، يوتيوب…)")
		actions.add { overlay(a, f, false) }
		if(resumable)
		{
			labels.add("كمّل فوق التطبيق من ${Ui.clock(f.pos)}")
			actions.add { overlay(a, f, true) }
		}
		labels.add(if(resumable) "شغّل فيديو من التلفزيون أو الفلاشة (من ${Ui.clock(f.pos)})" else "شغّل فيديو من التلفزيون أو الفلاشة")
		actions.add { video(a, f, resumable) }
		val d = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
			.setTitle(f.name)
			.setItems(labels.toTypedArray()) { _, which -> actions[which]() }
			.setNegativeButton("رجوع", null)
			.create()
		d.show()
		rtl(d)
	}

	private fun overlay(a: Activity, f: Library.FileInfo, resume: Boolean)
	{
		if(!Core.canOverlay())
		{
			message(a, "لازم إذن العرض فوق التطبيقات",
				"عشان تطلع الترجمة فوق نتفلكس وغيره، فعّل الإذن مرة وحدة من الكمبيوتر بملف satr-setup.bat، أو بالأمر:\n\nadb shell appops set com.satr.tv SYSTEM_ALERT_WINDOW allow")
			return
		}
		val cues = try { Core.library.read(f.path) } catch(e: Exception) { message(a, "خطأ", e.message ?: ""); return }
		val pos = if(resume) f.pos else 0L
		Playback.start(f.path, cues, "overlay", pos, f.offset, f.scale)
		Thread { try { Core.library.progress(f.path, pos, f.offset, true) } catch(_: Exception) { } }.start()
		pickApp(a)
	}

	private fun pickApp(a: Activity)
	{
		val pm = a.packageManager
		val found = LinkedHashMap<String, String>()
		for(cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER))
		{
			val infos = try { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0) } catch(_: Exception) { emptyList() }
			for(ri in infos)
			{
				val pkg = ri.activityInfo?.packageName ?: continue
				if(pkg == a.packageName || found.containsKey(pkg)) continue
				found[pkg] = ri.loadLabel(pm).toString()
			}
		}
		val apps = found.entries.sortedWith(compareBy<Map.Entry<String, String>>({ known.indexOf(it.key).let { i -> if(i < 0) 999 else i } }, { it.value.lowercase() }))
		val labels = ArrayList<String>()
		labels.add("أفتح التطبيق بنفسي")
		apps.forEach { labels.add(it.value) }
		val hint = if(Playback.syncGranted && Playback.autoSync)
			"شغّل الفلم، والترجمة تمشي معه لحالها"
		else
			"أول ما يبدأ الفلم اضغط «تشغيل» من جوالك (صفحة الريموت)"
		val d = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
			.setTitle("وين بتشغّل الفلم؟")
			.setItems(labels.toTypedArray()) { _, which ->
				Toast.makeText(a, hint, Toast.LENGTH_LONG).show()
				if(which == 0) { a.moveTaskToBack(true); return@setItems }
				val pkg = apps[which - 1].key
				val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
				try { if(i != null) a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch(_: Exception) { }
			}
			.create()
		d.show()
		rtl(d)
	}

	// ---------- built-in player ----------

	private fun videoPermission(): String =
		if(Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

	private fun video(a: Activity, f: Library.FileInfo, resume: Boolean)
	{
		if(a.checkSelfPermission(videoPermission()) != PackageManager.PERMISSION_GRANTED)
		{
			pending = f to resume
			a.requestPermissions(arrayOf(videoPermission()), REQ_VIDEO)
			return
		}
		pickVideo(a, f, resume)
	}

	fun afterPermission(a: Activity, granted: Boolean)
	{
		val p = pending ?: return
		pending = null
		if(granted) pickVideo(a, p.first, p.second)
		else message(a, "الفيديوهات", "بدون إذن الملفات ما أقدر أشوف الفيديوهات اللي في التلفزيون أو الفلاشة.")
	}

	private class Video(val name: String, val uri: Uri, val size: Long)

	private fun findVideos(a: Activity): List<Video>
	{
		val out = ArrayList<Video>()
		val volumes: List<Uri> = if(Build.VERSION.SDK_INT >= 29)
			MediaStore.getExternalVolumeNames(a).map { MediaStore.Video.Media.getContentUri(it) }
		else listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
		val cols = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.SIZE)
		for(base in volumes)
		{
			try
			{
				a.contentResolver.query(base, cols, null, null, MediaStore.Video.Media.DATE_MODIFIED + " DESC")?.use { c ->
					while(c.moveToNext() && out.size < 400)
						out.add(Video(c.getString(1) ?: "فيديو", ContentUris.withAppendedId(base, c.getLong(0)), c.getLong(2)))
				}
			}
			catch(_: Exception) { }
		}
		return out
	}

	private fun pickVideo(a: Activity, f: Library.FileInfo, resume: Boolean)
	{
		val vids = findVideos(a)
		if(vids.isEmpty())
		{
			message(a, "ما لقيت فيديوهات",
				"حط الفلم في فلاشة وشبكها بالتلفزيون، أو أرسل رابط الفيديو من صفحة الريموت في الموقع.")
			return
		}
		val labels = vids.map { "${it.name}   ·   ${"%.1f".format(java.util.Locale.ROOT, it.size / 1_073_741_824.0)} GB" }.toTypedArray()
		val d = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
			.setTitle("اختر الفيديو")
			.setItems(labels) { _, which ->
				a.startActivity(Intent(a, PlayerActivity::class.java)
					.putExtra(PlayerActivity.EXTRA_URI, vids[which].uri.toString())
					.putExtra(PlayerActivity.EXTRA_SUB, f.path)
					.putExtra(PlayerActivity.EXTRA_RESUME, resume))
			}
			.setNegativeButton("رجوع", null)
			.create()
		d.show()
		rtl(d)
	}
}
