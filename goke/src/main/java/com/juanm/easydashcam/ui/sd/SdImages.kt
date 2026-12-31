package com.juanm.easydashcam.ui.sd

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.juanm.easydashcam.core.net.SdClient
import com.juanm.easydashcam.core.net.SdEntry
import com.juanm.easydashcam.core.net.SdFolder
import com.juanm.easydashcam.core.net.TsPoster
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Thumbnails are demand-loaded, one at a time, and only cached in memory. */
internal class SdImages {
    private val gate = Mutex()
    private val cache = object : LruCache<String, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun load(camera: SdClient, folder: SdFolder, entry: SdEntry, full: Boolean): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = folder.path + entry.name + "/" + entry.size
            gate.withLock {
                if (!full) cache.get(key)?.let { return@withLock it }
                val image = try {
                    val isPhoto = entry.mime?.startsWith("image/") == true
                    val limit = if (isPhoto) 8 * 1024 * 1024 else 768 * 1024
                    val bytes = camera.prefix(folder, entry, limit)
                    currentCoroutineContext().ensureActive()
                    if (isPhoto) photo(bytes, full) else video(bytes)
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                } catch (_: LinkageError) {
                    null
                }
                if (!full && image != null) cache.put(key, image)
                image
            }
        }

    private fun video(bytes: ByteArray): Bitmap? {
        val pixels = ByteBuffer.allocateDirect(TsPoster.WIDTH * TsPoster.HEIGHT * 4)
        if (!TsPoster.extract(bytes, pixels)) return null
        return Bitmap.createBitmap(TsPoster.WIDTH, TsPoster.HEIGHT, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(pixels)
        }
    }

    private fun photo(bytes: ByteArray, full: Boolean): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth !in 1..16000 || opts.outHeight !in 1..16000) return null
        val max = if (full) 2400 else 480
        opts.inSampleSize = 1
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > max) opts.inSampleSize *= 2
        opts.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
