package com.satr.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class StyleTest
{
	@Test fun mergesOnlyValidValues()
	{
		val s = Style().merge(JSONObject("""{"size": 99, "color": "#ffe14a", "bg": "box", "font": "comic", "position": "top", "bgColor": "red"}"""))
		assertEquals(12.0, s.size, 0.0)
		assertEquals("#FFE14A", s.color)
		assertEquals("box", s.bg)
		assertEquals("cairo", s.font)
		assertEquals("top", s.position)
		assertEquals("#000000", s.bgColor)
		assertEquals(s, Style().merge(s.toJson()))
	}
}
