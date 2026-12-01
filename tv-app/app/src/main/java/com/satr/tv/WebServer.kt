// سطر — the website, served by the TV itself on the home network.
// Pages come from assets/web; /api/* manages the library, the subtitle look and the remote control.
// NanoHTTPD answers every request on its own thread (lesson 7: no network on the main thread).

package com.satr.tv

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream

class WebServer(private val ctx: Context, port: Int) : NanoHTTPD(port)
{
	private val lib get() = Core.library

	override fun serve(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response
	{
		return try
		{
			val uri = session.uri ?: "/"
			if(uri.startsWith("/api/")) api(session, uri.removePrefix("/api/").trimEnd('/'))
			else static(uri)
		}
		catch(e: ApiError) { json(e.code, JSONObject().put("error", e.message)) }
		catch(e: Exception)
		{
			Log.e("SatrWeb", "request failed", e)
			json(500, JSONObject().put("error", e.message ?: "صار خطأ"))
		}
	}

	// ---------- helpers ----------

	private fun status(code: Int): NanoHTTPD.Response.IStatus = object : NanoHTTPD.Response.IStatus
	{
		override fun getDescription(): String = "$code " + when(code)
		{
			200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
			409 -> "Conflict"; 413 -> "Payload Too Large"; 429 -> "Too Many Requests"; else -> "Internal Server Error"
		}
		override fun getRequestStatus(): Int = code
	}

	private fun json(code: Int, o: Any): NanoHTTPD.Response
	{
		val r = NanoHTTPD.newFixedLengthResponse(status(code), "application/json; charset=utf-8", o.toString())
		r.addHeader("Cache-Control", "no-store")
		return r
	}

	private fun ok(o: Any) = json(200, o)

	private fun body(s: NanoHTTPD.IHTTPSession): ByteArray
	{
		val len = s.headers["content-length"]?.trim()?.toLongOrNull() ?: 0L
		if(len > 20L * 1024 * 1024) throw ApiError(413, "الملف كبير مرة")
		if(len <= 0) return ByteArray(0)
		val buf = ByteArray(len.toInt())
		DataInputStream(s.inputStream).readFully(buf)
		return buf
	}

	private fun bodyJson(s: NanoHTTPD.IHTTPSession): JSONObject
	{
		val b = body(s)
		if(b.isEmpty()) return JSONObject()
		return try { JSONObject(String(b, Charsets.UTF_8)) } catch(_: Exception) { throw ApiError(400, "طلب غير صالح") }
	}

	private fun param(s: NanoHTTPD.IHTTPSession, k: String): String? = s.parameters[k]?.firstOrNull()

	private fun fileJson(f: Library.FileInfo) = JSONObject()
		.put("name", f.name).put("path", f.path).put("size", f.size).put("cues", f.cues)
		.put("pos", f.pos).put("offset", f.offset).put("last", f.last).put("scale", f.scale)

	// ---------- static pages ----------

	private fun static(uri: String): NanoHTTPD.Response
	{
		val clean = uri.substringBefore('?')
		val path = when(clean)
		{
			"/", "/index.html" -> "web/index.html"
			"/remote", "/remote.html" -> "web/remote.html"
			else -> if(clean.startsWith("/fonts/")) "fonts/" + clean.removePrefix("/fonts/") else "web" + clean
		}
		if(path.contains("..")) return json(404, JSONObject().put("error", "غير موجود"))
		val mime = when(path.substringAfterLast('.', "").lowercase())
		{
			"html" -> "text/html; charset=utf-8"
			"js" -> "application/javascript; charset=utf-8"
			"css" -> "text/css; charset=utf-8"
			"svg" -> "image/svg+xml"
			"png" -> "image/png"
			"ttf" -> "font/ttf"
			"json" -> "application/json"
			else -> "application/octet-stream"
		}
		return try
		{
			val bytes = ctx.assets.open(path).use { it.readBytes() }
			val r = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime, bytes.inputStream(), bytes.size.toLong())
			r.addHeader("Cache-Control", if(path.startsWith("fonts/")) "max-age=604800" else "no-cache")
			r
		}
		catch(_: Exception) { json(404, JSONObject().put("error", "غير موجود")) }
	}

	// ---------- API ----------

