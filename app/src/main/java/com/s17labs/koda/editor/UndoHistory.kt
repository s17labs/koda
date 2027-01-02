package com.s17labs.koda.editor

/**
 * Bounded undo log of text diffs. Consecutive typing within [groupWindowMs]
 * is merged so undo still feels grouped, without keeping full-document copies.
 */
class UndoHistory(
    private val maxEntries: Int = 200,
    private val maxChars: Int = 1_000_000,
    private val groupWindowMs: Long = 600L
) {
    data class Edit(
        val start: Int,
        val removed: String,
        val inserted: String,
        val cursorBefore: Int,
        val cursorAfter: Int,
        val atMs: Long
    )

    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()
    val undoCount: Int get() = undo.size

    fun storedChars(): Int = undo.sumOf { it.removed.length + it.inserted.length } +
        redo.sumOf { it.removed.length + it.inserted.length }

    fun clear() {
        undo.clear()
        redo.clear()
    }

    fun record(before: String, after: String, cursorBefore: Int, cursorAfter: Int, nowMs: Long) {
        if (before == after) return
        redo.clear()
        val edit = diff(before, after, cursorBefore, cursorAfter, nowMs)
        val last = undo.lastOrNull()
        if (last != null && nowMs - last.atMs <= groupWindowMs && canMerge(last, edit)) {
            undo.removeLast()
            undo.addLast(merge(last, edit))
        } else {
            undo.addLast(edit)
        }
        trim()
    }

    fun undo(current: String): Pair<String, Int>? {
        val edit = undo.removeLastOrNull() ?: return null
        redo.addLast(edit)
        val next = apply(current, edit.start, edit.inserted.length, edit.removed)
        return next to edit.cursorBefore.coerceIn(0, next.length)
    }

    fun redo(current: String): Pair<String, Int>? {
        val edit = redo.removeLastOrNull() ?: return null
        undo.addLast(edit)
        val next = apply(current, edit.start, edit.removed.length, edit.inserted)
        return next to edit.cursorAfter.coerceIn(0, next.length)
    }

    private fun trim() {
        while (undo.size > maxEntries) undo.removeFirst()
        while (storedChars() > maxChars && undo.isNotEmpty()) undo.removeFirst()
        while (storedChars() > maxChars && redo.isNotEmpty()) redo.removeFirst()
    }

    companion object {
        internal fun diff(
            before: String,
            after: String,
            cursorBefore: Int,
            cursorAfter: Int,
            nowMs: Long
        ): Edit {
            var prefix = 0
            val maxPrefix = minOf(before.length, after.length)
            while (prefix < maxPrefix && before[prefix] == after[prefix]) prefix++
            var suffix = 0
            while (
                suffix < before.length - prefix &&
                suffix < after.length - prefix &&
                before[before.length - 1 - suffix] == after[after.length - 1 - suffix]
            ) suffix++
            return Edit(
                start = prefix,
                removed = before.substring(prefix, before.length - suffix),
                inserted = after.substring(prefix, after.length - suffix),
                cursorBefore = cursorBefore,
                cursorAfter = cursorAfter,
                atMs = nowMs
            )
        }

        internal fun apply(text: String, start: Int, replaceCount: Int, replacement: String): String {
            val safeStart = start.coerceIn(0, text.length)
            val end = (safeStart + replaceCount).coerceIn(safeStart, text.length)
            return text.substring(0, safeStart) + replacement + text.substring(end)
        }

        private fun canMerge(previous: Edit, next: Edit): Boolean {
            val previousWasInsert = previous.removed.isEmpty() && previous.inserted.isNotEmpty()
            val nextIsInsert = next.removed.isEmpty() && next.inserted.isNotEmpty()
            if (previousWasInsert && nextIsInsert && next.start == previous.start + previous.inserted.length) {
                return true
            }
            val previousWasDelete = previous.inserted.isEmpty() && previous.removed.isNotEmpty()
            val nextIsDelete = next.inserted.isEmpty() && next.removed.isNotEmpty()
            return previousWasDelete && nextIsDelete &&
                (next.start == previous.start || next.start + next.removed.length == previous.start)
        }

        private fun merge(previous: Edit, next: Edit): Edit {
            return if (previous.removed.isEmpty()) {
                previous.copy(
                    inserted = previous.inserted + next.inserted,
                    cursorAfter = next.cursorAfter,
                    atMs = next.atMs
                )
            } else if (next.start == previous.start) {
                previous.copy(
                    removed = previous.removed + next.removed,
                    cursorAfter = next.cursorAfter,
                    atMs = next.atMs
                )
            } else {
                previous.copy(
                    start = next.start,
                    removed = next.removed + previous.removed,
                    cursorAfter = next.cursorAfter,
                    atMs = next.atMs
                )
            }
        }
    }
}
