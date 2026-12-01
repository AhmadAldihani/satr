// سطر — the subtitle library kept on the TV: folders are real folders, every subtitle is a UTF-8 .srt.
// Also remembers per file: where you stopped, the timing offset, and when you last played it.
// Uses only java.io + org.json so the JVM unit tests can run it.

package com.satr.tv

import org.json.JSONObject
import java.io.File

class ApiError(val code: Int, message: String) : Exception(message)

class Library(val root: File)
{
	data class FolderInfo(val name: String, val path: String, val count: Int)
	data class FileInfo(val name: String, val path: String, val size: Long, val cues: Int,
		val pos: Long, val offset: Long, val last: Long, val scale: Double = 1.0)
	data class Listing(val path: String, val folders: List<FolderInfo>, val files: List<FileInfo>)
	data class Saved(val path: String, val cues: Int, val encoding: String)

	private val metaFile = File(root, ".meta.json")
	private val lock = Any()
	private var meta: JSONObject

	init
	{
		root.mkdirs()
		meta = try { JSONObject(metaFile.readText()) } catch(_: Exception) { JSONObject() }
	}

	// ---------- paths ----------

	fun cleanName(name: String): String
	{
		val n = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ").replace(Regex("""\s+"""), " ").trim()
		if(n.isEmpty() || n == "." || n == ".." || n.startsWith("."))
			throw ApiError(400, "الاسم غير صالح")
		return if(n.length > 120) n.substring(0, 120).trim() else n
	}

	fun norm(path: String?): String
	{
		if(path == null) return ""
		val parts = path.split('/').map { it.trim() }.filter { it.isNotEmpty() }
		for(p in parts)
			if(p == "." || p == ".." || p.startsWith(".") || p.contains('\\'))
				throw ApiError(400, "مسار غير صالح")
		return parts.joinToString("/")
	}

	fun file(path: String?): File
	{
		val p = norm(path)
		val f = if(p.isEmpty()) root else File(root, p)
		if(!f.canonicalPath.startsWith(root.canonicalPath))
			throw ApiError(400, "مسار غير صالح")
		return f
	}

	private fun join(dir: String, name: String) = if(dir.isEmpty()) name else "$dir/$name"
	private fun parentOf(path: String) = path.substringBeforeLast('/', "")
	private fun isSub(f: File) = f.isFile && f.name.endsWith(".srt", ignoreCase = true) && !f.name.startsWith(".")
	private fun isDir(f: File) = f.isDirectory && !f.name.startsWith(".")

	// ---------- meta ----------

	private fun saveMeta()
	{
		val tmp = File(root, ".meta.json.tmp")
		tmp.writeText(meta.toString())
		if(!tmp.renameTo(metaFile))
		{
			metaFile.writeText(meta.toString())
			tmp.delete()
		}
	}

	private fun m(path: String): JSONObject? = meta.optJSONObject(path)

	private fun mOrNew(path: String): JSONObject
	{
		var o = meta.optJSONObject(path)
		if(o == null) { o = JSONObject(); meta.put(path, o) }
		return o
	}

	/** Moves/renames remembered info along with the file or folder. */
	private fun moveMeta(from: String, to: String)
	{
		val keys = meta.keys().asSequence().toList()
		for(k in keys)
		{
			val nk = when
			{
				k == from -> to
				k.startsWith("$from/") -> to + k.substring(from.length)
				else -> null
			} ?: continue
			meta.put(nk, meta.get(k))
			meta.remove(k)
		}
	}

	private fun dropMeta(path: String)
	{
		val keys = meta.keys().asSequence().toList()
		for(k in keys)
			if(k == path || k.startsWith("$path/")) meta.remove(k)
	}

	private fun info(f: File, path: String): FileInfo
	{
		val o = m(path)
		return FileInfo(f.name.removeSuffix(".srt").removeSuffix(".SRT"), path, f.length(),
			o?.optInt("n", -1) ?: -1, o?.optLong("pos", 0) ?: 0, o?.optLong("off", 0) ?: 0, o?.optLong("last", 0) ?: 0,
			o?.optDouble("sc", 1.0) ?: 1.0)
	}

	// ---------- reading ----------

	fun list(path: String?): Listing = synchronized(lock) {
		val p = norm(path)
		val dir = file(p)
		if(!dir.isDirectory) throw ApiError(404, "المجلد غير موجود")
		val kids = dir.listFiles()?.toList() ?: emptyList()
		val folders = kids.filter { isDir(it) }.sortedBy { it.name.lowercase() }.map { d ->
			FolderInfo(d.name, join(p, d.name), d.listFiles()?.count { isSub(it) || isDir(it) } ?: 0)
		}
		val files = kids.filter { isSub(it) }.sortedBy { it.name.lowercase() }.map { info(it, join(p, it.name)) }
		Listing(p, folders, files)
	}

	fun search(q: String): List<FileInfo> = synchronized(lock) {
		val needle = q.trim().lowercase()
		if(needle.isEmpty()) return@synchronized emptyList()
		root.walkTopDown()
			.onEnter { it == root || !it.name.startsWith(".") }
			.filter { isSub(it) && it.name.lowercase().contains(needle) }
			.map { info(it, it.relativeTo(root).invariantSeparatorsPath) }
			.sortedBy { it.name.lowercase() }
			.take(200)
			.toList()
	}

	fun recent(n: Int): List<FileInfo> = synchronized(lock) {
		meta.keys().asSequence().toList()
			.mapNotNull { k -> val l = m(k)?.optLong("last", 0) ?: 0; if(l > 0) k to l else null }
			.sortedByDescending { it.second }
			.mapNotNull { (k, _) -> val f = File(root, k); if(isSub(f)) info(f, k) else null }
			.take(n)
	}

	fun read(path: String?): List<Cue>
	{
		val f = file(path)
		if(!isSub(f)) throw ApiError(404, "الملف غير موجود")
		return Subs.parse(f.readText(Charsets.UTF_8))
	}

	fun fileInfo(path: String?): FileInfo = synchronized(lock) {
		val p = norm(path)
		val f = file(p)
		if(!isSub(f)) throw ApiError(404, "الملف غير موجود")
		info(f, p)
	}

	// ---------- changes ----------

	/** Stores an uploaded subtitle (any encoding / format) as UTF-8 SRT inside [dir]. */
	fun save(dir: String?, fileName: String, bytes: ByteArray): Saved = synchronized(lock) {
		val d = norm(dir)
		val folder = file(d)
		if(!folder.isDirectory) throw ApiError(404, "المجلد غير موجود")
		val decoded = Subs.decode(bytes)
		val cues = Subs.parse(decoded.text)
		if(cues.isEmpty()) throw ApiError(400, "ما لقيت أي جملة مترجمة في الملف")
		val base = cleanName(fileName.substringBeforeLast('.').ifBlank { fileName })
		var name = "$base.srt"
		var i = 2
		while(File(folder, name).exists()) { name = "$base ($i).srt"; i++ }
		File(folder, name).writeText(Subs.toSrt(cues), Charsets.UTF_8)
		val path = join(d, name)
		mOrNew(path).put("n", cues.size).put("enc", decoded.encoding).put("added", System.currentTimeMillis())
		saveMeta()
		Saved(path, cues.size, decoded.encoding)
	}

	fun mkdir(dir: String?, name: String): String = synchronized(lock) {
		val d = norm(dir)
		val parent = file(d)
		if(!parent.isDirectory) throw ApiError(404, "المجلد غير موجود")
		val n = cleanName(name)
		val f = File(parent, n)
		if(f.exists()) throw ApiError(409, "فيه شي بنفس الاسم")
		if(!f.mkdirs()) throw ApiError(500, "ما قدرت أسوي المجلد")
		join(d, n)
	}

	fun rename(path: String?, newName: String): String = synchronized(lock) {
		val p = norm(path)
		if(p.isEmpty()) throw ApiError(400, "ما تقدر تغيّر اسم المكتبة")
		val f = file(p)
		if(!f.exists()) throw ApiError(404, "غير موجود")
		var n = cleanName(newName)
		if(f.isFile && !n.endsWith(".srt", ignoreCase = true)) n = "$n.srt"
		val to = File(f.parentFile, n)
		if(to.exists() && to.canonicalPath != f.canonicalPath) throw ApiError(409, "فيه شي بنفس الاسم")
		if(!f.renameTo(to)) throw ApiError(500, "ما قدرت أغيّر الاسم")
		val np = join(parentOf(p), n)
		moveMeta(p, np)
		saveMeta()
		np
	}

	fun move(path: String?, toDir: String?): String = synchronized(lock) {
		val p = norm(path)
		val d = norm(toDir)
		if(p.isEmpty()) throw ApiError(400, "ما تقدر تنقل المكتبة")
		val f = file(p)
		val dest = file(d)
		if(!f.exists()) throw ApiError(404, "غير موجود")
		if(!dest.isDirectory) throw ApiError(404, "المجلد غير موجود")
		if(d == p || d.startsWith("$p/")) throw ApiError(400, "ما تقدر تنقل مجلد داخل نفسه")
		val to = File(dest, f.name)
		if(to.exists()) throw ApiError(409, "فيه شي بنفس الاسم في المجلد هذا")
		if(!f.renameTo(to)) throw ApiError(500, "ما قدرت أنقله")
		val np = join(d, f.name)
		moveMeta(p, np)
		saveMeta()
		np
	}

	fun delete(path: String?) = synchronized(lock) {
		val p = norm(path)
		if(p.isEmpty()) throw ApiError(400, "ما تقدر تحذف المكتبة كلها")
		val f = file(p)
		if(!f.exists()) throw ApiError(404, "غير موجود")
		if(!f.deleteRecursively()) throw ApiError(500, "ما قدرت أحذفه")
		dropMeta(p)
		saveMeta()
	}

	/** Remembers where you are in a film and its timing offset. */
	fun progress(path: String, pos: Long, offset: Long, touch: Boolean, scale: Double? = null) = synchronized(lock) {
		val p = norm(path)
		if(!isSub(file(p))) return@synchronized
		val o = mOrNew(p).put("pos", pos).put("off", offset)
		if(scale != null) o.put("sc", scale)
		if(touch) o.put("last", System.currentTimeMillis())
		saveMeta()
	}
}
