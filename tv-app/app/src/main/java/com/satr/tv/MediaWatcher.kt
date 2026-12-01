// سطر — auto-sync: reads what the other app (Netflix, Shahid, YouTube…) is playing through Android's
// media sessions. Needs "notification access", granted once with:
//   adb shell cmd notification allow_listener com.satr.tv/com.satr.tv.MediaListener

package com.satr.tv

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService

/** Empty on purpose: Android only lets apps read media sessions if they have a notification listener. */
class MediaListener : NotificationListenerService()

class MediaWatcher(private val ctx: Context)
{
	private val msm = ctx.getSystemService(MediaSessionManager::class.java)
	private val comp = ComponentName(ctx, MediaListener::class.java)
	private val labels = HashMap<String, String>()

	/** Null when we don't have permission. */
	fun poll(): SyncReading?
	{
		val list: List<MediaController> = try
		{
			msm?.getActiveSessions(comp) ?: emptyList()
		}
		catch(_: SecurityException) { Playback.syncGranted = false; return null }
		catch(_: Exception) { return null }
		Playback.syncGranted = true
		val others = list.filter { it.packageName != ctx.packageName }
		Playback.sessions = others.map { c ->
			val st = c.playbackState
			val state = when(st?.state)
			{
				PlaybackState.STATE_PLAYING -> "شغّال"
				PlaybackState.STATE_PAUSED -> "موقّف"
				PlaybackState.STATE_BUFFERING -> "يحمّل"
				PlaybackState.STATE_STOPPED -> "متوقف"
				null -> "بدون حالة"
				else -> "حالة ${st?.state}"
			}
			val pos = if(st == null || st.position < 0) "ما يعطي الوقت" else "الوقت ${Ui.clock(st.position)}"
			"${label(c.packageName)} · $state · $pos"
		}
		val c = others.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
			?: others.firstOrNull {
				val s = it.playbackState?.state
				s == PlaybackState.STATE_PAUSED || s == PlaybackState.STATE_BUFFERING
			}
			?: return SyncReading(null, null, false, null)
		val st = c.playbackState ?: return SyncReading(c.packageName, label(c.packageName), false, null)
		val playing = st.state == PlaybackState.STATE_PLAYING
		var pos: Long? = null
		if(st.position != PlaybackState.PLAYBACK_POSITION_UNKNOWN && st.position >= 0)
		{
			var p = st.position
			if(playing && st.lastPositionUpdateTime > 0)
				p += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
			pos = p
		}
		return SyncReading(c.packageName, label(c.packageName), playing, pos)
	}

	private fun label(pkg: String): String = labels.getOrPut(pkg) {
		try
		{
			val pm = ctx.packageManager
			pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
		}
		catch(_: Exception) { pkg }
	}
}
