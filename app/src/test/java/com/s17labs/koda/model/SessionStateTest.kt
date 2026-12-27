package com.s17labs.koda.model

import org.junit.Assert.*
import org.junit.Test

class SessionStateTest {

    @Test
    fun roundTrip_multipleTabs_preservesOrderActiveTabAndEdits() {
        val files = listOf(
            OpenFile(
                name = "notes.txt",
                path = "content://doc/1",
                content = "saved",
                originalContent = "saved",
                isNew = false
            ),
            OpenFile(
                name = "draft.md",
                path = "content://doc/2",
                content = "# Draft\nline | two\nline three",
                originalContent = "# Draft",
                isModified = true,
                isNew = false
            ),
            OpenFile(
                name = "newfile.txt",
                content = "untitled | edit",
                originalContent = "",
                isModified = true,
                isNew = true
            )
        )
        val restored = SessionState.parse(SessionState(files, 1).serialize())

        assertNotNull(restored)
        assertEquals(3, restored!!.files.size)
        assertEquals(1, restored.activeIndex)
        assertTrue(restored.hasUnsavedChanges)
        assertEquals(listOf("notes.txt", "draft.md", "newfile.txt"), restored.files.map { it.name })
        assertEquals("# Draft\nline | two\nline three", restored.files[1].content)
        assertEquals("# Draft", restored.files[1].originalContent)
        assertTrue(restored.files[1].isModified)
        assertTrue(restored.files[2].isNew)
        assertNull(restored.files[2].path)
        assertEquals("untitled | edit", restored.files[2].content)
    }

    @Test
    fun roundTrip_cleanSession_hasNoUnsavedChanges() {
        val files = listOf(
            OpenFile(
                name = "clean.txt",
                path = "content://doc/7",
                content = "same",
                originalContent = "same",
                isNew = false
            )
        )
        val restored = SessionState.parse(SessionState(files, 0).serialize())

        assertNotNull(restored)
        assertEquals(1, restored!!.files.size)
        assertFalse(restored.hasUnsavedChanges)
    }

    @Test
    fun roundTrip_emptySession_preservesStartPageState() {
        val restored = SessionState.parse(SessionState(emptyList(), -1).serialize())

        assertNotNull(restored)
        assertTrue(restored!!.files.isEmpty())
        assertEquals(-1, restored.activeIndex)
        assertFalse(restored.hasUnsavedChanges)
    }

    @Test
    fun serialize_clampsInvalidActiveIndex() {
        val files = listOf(
            OpenFile(name = "a.txt", isNew = true),
            OpenFile(name = "b.txt", isNew = true)
        )

        val restored = SessionState.parse(SessionState(files, 99).serialize())

        assertNotNull(restored)
        assertEquals(0, restored!!.activeIndex)
    }

    @Test
    fun parse_malformedOrWrongVersion_returnsNull() {
        assertNull(SessionState.parse(""))
        assertNull(SessionState.parse("v2\n0"))
        assertNull(SessionState.parse("v1"))
        assertNull(SessionState.parse("v1\nnot-an-index"))
        assertNull(SessionState.parse("v1\n0\nnot-base64!"))
        assertNull(SessionState.parse("v1\n0\nbm8tZGVsaW1pdGVycw=="))
    }
}
