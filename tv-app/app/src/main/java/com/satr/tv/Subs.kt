// سطر — reading subtitle files (SRT, VTT, ASS/SSA) and finding the line to show at a moment.
// Pure Kotlin (no Android classes) so it is covered by the JVM unit tests.

package com.satr.tv

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** One subtitle line. Times are in milliseconds from the start of the film. */
data class Cue(val start: Long, val end: Long, val text: String)

object Subs
{
	class Decoded(val text: String, val encoding: String)

	/**
	 * Turns the file's bytes into text. Many Arabic subtitle files are Windows-1256, not UTF-8;
	 * reading them as UTF-8 gives garbage, so we only accept UTF-8 when every byte is valid UTF-8.
	 */
	fun decode(bytes: ByteArray): Decoded
	{
		val b = bytes
		if(b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
			return Decoded(String(b, 3, b.size - 3, Charsets.UTF_8), "utf-8")
		if(b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte())
			return Decoded(String(b, 2, b.size - 2, Charsets.UTF_16LE), "utf-16")
		if(b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte())
			return Decoded(String(b, 2, b.size - 2, Charsets.UTF_16BE), "utf-16")
		// UTF-16 without a BOM: lots of zero bytes on one side
		if(b.size >= 4)
		{
			var evenZeros = 0
			var oddZeros = 0
			for(i in b.indices)
				if(b[i] == 0.toByte()) { if(i % 2 == 0) evenZeros++ else oddZeros++ }
			if(oddZeros > b.size / 4 && evenZeros < b.size / 20)
				return Decoded(String(b, Charsets.UTF_16LE), "utf-16")
			if(evenZeros > b.size / 4 && oddZeros < b.size / 20)
				return Decoded(String(b, Charsets.UTF_16BE), "utf-16")
		}
		try
		{
			val dec = Charsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
			return Decoded(dec.decode(ByteBuffer.wrap(b)).toString(), "utf-8")
		}
		catch(_: CharacterCodingException) { }
		return Decoded(String(b, Charset.forName("windows-1256")), "windows-1256")
	}

	private val ARROW = Regex("""((?:\d+:)?\d{1,2}:\d{1,2}[.,]\d{1,3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{1,2}[.,]\d{1,3})""")
	private val NUMBER_LINE = Regex("""^\s*\d+\s*$""")

	/** "01:02:03,450" / "02:03.4" / "0:01:02.34" (ASS) -> milliseconds */
	fun time(s: String): Long
	{
		val parts = s.trim().replace(',', '.').split(':')
		val last = parts.last()
		val dot = last.indexOf('.')
		val sec = (if(dot >= 0) last.substring(0, dot) else last).toLong()
		val frac = if(dot >= 0) last.substring(dot + 1) else "0"
		val ms = (frac + "000").substring(0, 3).toLong()
		val min = if(parts.size >= 2) parts[parts.size - 2].toLong() else 0L
		val hour = if(parts.size >= 3) parts[parts.size - 3].toLong() else 0L
		return ((hour * 60 + min) * 60 + sec) * 1000 + ms
	}

	/** Strips formatting tags (<i>, {\an8}, …) but keeps the words and line breaks. */
	fun clean(t: String): String = t
		.replace(Regex("""\{[^}]*\}"""), "")
		.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
		.replace(Regex("""<[^>]*>"""), "")
		.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
		.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

	fun parse(input: String): List<Cue>
	{
		val text = input.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
		val out = ArrayList<Cue>()
		val lines = text.split('\n')
		val isAss = lines.any { it.trimStart().startsWith("Dialogue:", ignoreCase = true) }
		if(isAss)
		{
			var format = listOf("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text")
			for(raw in lines)
			{
				val l = raw.trim()
				if(l.startsWith("Format:", ignoreCase = true) && l.contains("text", ignoreCase = true))
					format = l.substring(7).split(',').map { it.trim().lowercase() }
				else if(l.startsWith("Dialogue:", ignoreCase = true))
				{
					val ti = format.indexOf("text")
					val si = format.indexOf("start")
					val ei = format.indexOf("end")
					if(ti < 0 || si < 0 || ei < 0) continue
					val p = l.substring(9).split(',', limit = ti + 1)
					if(p.size <= ti) continue
					val t = clean(p[ti])
					if(t.isEmpty()) continue
					try { out.add(Cue(time(p[si]), time(p[ei]), t)) } catch(_: NumberFormatException) { }
				}
			}
		}
		else
		{
			var i = 0
			while(i < lines.size)
			{
				val m = ARROW.find(lines[i])
				if(m == null) { i++; continue }
				val body = ArrayList<String>()
				var j = i + 1
				while(j < lines.size && lines[j].isNotBlank() && !ARROW.containsMatchIn(lines[j]) &&
					!(NUMBER_LINE.matches(lines[j]) && j + 1 < lines.size && ARROW.containsMatchIn(lines[j + 1])))
				{
					body.add(lines[j])
					j++
				}
				val t = clean(body.joinToString("\n"))
				if(t.isNotEmpty())
					try { out.add(Cue(time(m.groupValues[1]), time(m.groupValues[2]), t)) } catch(_: NumberFormatException) { }
				i = j
			}
		}
		return out
			.map { if(it.end <= it.start) it.copy(end = it.start + 2000) else it }
			.sortedBy { it.start }
	}

	private fun stamp(ms: Long): String
	{
		val h = ms / 3_600_000
		val m = ms / 60_000 % 60
		val s = ms / 1000 % 60
		return "%02d:%02d:%02d,%03d".format(java.util.Locale.ROOT, h, m, s, ms % 1000)
	}

	/** Writes cues as a clean UTF-8 SRT (how every file is kept on the TV). */
	fun toSrt(cues: List<Cue>): String
	{
		val sb = StringBuilder()
		cues.forEachIndexed { i, c ->
			sb.append(i + 1).append('\n')
				.append(stamp(c.start)).append(" --> ").append(stamp(c.end)).append('\n')
				.append(c.text).append("\n\n")
		}
		return sb.toString()
	}

	/**
	 * "This line is being said now": from one or two (film time, cue start) pairs, works out where the
	 * subtitles sit on this copy of the film. A line is shown at film time = cue.start * scale + offset.
	 * One pair fixes the offset (different intro); two pairs far apart also fix the speed
	 * (a 25 fps file on a 23.976 fps copy drifts further every minute).
	 */
	fun fit(anchors: List<Pair<Long, Long>>, scale: Double): Pair<Long, Double>
	{
		val (t2, c2) = anchors.last()
		if(anchors.size >= 2)
		{
			val far = anchors.dropLast(1).maxByOrNull { kotlin.math.abs(it.second - c2) }!!
			val (t1, c1) = far
			if(kotlin.math.abs(c2 - c1) >= 60_000)
			{
				val s = (t2 - t1).toDouble() / (c2 - c1).toDouble()
				if(s in 0.9..1.1)
					return Pair((t2 - c2 * s).toLong(), s)
			}
		}
		return Pair((t2 - c2 * scale).toLong(), scale)
	}

	/** Index of the last cue that starts at or before [t], or -1. */
	fun indexAt(cues: List<Cue>, t: Long): Int
	{
		var lo = 0
		var hi = cues.size - 1
		var ans = -1
		while(lo <= hi)
		{
			val mid = (lo + hi) ushr 1
			if(cues[mid].start <= t) { ans = mid; lo = mid + 1 } else hi = mid - 1
		}
		return ans
	}

	/** The lines on screen at time [t] (more than one when they overlap). */
	fun active(cues: List<Cue>, t: Long): List<Cue>
	{
		val last = indexAt(cues, t)
		if(last < 0) return emptyList()
		val res = ArrayList<Cue>()
		var i = last
		while(i >= 0 && i > last - 30)
		{
			val c = cues[i]
			if(c.end > t) res.add(0, c)
			i--
		}
		return res
	}
}
