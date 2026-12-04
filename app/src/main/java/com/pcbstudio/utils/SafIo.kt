package com.pcbstudio.utils

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_IMPORT_BYTES = 24 * 1024 * 1024

/** Reads a UTF-8 document chosen through SAF, rejecting oversized files. */
suspend fun readText(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val stream = requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open file" }
    stream.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            require(out.size() <= MAX_IMPORT_BYTES) { "File too large" }
        }
        out.toString("UTF-8")
    }
}

/** Writes bytes to a SAF document, replacing its content. */
suspend fun writeBytes(context: Context, uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "Cannot write file" }.use { it.write(bytes) }
}

/** Zips named text files in memory. */
fun zip(files: Map<String, String>): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        files.forEach { (name, text) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(text.toByteArray())
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}
