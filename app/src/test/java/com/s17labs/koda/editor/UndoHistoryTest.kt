package com.s17labs.koda.editor

import org.junit.Assert.*
import org.junit.Test

class UndoHistoryTest {

    @Test
    fun undoRedo_restoresInsertedTextAndCursor() {
        val history = UndoHistory()
        history.record("hello", "hello!", 5, 6, 1_000)
        val undone = history.undo("hello!")
        assertEquals("hello" to 5, undone)
        val redone = history.redo("hello")
        assertEquals("hello!" to 6, redone)
    }

    @Test
    fun typingBurst_groupsIntoOneUndoStep() {
        val history = UndoHistory(groupWindowMs = 600)
        history.record("", "a", 0, 1, 1_000)
        history.record("a", "ab", 1, 2, 1_200)
        history.record("ab", "abc", 2, 3, 1_400)
        assertEquals(1, history.undoCount)
        assertEquals("" to 0, history.undo("abc"))
    }

    @Test
    fun bounds_dropOldestEditsWhenOverEntryLimit() {
        val history = UndoHistory(maxEntries = 3, maxChars = 1_000_000, groupWindowMs = 0)
        history.record("", "a", 0, 1, 1)
        history.record("a", "ab", 1, 2, 10)
        history.record("ab", "abc", 2, 3, 20)
        history.record("abc", "abcd", 3, 4, 30)
        assertEquals(3, history.undoCount)
        assertEquals("abc" to 3, history.undo("abcd"))
        assertEquals("ab" to 2, history.undo("abc"))
        assertEquals("a" to 1, history.undo("ab"))
        assertNull(history.undo("a"))
    }

    @Test
    fun bounds_dropOldestEditsWhenOverCharBudget() {
        val history = UndoHistory(maxEntries = 50, maxChars = 6, groupWindowMs = 0)
        history.record("", "aaaa", 0, 4, 1)
        history.record("aaaa", "aaaabbbb", 4, 8, 10)
        assertTrue(history.storedChars() <= 6)
        assertEquals(1, history.undoCount)
    }

    @Test
    fun newEdit_clearsRedo() {
        val history = UndoHistory(groupWindowMs = 0)
        history.record("a", "ab", 1, 2, 1)
        history.undo("ab")
        assertTrue(history.canRedo)
        history.record("a", "ac", 1, 2, 20)
        assertFalse(history.canRedo)
    }
}
