// سطر — shared app state: the library, the subtitle look, the pairing code and the TV's address.

package com.satr.tv

import android.app.Application
import android.content.Context
import android.provider.Settings
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

class App : Application()
{
	override fun onCreate()
	{
		super.onCreate()
		Core.init(this)
	}
}

object Core
{
	lateinit var app: Context
	lateinit var library: Library
	@Volatile var style = Style()
	@Volatile var port = 0
	lateinit var pin: String
	private val tokens = HashSet<String>()
	private val rnd = SecureRandom()
	private var badTries = 0
	private var lockedUntil = 0L

	private fun f(name: String) = File(app.filesDir, name)

	fun init(ctx: Context) = synchronized(this) {
		if(::app.isInitialized) return@synchronized
		app = ctx.applicationContext
		library = Library(File(app.filesDir, "library"))
		style = Style.load(f("style.json"))
		pin = try { f("pin.txt").readText().trim() } catch(_: Exception) { "" }
		if(!Regex("^\\d{6}$").matches(pin))
		{
			pin = (100000 + rnd.nextInt(900000)).toString()
			f("pin.txt").writeText(pin)
		}
		try { f("tokens.txt").readLines().filter { it.isNotBlank() }.forEach { tokens.add(it.trim()) } } catch(_: Exception) { }
		Playback.autoSync = app.getSharedPreferences("satr", Context.MODE_PRIVATE).getBoolean("autoSync", true)
	}

	fun setAutoSync(on: Boolean)
	{
		Playback.autoSync = on
		app.getSharedPreferences("satr", Context.MODE_PRIVATE).edit().putBoolean("autoSync", on).apply()
	}

	fun saveStyle(s: Style)
	{
		style = s
		Style.save(f("style.json"), s)
	}

	fun tokenOk(t: String?): Boolean = t != null && synchronized(tokens) { tokens.contains(t) }

	/** Checks the 6-digit code shown on the TV. Returns a token the browser keeps, or null. */
	fun pair(code: String): String? = synchronized(this) {
		val now = System.currentTimeMillis()
		if(now < lockedUntil) throw ApiError(429, "محاولات كثيرة، انتظر دقيقة وجرب مرة ثانية")
		if(code.trim() != pin)
		{
			badTries++
			if(badTries >= 5) { lockedUntil = now + 60_000; badTries = 0 }
			return@synchronized null
		}
		badTries = 0
		val bytes = ByteArray(16)
		rnd.nextBytes(bytes)
		val t = bytes.joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
		synchronized(tokens) {
			tokens.add(t)
			f("tokens.txt").writeText(tokens.joinToString("\n"))
		}
		t
	}

	fun canOverlay(): Boolean = Settings.canDrawOverlays(app)

	/** The TV's address on the home network (Wi-Fi or cable). */
	fun ip(): String?
	{
		try
		{
			var fallback: String? = null
			for(ni in NetworkInterface.getNetworkInterfaces())
			{
				if(!ni.isUp || ni.isLoopback) continue
				for(a in ni.inetAddresses)
				{
					if(a !is Inet4Address || a.isLoopbackAddress) continue
					if(a.isSiteLocalAddress) return a.hostAddress
					if(fallback == null) fallback = a.hostAddress
				}
			}
			return fallback
		}
		catch(_: Exception) { return null }
	}

	fun url(): String = "http://${ip() ?: "…"}:${if(port == 0) 8765 else port}"
}
