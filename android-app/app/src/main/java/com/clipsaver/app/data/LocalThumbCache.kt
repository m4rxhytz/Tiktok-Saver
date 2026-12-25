package com.clipsaver.app.data

import android.content.Context
import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object LocalThumbCache {
    private const val DIR_NAME = "thumbs"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun cacheThumbnailLocally(
        context: Context,
        recordId: String,
        imageUrl: String?
    ): String? = withContext(Dispatchers.IO) {
        if (imageUrl.isNullOrBlank() || !UrlUtils.isSecureDirectDownloadUrl(imageUrl)) {
            return@withContext null
        }
        runCatching {
            val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
            val safeId = UrlUtils.sanitizeFileName(recordId, 40)
            val outFile = File(dir, "$safeId.jpg")
            val request = Request.Builder().url(imageUrl).get().build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                FileOutputStream(outFile).use { out -> body.byteStream().copyTo(out) }
                if (outFile.length() > 0L) outFile.absolutePath else null
            }
        }.getOrNull()
    }

    fun deleteThumbnail(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists()) file.delete()
        }
    }

    fun clearAll(context: Context) {
        runCatching {
            val dir = File(context.filesDir, DIR_NAME)
            if (dir.exists()) dir.deleteRecursively()
        }
    }
}
