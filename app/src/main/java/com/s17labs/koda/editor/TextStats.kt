package com.s17labs.koda.editor

object TextStats {
    fun lineAt(text: CharSequence, cursor: Int): Int {
        val end = cursor.coerceIn(0, text.length)
        var line = 1
        for (i in 0 until end) {
            if (text[i] == '\n') line++
        }
        return line
    }

    fun wordCount(text: CharSequence): Int {
        var words = 0
        var inWord = false
        for (i in 0 until text.length) {
            val space = text[i].isWhitespace()
            if (!space && !inWord) {
                words++
                inWord = true
            } else if (space) {
                inWord = false
            }
        }
        return words
    }
}