	private fun api(s: NanoHTTPD.IHTTPSession, name: String): NanoHTTPD.Response
	{
		val post = s.method == NanoHTTPD.Method.POST
		when(name)
		{
			"info" -> return ok(JSONObject()
				.put("app", "سطر").put("version", Updater.current(ctx)).put("device", Build.MODEL)
				.put("paired", Core.tokenOk(s.headers["x-token"])))
			"pair" -> {
				val code = bodyJson(s).optString("pin", "")
				val token = Core.pair(code) ?: throw ApiError(403, "الرمز غلط. شوف الرمز اللي على شاشة التلفزيون")
				return ok(JSONObject().put("token", token))
			}
		}
		if(!Core.tokenOk(s.headers["x-token"]))
		{
			if(post) body(s)
			throw ApiError(401, "لازم تربط الجهاز أول برمز التلفزيون")
		}
		return when(name)
		{
			"list" -> {
				val l = lib.list(param(s, "path"))
				val folders = JSONArray()
				l.folders.forEach { folders.put(JSONObject().put("name", it.name).put("path", it.path).put("count", it.count)) }
				val files = JSONArray()
				l.files.forEach { files.put(fileJson(it)) }
				ok(JSONObject().put("path", l.path).put("folders", folders).put("files", files))
			}
			"search" -> {
				val arr = JSONArray()
				lib.search(param(s, "q") ?: "").forEach { arr.put(fileJson(it)) }
				ok(JSONObject().put("files", arr))
			}
			"recent" -> {
				val arr = JSONArray()
				lib.recent(12).forEach { arr.put(fileJson(it)) }
				ok(JSONObject().put("files", arr))
			}
			"file" -> {
				val p = param(s, "path")
				val cues = lib.read(p)
				val arr = JSONArray()
				cues.forEach { arr.put(JSONArray().put(it.start).put(it.end).put(it.text)) }
				ok(fileJson(lib.fileInfo(p)).put("lines", arr))
			}
			"upload" -> {
				if(!post) throw ApiError(400, "استخدم POST")
				val data = body(s)
				val r = lib.save(param(s, "dir"), param(s, "name") ?: "ترجمة.srt", data)
				ok(JSONObject().put("path", r.path).put("cues", r.cues).put("encoding", r.encoding))
			}
			"mkdir" -> {
				val b = bodyJson(s)
				ok(JSONObject().put("path", lib.mkdir(b.optString("dir", ""), b.optString("name", ""))))
			}
			"rename" -> {
				val b = bodyJson(s)
				ok(JSONObject().put("path", lib.rename(b.optString("path", ""), b.optString("name", ""))))
			}
			"move" -> {
				val b = bodyJson(s)
				ok(JSONObject().put("path", lib.move(b.optString("path", ""), b.optString("to", ""))))
			}
			"delete" -> {
				val b = bodyJson(s)
				val p = b.optString("path", "")
				if(Playback.path == p || (Playback.path?.startsWith("$p/") == true)) Playback.stop()
				lib.delete(p)
				ok(JSONObject().put("ok", true))
			}
			"style" -> {
				if(post) Core.saveStyle(Core.style.merge(bodyJson(s)))
				ok(Core.style.toJson())
			}
			"state" -> ok(Playback.state())
			"cmd" -> {
				command(bodyJson(s))
				ok(Playback.state())
			}
			else -> throw ApiError(404, "غير موجود")
		}
	}

	private fun command(b: JSONObject)
	{
		when(b.optString("cmd"))
		{
			"start" -> {
				val p = b.optString("path", "")
				val cues = lib.read(p)
				val info = lib.fileInfo(p)
				val resume = b.optBoolean("resume", false)
				Playback.start(info.path, cues, "overlay", if(resume) info.pos else 0L, info.offset, info.scale)
				lib.progress(info.path, if(resume) info.pos else 0L, info.offset, true)
			}
			"playUrl" -> {
				val p = b.optString("path", "")
				val url = b.optString("url", "").trim()
				if(!url.startsWith("http://") && !url.startsWith("https://")) throw ApiError(400, "الرابط لازم يبدأ بـ http")
				lib.read(p)
				val i = Intent(ctx, PlayerActivity::class.java)
					.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
					.putExtra(PlayerActivity.EXTRA_URI, url)
					.putExtra(PlayerActivity.EXTRA_SUB, p)
					.putExtra(PlayerActivity.EXTRA_RESUME, b.optBoolean("resume", false))
				ctx.startActivity(i)
			}
			"stop" -> Playback.stop()
			"toggle" -> Playback.toggle()
			"play" -> Playback.setRunning(true)
			"pause" -> Playback.setRunning(false)
			"seek" -> Playback.seek(b.optLong("t", 0))
			"nudge" -> Playback.nudge(b.optLong("d", 0))
			"shift" -> { Playback.shift(b.optLong("d", 0)); saveOffset() }
			"offset" -> { Playback.setOffset(b.optLong("v", 0)); saveOffset() }
			"synchere" -> { if(!Playback.syncHere(b.optInt("i", -1))) throw ApiError(400, "جملة غير موجودة"); saveOffset() }
			"resetsync" -> { Playback.resetSync(); saveOffset() }
			"jump" -> Playback.jump(b.optInt("i", -1))
			"hide" -> Playback.hidden = b.optBoolean("v", !Playback.hidden)
			"autosync" -> Core.setAutoSync(b.optBoolean("v", !Playback.autoSync))
			"test" -> Playback.test()
			else -> throw ApiError(400, "أمر غير معروف")
		}
	}

	private fun saveOffset()
	{
		val p = Playback.path ?: return
		lib.progress(p, Playback.mediaTime(), Playback.offset, false, Playback.scale)
	}
}
