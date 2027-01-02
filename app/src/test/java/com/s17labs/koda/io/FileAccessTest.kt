package com.s17labs.koda.io

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

class FileAccessTest {

    @Test
    fun readUtf8_returnsFileText() {
        val text = FileAccess.readUtf8(ByteArrayInputStream("hello\nworld".toByteArray()))
        assertEquals("hello\nworld", text)
    }

    @Test
    fun readUtf8_rejectsOversizedFiles() {
        val bytes = ByteArray(32) { 'a'.code.toByte() }
        try {
            FileAccess.readUtf8(ByteArrayInputStream(bytes), maxBytes = 16)
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("larger"))
        }
    }

    @Test
    fun writeUtf8_writesContent() {
        val out = ByteArrayOutputStream()
        FileAccess.writeUtf8(out, "saved")
        assertEquals("saved", out.toString("UTF-8"))
    }

    @Test
    fun writeUtf8_propagatesFailure() {
        val failing = object : OutputStream() {
            override fun write(b: Int) {
                throw IOException("disk full")
            }
        }
        try {
            FileAccess.writeUtf8(failing, "saved")
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("disk full", e.message)
        }
    }

    @Test
    fun largeFileGuard_warnsAboveThreshold() {
        assertFalse(FileAccess.isLarge(FileAccess.LARGE_FILE_BYTES))
        assertTrue(FileAccess.isLarge(FileAccess.LARGE_FILE_BYTES + 1))
        assertTrue(FileAccess.exceedsMax(FileAccess.MAX_FILE_BYTES + 1))
    }

    @Test
    fun displayNameFromPath_usesLastSegment() {
        assertEquals("notes.txt", FileAccess.displayNameFromPath("/sdcard/Notes/notes.txt"))
        assertEquals("Unknown", FileAccess.displayNameFromPath(""))
    }

    @Test
    fun contentsDiffer_detectsExternalEdits() {
        assertFalse(FileAccess.contentsDiffer("same", "same"))
        assertTrue(FileAccess.contentsDiffer("disk", "opened"))
    }
}
