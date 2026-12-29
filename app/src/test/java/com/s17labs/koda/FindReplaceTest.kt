package com.s17labs.koda

import org.junit.Assert.assertEquals
import org.junit.Test

class FindReplaceTest {
    @Test fun countCaseInsensitive() { assertEquals(3, FindReplace.count("Koda koda KODA", "koda")) }
    @Test fun countEmptyQuery() { assertEquals(0, FindReplace.count("abc", "")) }
    @Test fun findNextWraps() {
        assertEquals(5, FindReplace.findNext("a koda b koda", "koda", 3))
        assertEquals(2, FindReplace.findNext("a koda b koda", "koda", 10))
        assertEquals(-1, FindReplace.findNext("abc", "x", 0))
    }
    @Test fun replaceAllCounts() {
        val (text, n) = FindReplace.replaceAll("Koda koda", "koda", "editor")
        assertEquals("editor editor", text); assertEquals(2, n)
    }
    @Test fun replaceAllNoMatch() {
        val (text, n) = FindReplace.replaceAll("abc", "x", "y")
        assertEquals("abc", text); assertEquals(0, n)
    }
}
