package com.satr.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubsTest
{
	private val srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>مرحبا</i>\r\nسطر ثاني\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nثاني\r\n\r\n3\n01:02:03.5 --> 01:02:04.000\nthird\n"

	@Test fun parsesSrtEvenWithoutBlankLines()
	{
		val c = Subs.parse(srt)
		assertEquals(3, c.size)
		assertEquals(Cue(1000, 2500, "مرحبا\nسطر ثاني"), c[0])
		assertEquals("ثاني", c[1].text)
		assertEquals(3723500L, c[2].start)
	}

	@Test fun parsesVtt()
	{
		val c = Subs.parse("WEBVTT\n\n00:01.000 --> 00:02.000 align:middle\nأهلاً\n\nNOTE x\n\n00:00:05.250 --> 00:00:06.000\n<v Ali>هلا</v>\n")
		assertEquals(2, c.size)
		assertEquals(1000L, c[0].start)
		assertEquals("هلا", c[1].text)
	}

	@Test fun parsesAss()
	{
		val ass = "[Script Info]\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
			"Dialogue: 0,0:00:05.00,0:00:06.20,Default,,0,0,0,,{\\an8}هلا, والله\\Nثاني"
		val c = Subs.parse(ass)
		assertEquals(1, c.size)
		assertEquals(5000L, c[0].start)
		assertEquals(6200L, c[0].end)
		assertEquals("هلا, والله\nثاني", c[0].text)
	}

	@Test fun detectsWindows1256()
	{
		val bytes = srt.toByteArray(Charset.forName("windows-1256"))
		val d = Subs.decode(bytes)
		assertEquals("windows-1256", d.encoding)
		assertEquals("مرحبا\nسطر ثاني", Subs.parse(d.text)[0].text)
	}

	@Test fun detectsUtf8AndUtf16()
	{
		assertEquals("utf-8", Subs.decode(srt.toByteArray(Charsets.UTF_8)).encoding)
		val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + srt.toByteArray(Charsets.UTF_8)
		assertEquals(3, Subs.parse(Subs.decode(bom).text).size)
		val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + srt.toByteArray(Charsets.UTF_16LE)
		assertEquals("utf-16", Subs.decode(le).encoding)
		assertEquals(3, Subs.parse(Subs.decode(le).text).size)
	}

	@Test fun roundTripsThroughSrt()
	{
		val c = Subs.parse(srt)
		assertEquals(c, Subs.parse(Subs.toSrt(c)))
	}

	@Test fun findsActiveLines()
	{
		val c = listOf(Cue(0, 10_000, "طويل"), Cue(1000, 2000, "أ"), Cue(3000, 4000, "ب"))
		assertEquals(listOf("طويل", "أ"), Subs.active(c, 1500).map { it.text })
		assertEquals(listOf("طويل"), Subs.active(c, 2500).map { it.text })
		assertTrue(Subs.active(c, 20_000).isEmpty())
		assertTrue(Subs.active(c, -5).isEmpty())
		assertEquals(2, Subs.indexAt(c, 3500))
	}

	@Test fun fixesZeroLengthLines()
	{
		val c = Subs.parse("1\n00:00:05,000 --> 00:00:05,000\nx\n")
		assertEquals(7000L, c[0].end)
	}

	@Test fun savesWithWesternDigitsOnAnArabicTv()
	{
		val old = java.util.Locale.getDefault()
		try
		{
			java.util.Locale.setDefault(java.util.Locale("ar", "SA"))
			val c = Subs.parse(srt)
			val out = Subs.toSrt(c)
			assertTrue(out.contains("00:00:01,000 --> 00:00:02,500"))
			assertEquals(c, Subs.parse(out))
		}
		finally { java.util.Locale.setDefault(old) }
	}
}
