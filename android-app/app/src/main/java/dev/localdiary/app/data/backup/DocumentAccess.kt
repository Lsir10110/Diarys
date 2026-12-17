package dev.localdiary.app.data.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * SAF is an opaque provider, not a path. Callers use a buffered copy in private storage
 * before validating or writing; this seam also lets instrumentation tests use temp files.
 */
interface DocumentAccess {
    fun openOutput(uri: Uri): OutputStream
    fun openInput(uri: Uri): InputStream
    fun delete(uri: Uri): Boolean
    fun displayName(uri: Uri): String?
}

class ContentResolverDocuments(private val resolver: ContentResolver) : DocumentAccess {
    override fun openOutput(uri: Uri): OutputStream =
        resolver.openOutputStream(uri, "w") ?: throw IOException("openOutputStream returned null")

    override fun openInput(uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: throw IOException("openInputStream returned null")

    override fun delete(uri: Uri): Boolean = try {
        resolver.delete(uri, null, null) > 0
    } catch (_: Exception) {
        false
    }

    override fun displayName(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        uri.lastPathSegment
    }
}
