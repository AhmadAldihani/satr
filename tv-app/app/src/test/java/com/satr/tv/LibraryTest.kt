package com.satr.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files

class LibraryTest
{
	private val srt = "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n\n2\n00:00:03,000 --> 00:00:04,000\nكيفك\n"
	private fun lib() = Library(Files.createTempDirectory("satr").toFile())

	@Test fun foldersFilesRenameMoveDelete()
	{
		val l = lib()
		assertEquals("أفلام أكشن", l.mkdir("", "أفلام أكشن"))
		assertEquals("أفلام أكشن/الموسم الأول", l.mkdir("أفلام أكشن", "الموسم الأول"))
		val s = l.save("أفلام أكشن", "Heat.1995.ar.srt", srt.toByteArray(Charset.forName("windows-1256")))
		assertEquals("أفلام أكشن/Heat.1995.ar.srt", s.path)
		assertEquals(2, s.cues)
		assertEquals("windows-1256", s.encoding)
		assertEquals("مرحبا", l.read(s.path)[0].text)

		// same name again gets "(2)"
		assertEquals("أفلام أكشن/Heat.1995.ar (2).srt", l.save("أفلام أكشن", "Heat.1995.ar.srt", srt.toByteArray()).path)

		val root = l.list("")
		assertEquals(1, root.folders.size)
		assertEquals(3, root.folders[0].count)
		val inside = l.list("أفلام أكشن")
		assertEquals(2, inside.files.size)
		assertEquals(2, inside.files[0].cues)

		l.progress(s.path, 65_000, -1500, true)
		val renamed = l.rename(s.path, "هيت")
		assertEquals("أفلام أكشن/هيت.srt", renamed)
		assertEquals(65_000L, l.fileInfo(renamed).pos)
		assertEquals(-1500L, l.fileInfo(renamed).offset)

		val moved = l.move(renamed, "أفلام أكشن/الموسم الأول")
		assertEquals("أفلام أكشن/الموسم الأول/هيت.srt", moved)
		assertEquals(65_000L, l.fileInfo(moved).pos)
		assertEquals(listOf(moved), l.recent(5).map { it.path })

		// renaming the folder keeps the remembered progress of files inside it
		val folder = l.rename("أفلام أكشن", "أكشن")
		assertEquals("أكشن", folder)
		assertEquals(65_000L, l.fileInfo("أكشن/الموسم الأول/هيت.srt").pos)

		assertEquals(1, l.search("هي").size)
		assertEquals(0, l.search("zzz").size)

		l.delete("أكشن/الموسم الأول")
		assertTrue(l.recent(5).isEmpty())
		assertEquals(0, l.list("أكشن").folders.size)

		// remembered info survives a restart
		l.progress("أكشن/Heat.1995.ar (2).srt", 1000, 500, true)
		val again = Library(l.root)
		assertEquals(500L, again.fileInfo("أكشن/Heat.1995.ar (2).srt").offset)
	}

	@Test fun refusesBadPathsAndEmptyFiles()
	{
		val l = lib()
		for(bad in listOf("../x", "a/../../x", ".meta.json"))
			try { l.list(bad); fail(bad) } catch(e: ApiError) { assertEquals(400, e.code) }
		try { l.save("", "x.srt", "no subtitles here".toByteArray()); fail() } catch(e: ApiError) { assertEquals(400, e.code) }
		try { l.mkdir("", "../evil"); fail() } catch(_: ApiError) { }
		assertFalse(File(l.root.parentFile, "evil").exists())
		l.mkdir("", "A")
		try { l.move("A", "A"); fail() } catch(e: ApiError) { assertEquals(400, e.code) }
		try { l.mkdir("", "A"); fail() } catch(e: ApiError) { assertEquals(409, e.code) }
	}
}
