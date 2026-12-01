// سطر — the subtitle clock.
// Overlay mode: our own clock (start / pause / jump / offset), optionally following the other app's
// media session (auto-sync). Player mode: the time comes from our built-in player.

package com.satr.tv

import android.os.SystemClock
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

/** Implemented by the built-in player; every call must be safe from any thread. */
interface PlayerControl
{
	fun setPlaying(play: Boolean)
	fun seekTo(ms: Long)
	fun close()
}

/** What the other app (Netflix, Shahid, …) says it is doing. */
class SyncReading(val pkg: String?, val label: String?, val playing: Boolean, val position: Long?)

object Playback
{
	private val lock = Any()

	@Volatile var path: String? = null; private set
	@Volatile var title: String = ""; private set
	@Volatile var cues: List<Cue> = emptyList(); private set
	@Volatile var mode: String = "overlay"; private set
	@Volatile var offset: Long = 0; private set
	@Volatile var running: Boolean = false; private set
	private var base = 0L
	private var startedAt = 0L

	@Volatile var autoSync = true
	@Volatile var syncGranted = false
	@Volatile var syncApp: String? = null
	@Volatile var syncHasPosition = false
	@Volatile var hidden = false
	@Volatile var suspended = false
	@Volatile var player: PlayerControl? = null
	@Volatile var playerPos = 0L
	@Volatile var playerPlaying = false
	@Volatile private var testUntil = 0L

	const val TEST_TEXT = "هذي تجربة لترجمة «سطر» ✓\nإذا تشوف هالكلام فوق الفلم، كل شي تمام"

	private fun clock() = SystemClock.elapsedRealtime()
	val active: Boolean get() = path != null

	/** Where the film is now (ms). */
	fun mediaTime(): Long = synchronized(lock) {
		when
		{
			mode == "player" -> playerPos
			running -> base + (clock() - startedAt)
			else -> base
		}
	}

	/** Film time shifted by the user's offset; cues are looked up with this. */
	fun subtitleTime(): Long = mediaTime() - offset

	fun start(path: String, cues: List<Cue>, mode: String, position: Long, offset: Long) = synchronized(lock) {
		if(this.mode == "player" && mode != "player") player?.close()
		this.path = path
		this.title = path.substringAfterLast('/').removeSuffix(".srt")
		this.cues = cues
		this.mode = mode
		this.offset = offset
		base = max(0, position)
		startedAt = clock()
		running = false
		hidden = false
		syncApp = null
		syncHasPosition = false
	}

	fun stop() = synchronized(lock) {
		val p = player
		path = null
		cues = emptyList()
		running = false
		if(mode == "player") p?.close()
		mode = "overlay"
	}

	fun setRunning(play: Boolean) = synchronized(lock) {
		if(mode == "player") { player?.setPlaying(play); return@synchronized }
		val t = mediaTime()
		base = t
		startedAt = clock()
		running = play
	}

	fun toggle() = setRunning(if(mode == "player") !playerPlaying else !running)

	fun seek(t: Long) = synchronized(lock) {
		val v = max(0, t)
		if(mode == "player") { player?.seekTo(v); playerPos = v; return@synchronized }
		base = v
		startedAt = clock()
	}

	fun nudge(d: Long) = seek(mediaTime() + d)

	fun shift(d: Long) = synchronized(lock) { offset += d }

	fun setOffset(v: Long) = synchronized(lock) { offset = v }

	/** Jump so that cue [i] is on screen now. */
	fun jump(i: Int)
	{
		val c = cues.getOrNull(i) ?: return
		seek(c.start + offset + 50)
	}

	fun test() { testUntil = clock() + 8000 }
	fun testing(): Boolean = clock() < testUntil

	/** Auto-sync: follow the other app's play/pause and, when it tells us, its exact position. */
	fun follow(r: SyncReading) = synchronized(lock) {
		syncApp = r.label ?: r.pkg
		syncHasPosition = r.position != null && r.position > 0
		if(r.pkg == null || !active || mode != "overlay" || !autoSync) return@synchronized
		val now = mediaTime()
		val pos = r.position
		if(pos != null && pos > 0)
		{
			if(abs(now - pos) > 350 || running != r.playing)
			{
				base = pos
				startedAt = clock()
			}
		}
		else if(running != r.playing)
		{
			base = now
			startedAt = clock()
		}
		running = r.playing
	}

	fun caption(): String
	{
		if(testing()) return TEST_TEXT
		if(!active) return ""
		return Subs.active(cues, subtitleTime()).joinToString("\n") { it.text }
	}

	fun state(): JSONObject
	{
		val o = JSONObject()
		val p = path
		o.put("active", p != null)
		o.put("overlayPermission", Core.canOverlay())
		o.put("autoSync", autoSync)
		o.put("sync", JSONObject().put("granted", syncGranted).put("app", syncApp ?: JSONObject.NULL).put("position", syncHasPosition))
		if(p == null) return o
		val t = mediaTime()
		val cs = cues
		o.put("path", p).put("title", title).put("mode", mode)
			.put("running", if(mode == "player") playerPlaying else running)
			.put("time", t).put("offset", offset)
			.put("index", Subs.indexAt(cs, t - offset)).put("count", cs.size)
			.put("end", cs.lastOrNull()?.end ?: 0L).put("text", caption()).put("hidden", hidden)
		return o
	}
}
