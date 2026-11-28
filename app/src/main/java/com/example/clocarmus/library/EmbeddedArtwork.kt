package com.example.clocarmus.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest

private val artworkLocks = Array(16) { Any() }

/** Album tracks often embed identical pictures. Decode/compress each picture once,
 * independent of track identity, and publish only a complete cache file.
 */
internal fun cacheEmbeddedArtwork(context: Context, data: ByteArray, checkActive: () -> Unit): String? {
    checkActive()
    val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    val directory = File(context.filesDir, "artwork").apply { mkdirs() }
    val target = File(directory, "cover-$hash.jpg")
    synchronized(artworkLocks[(hash.hashCode() and Int.MAX_VALUE) % artworkLocks.size]) {
        checkActive()
        if (target.isFile && target.length() > 0) return target.absolutePath
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 768) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size,
            BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        try {
            checkActive()
            val temporary = File.createTempFile("cover-$hash-", ".tmp", directory)
            try {
                temporary.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                checkActive()
                check(temporary.renameTo(target)) { "Could not save artwork" }
                return target.absolutePath
            } finally { temporary.delete() }
        } finally { bitmap.recycle() }
    }
}
