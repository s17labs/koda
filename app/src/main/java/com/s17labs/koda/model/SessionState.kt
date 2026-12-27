package com.s17labs.koda.model

import java.util.Base64

data class SessionState(
    val files: List<OpenFile>,
    val activeIndex: Int
) {
    val hasUnsavedChanges: Boolean
        get() = files.any { it.isModified }

    fun serialize(): String {
        val safeIndex = when {
            files.isEmpty() -> -1
            activeIndex in files.indices -> activeIndex
            else -> 0
        }
        val lines = mutableListOf("v1", safeIndex.toString())
        for (file in files) {
            val encoded = Base64.getEncoder()
                .encodeToString(file.toJson().toByteArray(Charsets.UTF_8))
            lines.add(encoded)
        }
        return lines.joinToString("\n")
    }

    companion object {
        fun parse(data: String): SessionState? {
            if (!data.startsWith("v1\n")) return null
            val lines = data.split('\n')
            if (lines.size < 2 || lines[0] != "v1") return null
            val activeIndex = lines[1].toIntOrNull() ?: return null
            val files = mutableListOf<OpenFile>()
            for (i in 2 until lines.size) {
                val raw = try {
                    String(Base64.getDecoder().decode(lines[i]), Charsets.UTF_8)
                } catch (e: IllegalArgumentException) {
                    return null
                }
                val file = OpenFile.fromJson(raw) ?: return null
                files.add(file)
            }
            val safeIndex = when {
                files.isEmpty() -> -1
                activeIndex in files.indices -> activeIndex
                else -> 0
            }
            return SessionState(files, safeIndex)
        }
    }
}
