package com.s17labs.koda.io

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException

data class DocumentMeta(
    val name: String,
    val sizeBytes: Long?
)

class DocumentIo(private val resolver: ContentResolver) {

    fun queryMeta(uri: Uri): DocumentMeta {
        var name: String? = null
        var size: Long? = null
        try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) name = cursor.getString(nameIndex)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (_: Exception) {
            // file:// URIs and some providers do not support query().
        }
        if (size == null && uri.scheme == "file") {
            val path = uri.path
            if (!path.isNullOrBlank()) {
                val file = File(path)
                if (file.exists()) size = file.length()
                if (name.isNullOrBlank()) name = file.name
            }
        }
        return DocumentMeta(
            name = name?.takeIf { it.isNotBlank() } ?: FileAccess.displayNameFromPath(uri.lastPathSegment ?: uri.path),
            sizeBytes = size
        )
    }

    fun readText(uri: Uri): String {
        val input = resolver.openInputStream(uri)
            ?: throw IOException("Could not open file for reading")
        return input.use { FileAccess.readUtf8(it) }
    }

    fun writeText(uri: Uri, content: String) {
        val output = resolver.openOutputStream(uri, "wt")
            ?: throw IOException("Could not open file for writing")
        output.use { FileAccess.writeUtf8(it, content) }
    }

    fun takePersistable(uri: Uri): Boolean {
        if (uri.scheme != "content") return true
        return try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            true
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }
}
