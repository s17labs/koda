package com.s17labs.koda

/** Pure find/replace helpers, case-insensitive, no regex. */
object FindReplace {
    fun count(text: String, query: String): Int {
        if (query.isEmpty()) return 0
        var n = 0; var i = text.indexOf(query, 0, ignoreCase = true)
        while (i >= 0) { n++; i = text.indexOf(query, i + query.length, ignoreCase = true) }
        return n
    }

    /** Index of next match at/after [from], wrapping to start. -1 if none. */
    fun findNext(text: String, query: String, from: Int): Int {
        if (query.isEmpty()) return -1
        val i = text.indexOf(query, from.coerceIn(0, text.length), ignoreCase = true)
        return if (i >= 0) i else text.indexOf(query, 0, ignoreCase = true)
    }

    /** Replace all matches. Returns new text and replacement count. */
    fun replaceAll(text: String, query: String, replacement: String): Pair<String, Int> {
        if (query.isEmpty()) return text to 0
        val sb = StringBuilder(); var n = 0; var pos = 0
        var i = text.indexOf(query, 0, ignoreCase = true)
        while (i >= 0) {
            sb.append(text, pos, i).append(replacement); n++
            pos = i + query.length
            i = text.indexOf(query, pos, ignoreCase = true)
        }
        sb.append(text, pos, text.length)
        return sb.toString() to n
    }
}
