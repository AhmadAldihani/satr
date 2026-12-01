// سطر — how the subtitles look. Set from the website, used by the overlay and the built-in player.

package com.satr.tv

import org.json.JSONObject
import java.io.File

data class Style(
	val font: String = "cairo",          // cairo | tajawal | system
	val bold: Boolean = true,
	val size: Double = 5.2,              // % of screen height
	val color: String = "#FFFFFF",
	val bg: String = "shadow",           // none | shadow | box
	val bgColor: String = "#000000",
	val bgOpacity: Double = 0.65,
	val outline: Boolean = true,
	val outlineColor: String = "#000000",
	val outlineWidth: Double = 3.0,      // 0..8
	val position: String = "bottom",     // bottom | top
	val margin: Double = 7.0             // % of screen height from the edge
)
{
	fun toJson(): JSONObject = JSONObject()
		.put("font", font).put("bold", bold).put("size", size).put("color", color)
		.put("bg", bg).put("bgColor", bgColor).put("bgOpacity", bgOpacity)
		.put("outline", outline).put("outlineColor", outlineColor).put("outlineWidth", outlineWidth)
		.put("position", position).put("margin", margin)

	/** Applies only the keys present in [o], keeping values in safe ranges. */
	fun merge(o: JSONObject): Style
	{
		fun hex(key: String, cur: String): String
		{
			val v = o.optString(key, cur).trim()
			return if(Regex("^#[0-9a-fA-F]{6}$").matches(v)) v.uppercase() else cur
		}
		fun num(key: String, cur: Double, lo: Double, hi: Double): Double
		{
			val v = o.optDouble(key, cur)
			return if(v.isNaN()) cur else v.coerceIn(lo, hi)
		}
		fun pick(key: String, cur: String, allowed: List<String>): String
		{
			val v = o.optString(key, cur)
			return if(v in allowed) v else cur
		}
		return Style(
			font = pick("font", font, listOf("cairo", "tajawal", "system")),
			bold = o.optBoolean("bold", bold),
			size = num("size", size, 2.0, 12.0),
			color = hex("color", color),
			bg = pick("bg", bg, listOf("none", "shadow", "box")),
			bgColor = hex("bgColor", bgColor),
			bgOpacity = num("bgOpacity", bgOpacity, 0.0, 1.0),
			outline = o.optBoolean("outline", outline),
			outlineColor = hex("outlineColor", outlineColor),
			outlineWidth = num("outlineWidth", outlineWidth, 0.0, 8.0),
			position = pick("position", position, listOf("bottom", "top")),
			margin = num("margin", margin, 0.0, 45.0))
	}

	companion object
	{
		fun load(f: File): Style = try { Style().merge(JSONObject(f.readText())) } catch(_: Exception) { Style() }
		fun save(f: File, s: Style) { f.writeText(s.toJson().toString()) }
	}
}
