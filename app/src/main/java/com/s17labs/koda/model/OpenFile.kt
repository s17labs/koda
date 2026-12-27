package com.s17labs.koda.model

data class OpenFile(
    val id: String = java.util.UUID.randomUUID().toString(),
    var name: String = "newfile.txt",
    var path: String? = null,
    var content: String = "",
    var originalContent: String = "",
    var isModified: Boolean = false,
    var isNew: Boolean = true
) {
    fun toJson(): String {
        // v2 keeps the on-disk original alongside the edited content, so a
        // restored tab with unsaved edits stays marked modified instead of
        // looking clean. The newline after the marker cannot appear in a
        // filename, so a legacy session can never be mistaken for v2.
        return "v2\n${escape(name)}|${escape(path ?: "")}|${escape(originalContent)}|${escape(content)}"
    }

    companion object {
        fun fromJson(data: String): OpenFile? {
            // "v2:" was the marker in unreleased builds; a legacy filename
            // can also start with it, so only treat it as a marker when the
            // four-field v2 layout actually validates, else fall through
            // to legacy parsing below.
            val v2Body = when {
                data.startsWith("v2\n") -> data.removePrefix("v2\n")
                data.startsWith("v2:") -> data.removePrefix("v2:")
                else -> null
            }
            if (v2Body != null) {
                val parts = splitEscaped(v2Body)
                if (parts.size >= 4) {
                    val path = unescape(parts[1])
                    val originalContent = unescape(parts[2])
                    val content = unescape(parts.subList(3, parts.size).joinToString("|"))
                    return OpenFile(
                        name = unescape(parts[0]),
                        path = path.ifEmpty { null },
                        content = content,
                        originalContent = originalContent,
                        isModified = content != originalContent,
                        isNew = path.isEmpty()
                    )
                }
            }
            val parts = splitEscaped(data)
            if (parts.size < 3) return null
            // Sessions saved before escaping existed contain raw pipes:
            // rejoin everything after the path so they restore in full too.
            val path = unescape(parts[1])
            val content = unescape(parts.subList(2, parts.size).joinToString("|"))
            return OpenFile(
                name = unescape(parts[0]),
                path = path.ifEmpty { null },
                content = content,
                originalContent = content,
                isNew = path.isEmpty()
            )
        }

        private fun escape(value: String): String =
            value.replace("\\", "\\\\").replace("|", "\\|")

        private fun unescape(value: String): String {
            val out = StringBuilder(value.length)
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '\\' && i + 1 < value.length) {
                    val next = value[i + 1]
                    if (next == '|' || next == '\\') {
                        out.append(next)
                        i += 2
                        continue
                    }
                }
                out.append(c)
                i++
            }
            return out.toString()
        }

        private fun splitEscaped(value: String): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '\\' && i + 1 < value.length && value[i + 1] == '|') {
                    current.append("\\|")
                    i += 2
                    continue
                }
                if (c == '|') {
                    parts.add(current.toString())
                    current.clear()
                    i++
                    continue
                }
                current.append(c)
                i++
            }
            parts.add(current.toString())
            return parts
        }
    }
}
