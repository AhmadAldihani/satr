// سطر — the always-on part (lesson 8: a foreground service, restarted after the TV reboots).
// Runs the small website on the TV, keeps the subtitle clock in step, and draws the subtitle
// layer over whatever app is playing the film.

package com.satr.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import fi.iki.elonen.NanoHTTPD

class OverlayService : Service()
{
	companion object
	{
		private const val TAG = "Satr"
		private const val CHANNEL = "satr"
		const val WINDOW_TITLE = "SatrCaptions"
		@Volatile var instance: OverlayService? = null

		fun start(ctx: Context)
		{
			try { ctx.startForegroundService(Intent(ctx, OverlayService::class.java)) }
			catch(e: Exception) { Log.w(TAG, "cannot start service", e) }
		}
	}

	private val main = Handler(Looper.getMainLooper())
	private lateinit var io: Handler
	private var server: WebServer? = null
	private lateinit var watcher: MediaWatcher
	private var view: CaptionView? = null
	private var placedFor = ""
	private var lastSync = 0L
	private var lastSave = 0L
	private val tick = object : Runnable
	{
		override fun run()
		{
			try { step() } catch(e: Exception) { Log.e(TAG, "tick", e) }
			main.postDelayed(this, 80)
		}
	}

	override fun onBind(intent: Intent?): IBinder? = null

	override fun onCreate()
	{
		super.onCreate()
		Core.init(this)
		instance = this
		startInForeground()
		io = Handler(HandlerThread("satr-io").apply { start() }.looper)
		watcher = MediaWatcher(this)
		startServer()
		main.post(tick)
		Updater.checkAsync(this)
	}

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int
	{
		if(server == null) startServer()
		return START_STICKY
	}

	override fun onDestroy()
	{
		main.removeCallbacksAndMessages(null)
		try { server?.stop() } catch(_: Exception) { }
		detachNow()
		instance = null
		super.onDestroy()
	}

	private fun startInForeground()
	{
		val nm = getSystemService(NotificationManager::class.java)
		nm.createNotificationChannel(NotificationChannel(CHANNEL, "سطر", NotificationManager.IMPORTANCE_MIN))
		val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
			PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
		val n = Notification.Builder(this, CHANNEL)
			.setSmallIcon(R.drawable.ic_notify)
			.setContentTitle("سطر شغّال")
			.setContentText("جاهز يعرض الترجمة")
			.setContentIntent(open)
			.setOngoing(true)
			.build()
		if(Build.VERSION.SDK_INT >= 34)
			startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
		else
			startForeground(1, n)
	}

	private fun startServer()
	{
		for(p in listOf(8765, 8766, 8767, 8780, 8790))
		{
			try
			{
				val s = WebServer(this, p)
				s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
				server = s
				Core.port = p
				Log.i(TAG, "web server on port $p")
				return
			}
			catch(e: Exception) { Log.w(TAG, "port $p busy: ${e.message}") }
		}
	}

	private fun step()
	{
		val now = SystemClock.elapsedRealtime()
		if(now - lastSync >= 400)
		{
			lastSync = now
			val r = watcher.poll()
			if(r != null) Playback.follow(r)
		}

		val want = Playback.testing() ||
			(Playback.active && Playback.mode == "overlay" && !Playback.hidden && !Playback.suspended)
		if(want && !Playback.suspended)
		{
			if(view == null) attach()
			val v = view
			if(v != null)
			{
				val style = Core.style
				v.set(Playback.caption(), style)
				val key = "${style.position}|${style.margin}"
				if(key != placedFor)
				{
					val lp = v.layoutParams as? WindowManager.LayoutParams
					if(lp != null)
					{
						place(lp, style)
						try { getSystemService(WindowManager::class.java).updateViewLayout(v, lp) } catch(_: Exception) { }
					}
				}
			}
		}
		else if(view != null) detachNow()

		val path = Playback.path
		if(path != null && now - lastSave >= 5000)
		{
			lastSave = now
			val pos = Playback.mediaTime()
			val off = Playback.offset
			val sc = Playback.scale
			io.post { try { Core.library.progress(path, pos, off, false, sc) } catch(_: Exception) { } }
		}
	}

	private fun place(lp: WindowManager.LayoutParams, style: Style)
	{
		val h = resources.displayMetrics.heightPixels
		// lesson 3: LEFT (not START) so an Arabic system language can't flip the layer to the edge
		lp.gravity = Gravity.LEFT or (if(style.position == "top") Gravity.TOP else Gravity.BOTTOM)
		lp.x = 0
		lp.y = (style.margin / 100.0 * h).toInt()
		placedFor = "${style.position}|${style.margin}"
	}

	private fun attach()
	{
		if(!Core.canOverlay()) return
		val wm = getSystemService(WindowManager::class.java)
		// lesson 2: no FLAG_NOT_TOUCHABLE (Android 12+ would cap the layer at 80% opacity and the
		// subtitles look washed out); NOT_FOCUSABLE keeps the remote going to the other app.
		val lp = WindowManager.LayoutParams(
			WindowManager.LayoutParams.MATCH_PARENT,
			WindowManager.LayoutParams.WRAP_CONTENT,
			WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
			WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
				WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
				WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
			PixelFormat.TRANSLUCENT)
		lp.alpha = 1f
		lp.title = WINDOW_TITLE
		place(lp, Core.style)
		val v = CaptionView(this)
		try
		{
			wm.addView(v, lp)
			view = v
		}
		catch(e: Exception) { Log.e(TAG, "cannot add overlay", e) }
	}

	/** Removes the subtitle layer right away (also used before the update prompt). */
	fun detachNow()
	{
		val v = view ?: return
		view = null
		try { getSystemService(WindowManager::class.java).removeView(v) } catch(_: Exception) { }
	}
}

/** Lesson 8: start again after the TV restarts or after an update. */
class BootReceiver : BroadcastReceiver()
{
	override fun onReceive(context: Context, intent: Intent)
	{
		Core.init(context)
		OverlayService.start(context)
	}
}
