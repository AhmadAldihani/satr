// سطر — the built-in player (way "b"): plays a file from the TV/USB stick or a link, and the
// subtitles follow the player's exact time automatically.

package com.satr.tv

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : Activity()
{
	companion object
	{
		const val EXTRA_URI = "uri"
		const val EXTRA_SUB = "sub"
		const val EXTRA_RESUME = "resume"
	}

	private val handler = Handler(Looper.getMainLooper())
	private var player: ExoPlayer? = null
	private lateinit var caption: CaptionView
	private lateinit var errorText: TextView
	private var subPath = ""
	private var placedFor = ""
	private var lastSave = 0L

	private val control = object : PlayerControl
	{
		override fun setPlaying(play: Boolean) { handler.post { player?.playWhenReady = play } }
		override fun seekTo(ms: Long) { handler.post { player?.seekTo(ms) } }
		override fun close() { handler.post { finish() } }
	}

	private val ticker = object : Runnable
	{
		override fun run()
		{
			val p = player
			if(p != null)
			{
				Playback.playerPos = p.currentPosition
				Playback.playerPlaying = p.isPlaying
				val style = Core.style
				caption.set(if(Playback.hidden) "" else Playback.caption(), style)
				place(style)
				val now = System.currentTimeMillis()
				if(now - lastSave > 5000 && Playback.path == subPath)
				{
					lastSave = now
					val pos = p.currentPosition
					val off = Playback.offset
					Thread { try { Core.library.progress(subPath, pos, off, false, Playback.scale) } catch(_: Exception) { } }.start()
				}
			}
			handler.postDelayed(this, 80)
		}
	}

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		Core.init(this)
		window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
		val uri = intent.getStringExtra(EXTRA_URI)
		subPath = intent.getStringExtra(EXTRA_SUB) ?: ""
		val resume = intent.getBooleanExtra(EXTRA_RESUME, false)

		val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
		val pv = PlayerView(this)
		root.addView(pv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
		caption = CaptionView(this)
		root.addView(caption, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
		errorText = Ui.text(this, "", 22f, Color.WHITE, true).apply {
			gravity = Gravity.CENTER
			visibility = View.GONE
			setPadding(Ui.dp(context, 40), 0, Ui.dp(context, 40), 0)
		}
		root.addView(errorText, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
		setContentView(root)

		val info = try { Core.library.fileInfo(subPath) } catch(_: Exception) { null }
		val cues = try { Core.library.read(subPath) } catch(_: Exception) { emptyList() }
		if(uri == null || info == null)
		{
			showError("ما لقيت الفيديو أو ملف الترجمة")
			return
		}
		val start = if(resume) info.pos else 0L
		Playback.start(info.path, cues, "player", start, info.offset, info.scale)
		Playback.playerPos = start
		Playback.player = control
		Thread { try { Core.library.progress(info.path, start, info.offset, true) } catch(_: Exception) { } }.start()

		val p = ExoPlayer.Builder(this).build()
		player = p
		pv.player = p
		pv.subtitleView?.visibility = View.GONE
		p.addListener(object : Player.Listener
		{
			override fun onPlayerError(error: PlaybackException)
			{
				showError("ما قدرت أشغّل الفيديو.\n${error.errorCodeName}\nجرّب ملف MP4، أو تأكد إن الرابط شغّال.")
			}
		})
		p.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
		p.prepare()
		if(start > 0) p.seekTo(start)
		p.playWhenReady = true
	}

	private fun showError(t: String)
	{
		errorText.text = t
		errorText.visibility = View.VISIBLE
	}

	private fun place(style: Style)
	{
		val h = (caption.parent as? View)?.height ?: 0
		val key = "${style.position}|${style.margin}|$h"
		if(key == placedFor) return
		placedFor = key
		caption.refHeight = h
		val lp = caption.layoutParams as FrameLayout.LayoutParams
		val m = (style.margin / 100.0 * h).toInt()
		if(style.position == "top") { lp.gravity = Gravity.TOP; lp.topMargin = m; lp.bottomMargin = 0 }
		else { lp.gravity = Gravity.BOTTOM; lp.bottomMargin = m; lp.topMargin = 0 }
		caption.layoutParams = lp
	}

	override fun onResume()
	{
		super.onResume()
		handler.post(ticker)
	}

	override fun onPause()
	{
		handler.removeCallbacks(ticker)
		player?.pause()
		super.onPause()
	}

	override fun onDestroy()
	{
		handler.removeCallbacksAndMessages(null)
		val p = player
		if(p != null && Playback.path == subPath)
		{
			val pos = p.currentPosition
			val off = Playback.offset
			Thread { try { Core.library.progress(subPath, pos, off, false, Playback.scale) } catch(_: Exception) { } }.start()
		}
		player = null
		p?.release()
		if(Playback.player === control)
		{
			Playback.player = null
			if(Playback.mode == "player") Playback.stop()
		}
		super.onDestroy()
	}
}
