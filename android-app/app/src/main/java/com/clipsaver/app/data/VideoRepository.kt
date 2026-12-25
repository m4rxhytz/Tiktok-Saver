package com.clipsaver.app.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.clipsaver.app.model.DownloadPhase
import com.clipsaver.app.model.DownloadProgress
import com.clipsaver.app.model.VideoFormat
import com.clipsaver.app.model.VideoMetadata
import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

data class SavedFileResult(
    val uriString: String,
    val fileName: String,
    val bytesWritten: Long
)

class VideoRepository {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun checkBackendHealth(
        baseUrl: String,
        apiKey: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = validateBackendUrl(baseUrl)
            val request = Request.Builder()
                .url("$normalized/health")
                .applyApiKey(apiKey)
                .get()
                .build()

            executeCancellable(client.newCall(request)).use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("El servidor respondió con código ${response.code}.")
                }
                val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                val status = json?.optString("status").orEmpty()
                val hasFfmpeg = json?.optBoolean("ffmpeg", false) ?: false
                val ytDlpVersion = json?.optString("yt_dlp_version").orEmpty()
                val authRequired = json?.optBoolean("auth_required", false) ?: false

                val parts = mutableListOf<String>()
                parts += if (status == "ok") "Conectado correctamente" else "Servidor accesible (${response.code})"
                if (ytDlpVersion.isNotBlank()) parts += "yt-dlp $ytDlpVersion"
                parts += if (hasFfmpeg) "FFmpeg listo (Full HD/MP3)" else "Sin FFmpeg (calidad limitada)"
                if (authRequired) parts += "API Key requerida"
                parts.joinToString(" · ")
            }
        }
    }

    suspend fun resolveVideo(
        baseUrl: String,
        videoUrl: String,
        apiKey: String = ""
    ): Result<VideoMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = validateBackendUrl(baseUrl)
            val payload = JSONObject().put("url", videoUrl.trim()).toString()
            val request = Request.Builder()
                .url("$normalized/api/resolve")
                .applyApiKey(apiKey)
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            executeCancellable(client.newCall(request)).use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = extractErrorDetail(bodyStr)
                        ?: if (response.code == 401) {
                            "API Key incorrecta o faltante. Revísala en Ajustes."
                        } else {
                            "Error del servidor (${response.code})."
                        }
                    throw IOException(detail)
                }
                parseMetadata(videoUrl.trim(), bodyStr)
            }
        }
    }

    fun buildBackendDownloadUrl(baseUrl: String, videoUrl: String, formatId: String?): String {
        val normalized = UrlUtils.normalizeBaseUrl(baseUrl)
        val parsed = "$normalized/api/download".toHttpUrlOrNull()
            ?: throw IllegalArgumentException("URL de servidor no válida.")
        return parsed.newBuilder()
            .addQueryParameter("url", videoUrl.trim())
            .apply {
                if (!formatId.isNullOrBlank()) {
                    addQueryParameter("format_id", formatId)
                }
            }
            .build()
            .toString()
    }

    suspend fun downloadToGallery(
        context: Context,
        downloadUrl: String,
        displayFileName: String,
        title: String,
        isAudio: Boolean = false,
        apiKey: String = "",
        customFolderUri: String? = null,
        onProgress: (DownloadProgress) -> Unit
    ): Result<SavedFileResult> = withContext(Dispatchers.IO) {
        val (finalFileName, mimeType) = buildMediaFileNameAndMime(displayFileName, isAudio)

        val request = Request.Builder()
            .url(downloadUrl)
            .applyApiKey(apiKey)
            .get()
            .build()

        runCatching {
            if (!UrlUtils.isSecureDirectDownloadUrl(downloadUrl)) {
                throw IllegalArgumentException(
                    "Por seguridad, solo se permiten descargas por HTTPS (o localhost)."
                )
            }
            onProgress(
                DownloadProgress(
                    bytesRead = 0L,
                    totalBytes = -1L,
                    phase = DownloadPhase.PREPARING,
                    title = title
                )
            )

            executeCancellable(client.newCall(request)).use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty()
                    val detail = extractErrorDetail(errorBody)
                        ?: if (response.code == 401) {
                            "API Key incorrecta o faltante. Revísala en Ajustes."
                        } else {
                            "No se pudo descargar el archivo (HTTP ${response.code})."
                        }
                    throw IOException(detail)
                }

                val body = response.body ?: throw IOException("La respuesta no contiene datos.")
                val totalBytes = body.contentLength()
                onProgress(
                    DownloadProgress(
                        bytesRead = 0L,
                        totalBytes = totalBytes,
                        phase = DownloadPhase.TRANSFERRING,
                        title = title
                    )
                )

                saveStreamToDestination(
                    context = context,
                    fileName = finalFileName,
                    mimeType = mimeType,
                    isAudio = isAudio,
                    totalBytes = totalBytes,
                    customFolderUri = customFolderUri,
                    streamCopy = { output ->
                        copyStreamWithProgress(body.byteStream(), output, totalBytes, title, onProgress)
                    }
                )
            }
        }
    }

    suspend fun saveLocalFileToDestination(
        context: Context,
        sourceFile: File,
        displayFileName: String,
        isAudio: Boolean,
        customFolderUri: String? = null
    ): SavedFileResult = withContext(Dispatchers.IO) {
        val (finalFileName, mimeType) = buildMediaFileNameAndMime(displayFileName, isAudio)
        val totalBytes = sourceFile.length()

        saveStreamToDestination(
            context = context,
            fileName = finalFileName,
            mimeType = mimeType,
            isAudio = isAudio,
            totalBytes = totalBytes,
            customFolderUri = customFolderUri,
            streamCopy = { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                    }
                    output.flush()
                    copied
                }
            }
        )
    }

    suspend fun downloadThumbnailToGallery(
        context: Context,
        thumbnailUrl: String,
        baseTitle: String
    ): Result<SavedFileResult> = downloadImageToGallery(
        context = context,
        imageUrl = thumbnailUrl,
        fileNameBase = "${UrlUtils.sanitizeFileName(baseTitle)}_portada",
        customFolderUri = null
    )

    suspend fun downloadImageToGallery(
        context: Context,
        imageUrl: String,
        fileNameBase: String,
        customFolderUri: String? = null
    ): Result<SavedFileResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (!UrlUtils.isSecureDirectDownloadUrl(imageUrl)) {
                throw IllegalArgumentException("Por seguridad, solo se permiten imágenes por HTTPS.")
            }

            val safeBase = UrlUtils.sanitizeFileName(fileNameBase)
            val ext = imageUrl.substringBefore('?').substringAfterLast('.', "jpg").lowercase().let {
                if (it in setOf("jpg", "jpeg", "png", "webp")) it else "jpg"
            }
            val mime = when (ext) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
            val fileName = "${safeBase}_${System.currentTimeMillis() / 1000}.$ext"
            val request = Request.Builder().url(imageUrl).get().build()

            executeCancellable(client.newCall(request)).use { response ->
                if (!response.isSuccessful) {
                    throw IOException("No se pudo descargar la imagen (HTTP ${response.code}).")
                }
                val body = response.body ?: throw IOException("La imagen no contiene datos.")
                val total = body.contentLength()

                if (!customFolderUri.isNullOrBlank()) {
                    val safResult = runCatching {
                        saveToSafFolder(context, customFolderUri, fileName, mime) { out ->
                            body.byteStream().copyTo(out)
                        }
                    }.getOrNull()
                    if (safResult != null) return@use safResult
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ClipSaver")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                        if (total > 0L) put(MediaStore.MediaColumns.SIZE, total)
                    }
                    val itemUri = resolver.insert(collection, values)
                        ?: throw IOException("No se pudo crear la imagen en la galería.")
                    try {
                        val written = resolver.openOutputStream(itemUri)?.use { out ->
                            body.byteStream().copyTo(out)
                        } ?: throw IOException("No se pudo escribir la imagen.")
                        resolver.update(
                            itemUri,
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.IS_PENDING, 0)
                                put(MediaStore.MediaColumns.SIZE, written)
                            },
                            null,
                            null
                        )
                        SavedFileResult(itemUri.toString(), fileName, written)
                    } catch (t: Throwable) {
                        runCatching { resolver.delete(itemUri, null, null) }
                        throw t
                    }
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "ClipSaver"
                    ).let {
                        if (it.exists() || it.mkdirs()) it
                        else File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "ClipSaver").apply { mkdirs() }
                    }
                    val outFile = File(dir, fileName)
                    val written = FileOutputStream(outFile).use { out -> body.byteStream().copyTo(out) }
                    MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mime), null)
                    val contentUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                    SavedFileResult(contentUri.toString(), fileName, written)
                }
            }
        }
    }

    fun checkFileExists(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return runCatching {
            val uri = Uri.parse(uriString)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    fun deleteSavedFile(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return runCatching {
            val uri = Uri.parse(uriString)
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    private suspend fun saveStreamToDestination(
        context: Context,
        fileName: String,
        mimeType: String,
        isAudio: Boolean,
        totalBytes: Long,
        customFolderUri: String?,
        streamCopy: suspend (OutputStream) -> Long
    ): SavedFileResult {
        if (!customFolderUri.isNullOrBlank()) {
            val safResult = runCatching {
                saveToSafFolder(context, customFolderUri, fileName, mimeType, streamCopy)
            }.getOrNull()
            if (safResult != null) return safResult
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, fileName, mimeType, isAudio, totalBytes, streamCopy)
        } else {
            saveLegacyWithFileProvider(context, fileName, mimeType, isAudio, streamCopy)
        }
    }

    private suspend fun saveToSafFolder(
        context: Context,
        treeUriString: String,
        fileName: String,
        mimeType: String,
        streamCopy: suspend (OutputStream) -> Long
    ): SavedFileResult {
        val resolver = context.contentResolver
        val treeUri = Uri.parse(treeUriString)
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val docUri = DocumentsContract.createDocument(resolver, parentUri, mimeType, fileName)
            ?: throw IOException("No se pudo crear el archivo en la carpeta seleccionada.")

        return try {
            val bytesWritten = resolver.openOutputStream(docUri)?.use { output ->
                streamCopy(output)
            } ?: throw IOException("No se pudo abrir la carpeta seleccionada para escritura.")
            SavedFileResult(uriString = docUri.toString(), fileName = fileName, bytesWritten = bytesWritten)
        } catch (t: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, docUri) }
            throw t
        }
    }

    private fun buildMediaFileNameAndMime(displayFileName: String, isAudio: Boolean): Pair<String, String> {
        val safeBase = UrlUtils.sanitizeFileName(displayFileName.substringBeforeLast('.'))
        val rawExt = displayFileName.substringAfterLast('.', if (isAudio) "m4a" else "mp4").lowercase()
        val allowedExts = if (isAudio) setOf("mp3", "m4a", "ogg", "wav", "opus") else setOf("mp4", "mov", "webm", "mkv", "m4v")
        val ext = if (rawExt in allowedExts) rawExt else if (isAudio) "m4a" else "mp4"
        val finalFileName = "${safeBase}_${System.currentTimeMillis() / 1000}.$ext"
        val mimeType = when (ext) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }
        return finalFileName to mimeType
    }

    private fun validateBackendUrl(baseUrl: String): String {
        val normalized = UrlUtils.normalizeBaseUrl(baseUrl)
        if (!UrlUtils.isValidHttpUrl(normalized)) {
            throw IllegalArgumentException("La URL del servidor no es válida. Ejemplo: https://tu-servidor.com")
        }
        if (!UrlUtils.isSecureBackendUrl(normalized)) {
            throw IllegalArgumentException(
                "Por seguridad, Clip Saver exige HTTPS para servidores remotos (HTTP solo en localhost)."
            )
        }
        return normalized
    }

    private fun Request.Builder.applyApiKey(apiKey: String): Request.Builder {
        val trimmed = apiKey.trim()
        if (trimmed.isNotEmpty()) {
            header("X-API-Key", trimmed)
        }
        return this
    }

    private suspend fun executeCancellable(call: Call): Response {
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                call.cancel()
            }
        }
        return try {
            call.execute()
        } catch (e: IOException) {
            if (call.isCanceled()) {
                throw CancellationException("Petición cancelada por el usuario", e)
            }
            throw e
        } finally {
            handle?.dispose()
        }
    }

    private suspend fun saveViaMediaStore(
        context: Context,
        fileName: String,
        mimeType: String,
        isAudio: Boolean,
        totalBytes: Long,
        streamCopy: suspend (OutputStream) -> Long
    ): SavedFileResult {
        val resolver = context.contentResolver
        val collection = if (isAudio) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativeDir = if (isAudio) {
            "${Environment.DIRECTORY_MUSIC}/ClipSaver"
        } else {
            "${Environment.DIRECTORY_MOVIES}/ClipSaver"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (totalBytes > 0L) {
                put(MediaStore.MediaColumns.SIZE, totalBytes)
            }
        }

        val itemUri: Uri = resolver.insert(collection, values)
            ?: throw IOException("No se pudo crear el archivo en la galería.")

        return try {
            val bytesWritten = resolver.openOutputStream(itemUri)?.use { output ->
                streamCopy(output)
            } ?: throw IOException("No se pudo abrir el flujo de escritura.")

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                put(MediaStore.MediaColumns.SIZE, bytesWritten)
            }
            resolver.update(itemUri, finalizeValues, null, null)

            SavedFileResult(
                uriString = itemUri.toString(),
                fileName = fileName,
                bytesWritten = bytesWritten
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    private suspend fun saveLegacyWithFileProvider(
        context: Context,
        fileName: String,
        mimeType: String,
        isAudio: Boolean,
        streamCopy: suspend (OutputStream) -> Long
    ): SavedFileResult {
        val baseDirType = if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val publicDir = File(Environment.getExternalStoragePublicDirectory(baseDirType), "ClipSaver")
        val targetDir = if (publicDir.exists() || publicDir.mkdirs()) {
            publicDir
        } else {
            val appDir = File(context.getExternalFilesDir(baseDirType), "ClipSaver")
            appDir.mkdirs()
            appDir
        }

        val outFile = File(targetDir, fileName)
        return try {
            val bytesWritten = FileOutputStream(outFile).use { output ->
                streamCopy(output)
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(outFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            SavedFileResult(
                uriString = contentUri.toString(),
                fileName = fileName,
                bytesWritten = bytesWritten
            )
        } catch (t: Throwable) {
            runCatching { if (outFile.exists()) outFile.delete() }
            throw t
        }
    }

    private suspend fun copyStreamWithProgress(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long,
        title: String,
        onProgress: (DownloadProgress) -> Unit
    ): Long {
        val buffer = ByteArray(16 * 1024)
        var totalRead = 0L
        var lastEmitTime = System.currentTimeMillis()
        var lastEmitBytes = 0L
        val ctx = currentCoroutineContext()

        input.use { stream ->
            while (true) {
                ctx.ensureActive()
                val read = stream.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                totalRead += read

                val now = System.currentTimeMillis()
                val elapsedMs = now - lastEmitTime
                if (elapsedMs >= 250L || (totalBytes > 0L && totalRead >= totalBytes)) {
                    val deltaBytes = totalRead - lastEmitBytes
                    val speedBytesPerSec = if (elapsedMs > 0L) (deltaBytes * 1000L) / elapsedMs else 0L
                    val etaSeconds = if (totalBytes > 0L && speedBytesPerSec > 0L) {
                        ((totalBytes - totalRead).coerceAtLeast(0L)) / speedBytesPerSec
                    } else {
                        null
                    }
                    lastEmitTime = now
                    lastEmitBytes = totalRead
                    onProgress(
                        DownloadProgress(
                            bytesRead = totalRead,
                            totalBytes = totalBytes,
                            phase = DownloadPhase.TRANSFERRING,
                            title = title,
                            speedBytesPerSec = speedBytesPerSec,
                            speedText = UrlUtils.formatSpeed(speedBytesPerSec),
                            etaSeconds = etaSeconds
                        )
                    )
                }
            }
            output.flush()
        }
        onProgress(
            DownloadProgress(
                bytesRead = totalRead,
                totalBytes = if (totalBytes > 0L) totalBytes else totalRead,
                phase = DownloadPhase.TRANSFERRING,
                title = title,
                progressPercent = 1f
            )
        )
        return totalRead
    }

    private fun parseMetadata(sourceUrl: String, bodyStr: String): VideoMetadata {
        val json = JSONObject(bodyStr)
        val formatsArray = json.optJSONArray("formats")
        val formats = buildList {
            if (formatsArray != null) {
                for (i in 0 until formatsArray.length()) {
                    val obj = formatsArray.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { "best" }
                    val label = obj.optString("label").ifBlank { id }
                    val resolution = obj.optString("resolution").ifBlank { "Mejor disponible" }
                    val ext = obj.optString("ext").ifBlank { "mp4" }
                    val isAudio = obj.optBoolean("is_audio", false)
                    val size = if (obj.has("file_size_bytes") && !obj.isNull("file_size_bytes")) {
                        obj.optLong("file_size_bytes").takeIf { it > 0L }
                    } else {
                        null
                    }
                    add(
                        VideoFormat(
                            id = id,
                            label = label,
                            resolution = resolution,
                            ext = ext,
                            fileSizeBytes = size,
                            isAudio = isAudio
                        )
                    )
                }
            }
            if (isEmpty()) {
                add(
                    VideoFormat(
                        id = "best",
                        label = "Mejor calidad disponible (hasta Full HD)",
                        resolution = "Auto",
                        ext = "mp4"
                    )
                )
            }
        }

        val duration = if (json.has("duration_seconds") && !json.isNull("duration_seconds")) {
            json.optInt("duration_seconds").takeIf { it > 0 }
        } else {
            null
        }
        val thumbnail = json.optString("thumbnail_url").takeIf { it.isNotBlank() && it != "null" }

        return VideoMetadata(
            sourceUrl = sourceUrl,
            title = json.optString("title").ifBlank { "Video sin título" },
            author = json.optString("author").ifBlank { "Autor desconocido" },
            durationSeconds = duration,
            thumbnailUrl = thumbnail,
            formats = formats
        )
    }

    private fun extractErrorDetail(bodyStr: String): String? {
        if (bodyStr.isBlank()) return null
        return runCatching {
            val json = JSONObject(bodyStr)
            json.optString("detail").takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
