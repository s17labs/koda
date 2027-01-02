package com.s17labs.koda.io

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset

object FileAccess {
    const val LARGE_FILE_BYTES = 1_000_000L
    const val MAX_FILE_BYTES = 8_000_000L

    fun isLarge(sizeBytes: Long?): Boolean =
        sizeBytes != null && sizeBytes > LARGE_FILE_BYTES

    fun exceedsMax(sizeBytes: Long?): Boolean =
        sizeBytes != null && sizeBytes > MAX_FILE_BYTES

    fun readUtf8(input: InputStream, maxBytes: Long = MAX_FILE_BYTES): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw IOException("File is larger than ${maxBytes / 1_000_000} MB")
            }
            out.write(buffer, 0, read)
        }
        return String(out.toByteArray(), Charset.forName("UTF-8"))
    }

    fun writeUtf8(output: OutputStream, content: String) {
        output.write(content.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    fun displayNameFromPath(path: String?): String {
        if (path.isNullOrBlank()) return "Unknown"
        val trimmed = path.substringBefore('?').trimEnd('/')
        val slash = trimmed.lastIndexOf('/')
        val name = if (slash >= 0) trimmed.substring(slash + 1) else trimmed
        return name.ifBlank { "Unknown" }
    }

    fun contentsDiffer(disk: String, expected: String): Boolean = disk != expected
}
