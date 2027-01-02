package com.s17labs.koda.session

import com.s17labs.koda.model.OpenFile
import com.s17labs.koda.model.SessionState
import java.io.File
import java.io.IOException

data class LastFileRecord(
    val name: String,
    val path: String?,
    val unsavedContent: String? = null,
    val originalContent: String? = null
) {
    val hasUnsavedChanges: Boolean
        get() = unsavedContent != null && unsavedContent != (originalContent ?: "")
}

data class PersistResult(val ok: Boolean, val error: String? = null) {
    companion object {
        val SUCCESS = PersistResult(true)
        fun failure(message: String) = PersistResult(false, message)
    }
}

/**
 * Tab contents live as UTF-8 files under [root]. Shared preferences keep only
 * small metadata: last-file name/URI and a migration flag.
 */
class SessionStore(
    private val root: File,
    private val prefs: PrefsStore
) {
    private val sessionDir = File(root, "session")
    private val tabsDir = File(sessionDir, "tabs")
    private val indexFile = File(sessionDir, "index.txt")
    private val lastDir = File(root, "last")
    private val lastMetaFile = File(lastDir, "meta.txt")
    private val lastContentFile = File(lastDir, "content.txt")
    private val lastOriginalFile = File(lastDir, "original.txt")

    fun migrateIfNeeded(): PersistResult {
        if (prefs.getBoolean(KEY_MIGRATED, false)) return PersistResult.SUCCESS
        return try {
            val legacySession = prefs.getString(KEY_LEGACY_SESSION)
            if (!legacySession.isNullOrEmpty() && loadSession() == null) {
                val parsed = SessionState.parse(legacySession)
                    ?: return PersistResult.failure("Could not read the previous session")
                val saved = saveSession(parsed)
                if (!saved.ok) return saved
            }
            val legacyLast = prefs.getString(KEY_LEGACY_LAST)
            if (!legacyLast.isNullOrEmpty() && loadLastFile() == null) {
                val parsed = OpenFile.fromJson(legacyLast)
                    ?: return PersistResult.failure("Could not read the previous last file")
                val saved = saveLastFile(
                    LastFileRecord(
                        name = parsed.name,
                        path = parsed.path,
                        unsavedContent = if (parsed.isModified) parsed.content else null,
                        originalContent = if (parsed.isModified) parsed.originalContent else null
                    )
                )
                if (!saved.ok) return saved
            }
            prefs.remove(KEY_LEGACY_SESSION, KEY_LEGACY_LAST)
            prefs.putBoolean(KEY_MIGRATED, true)
            PersistResult.SUCCESS
        } catch (e: Exception) {
            PersistResult.failure(e.message ?: "Session migration failed")
        }
    }

    fun loadSession(): SessionState? {
        if (!indexFile.exists()) return null
        return try {
            val lines = indexFile.readLines(Charsets.UTF_8)
            if (lines.size < 2 || lines[0] != "v1") return null
            val activeIndex = lines[1].toIntOrNull() ?: return null
            val files = mutableListOf<OpenFile>()
            for (i in 2 until lines.size) {
                val line = lines[i]
                if (line.isBlank()) continue
                val parts = splitMeta(line)
                if (parts.size < 5) return null
                val id = unescape(parts[0])
                val content = readTab(id, "content") ?: return null
                val original = readTab(id, "original") ?: content
                val path = unescape(parts[2]).ifEmpty { null }
                files.add(
                    OpenFile(
                        id = id,
                        name = unescape(parts[1]),
                        path = path,
                        content = content,
                        originalContent = original,
                        isModified = content != original,
                        isNew = parts[3] == "1" || path == null
                    )
                )
            }
            val safeIndex = when {
                files.isEmpty() -> -1
                activeIndex in files.indices -> activeIndex
                else -> 0
            }
            SessionState(files, safeIndex)
        } catch (e: Exception) {
            null
        }
    }

    fun saveSession(session: SessionState): PersistResult {
        return try {
            ensureDir(tabsDir)
            val keep = mutableSetOf<String>()
            val lines = mutableListOf("v1", session.activeIndex.toString())
            for (file in session.files) {
                keep.add(file.id)
                writeAtomic(tabFile(file.id, "content"), file.content)
                writeAtomic(tabFile(file.id, "original"), file.originalContent)
                lines.add(
                    listOf(
                        escape(file.id),
                        escape(file.name),
                        escape(file.path ?: ""),
                        if (file.isNew) "1" else "0",
                        if (file.isModified) "1" else "0"
                    ).joinToString("\t")
                )
            }
            writeAtomic(indexFile, lines.joinToString("\n"))
            tabsDir.listFiles()?.forEach { child ->
                val id = child.name.substringBefore('.')
                if (id !in keep) child.delete()
            }
            PersistResult.SUCCESS
        } catch (e: Exception) {
            PersistResult.failure(e.message ?: "Could not save the session")
        }
    }

    fun clearSession(): PersistResult {
        return try {
            sessionDir.deleteRecursively()
            PersistResult.SUCCESS
        } catch (e: Exception) {
            PersistResult.failure(e.message ?: "Could not clear the session")
        }
    }

    fun loadLastFile(): LastFileRecord? {
        if (!lastMetaFile.exists()) return null
        return try {
            val parts = splitMeta(lastMetaFile.readText(Charsets.UTF_8).trim())
            if (parts.size < 2) return null
            val unsaved = lastContentFile.takeIf { it.exists() }?.readText(Charsets.UTF_8)
            val original = lastOriginalFile.takeIf { it.exists() }?.readText(Charsets.UTF_8)
            LastFileRecord(
                name = unescape(parts[0]),
                path = unescape(parts[1]).ifEmpty { null },
                unsavedContent = unsaved,
                originalContent = original
            )
        } catch (e: Exception) {
            null
        }
    }

    fun saveLastFile(record: LastFileRecord): PersistResult {
        return try {
            ensureDir(lastDir)
            writeAtomic(lastMetaFile, escape(record.name) + "\t" + escape(record.path ?: ""))
            if (record.unsavedContent != null) {
                writeAtomic(lastContentFile, record.unsavedContent)
                writeAtomic(lastOriginalFile, record.originalContent ?: "")
            } else {
                lastContentFile.delete()
                lastOriginalFile.delete()
            }
            prefs.putString(KEY_LAST_URI, record.path)
            prefs.putString(KEY_LAST_NAME, record.name)
            PersistResult.SUCCESS
        } catch (e: Exception) {
            PersistResult.failure(e.message ?: "Could not save the last file")
        }
    }

    fun clearLastFile(): PersistResult {
        return try {
            lastDir.deleteRecursively()
            prefs.remove(KEY_LAST_URI, KEY_LAST_NAME, KEY_LEGACY_LAST)
            PersistResult.SUCCESS
        } catch (e: Exception) {
            PersistResult.failure(e.message ?: "Could not clear the last file")
        }
    }

    fun hasLastFile(): Boolean = lastMetaFile.exists() || !prefs.getString(KEY_LAST_URI).isNullOrEmpty()

    private fun readTab(id: String, kind: String): String? {
        val file = tabFile(id, kind)
        if (!file.exists()) return null
        return file.readText(Charsets.UTF_8)
    }

    private fun tabFile(id: String, kind: String) = File(tabsDir, "$id.$kind")

    private fun ensureDir(dir: File) {
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Could not create ${dir.name}")
    }

    private fun writeAtomic(target: File, text: String) {
        ensureDir(target.parentFile ?: root)
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (target.exists() && !target.delete()) throw IOException("Could not replace ${target.name}")
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        const val KEY_MIGRATED = "session_store_v1"
        const val KEY_LEGACY_SESSION = "open_session"
        const val KEY_LEGACY_LAST = "last_file"
        const val KEY_LAST_URI = "last_file_uri"
        const val KEY_LAST_NAME = "last_file_name"

        internal fun escape(value: String): String =
            value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

        internal fun unescape(value: String): String {
            val out = StringBuilder(value.length)
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '\\' && i + 1 < value.length) {
                    when (value[i + 1]) {
                        '\\' -> { out.append('\\'); i += 2; continue }
                        't' -> { out.append('\t'); i += 2; continue }
                        'n' -> { out.append('\n'); i += 2; continue }
                    }
                }
                out.append(c)
                i++
            }
            return out.toString()
        }

        internal fun splitMeta(value: String): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '\\' && i + 1 < value.length) {
                    current.append(c).append(value[i + 1])
                    i += 2
                    continue
                }
                if (c == '\t') {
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
