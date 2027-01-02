package com.s17labs.koda.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class TextStatsTest {
    @Test
    fun lineAt_countsNewlinesBeforeCursor() {
        assertEquals(1, TextStats.lineAt("abc", 3))
        assertEquals(2, TextStats.lineAt("a\nb\nc", 3))
    }

    @Test
    fun wordCount_splitsOnWhitespace() {
        assertEquals(0, TextStats.wordCount("   "))
        assertEquals(3, TextStats.wordCount("one  two\nthree"))
    }
}
