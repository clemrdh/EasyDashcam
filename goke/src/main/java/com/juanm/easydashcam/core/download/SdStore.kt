package com.juanm.easydashcam.core.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.juanm.easydashcam.core.net.SdEntry
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Only publish a completed copy. The original file on the camera is never modified. */
internal class SdStore(private val context: Context) {
    fun save(file: SdEntry, write: (OutputStream) -> Unit): Uri {
        if (Build.VERSION.SDK_INT < 29) return savePrivate(file, write)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, file.mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EasyDashcam")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create download")
        var saved = false
        try {
            writeCopy(uri, write)
            val publish = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            if (resolver.update(uri, publish, null, null) != 1) throw IOException("Cannot publish download")
            saved = true
        } finally {
            if (!saved) resolver.delete(uri, null, null)
        }
        return uri
    }

    private fun writeCopy(uri: Uri, write: (OutputStream) -> Unit) {
        val stream = context.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open download")
        stream.use(write)
    }

    private fun savePrivate(file: SdEntry, write: (OutputStream) -> Unit): Uri {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("Private storage unavailable")
        val copy = File.createTempFile("sd_", "_" + file.name.takeLast(120), dir)
        var saved = false
        try {
            copy.outputStream().use(write)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", copy)
            saved = true
            return uri
        } finally {
            if (!saved) copy.delete()
        }
    }
}
