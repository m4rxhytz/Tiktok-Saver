package com.clipsaver.app.data

import android.content.Context
import com.clipsaver.app.model.DownloadPhase
import com.clipsaver.app.model.DownloadProgress
import com.clipsaver.app.model.DownloadRequestSpec
import com.clipsaver.app.model.SlideshowAspectRatio
import com.clipsaver.app.model.SlideshowTransition
import com.clipsaver.app.model.VideoFormat
import com.clipsaver.app.model.VideoMetadata
import com.clipsaver.app.util.SlideshowMath
import com.clipsaver.app.util.UrlUtils
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

object LocalYtDlpEngine {
    private const val TIKTOK_PHOTO_MESSAGE =
        "Este enlace es un carrusel de fotos de TikTok (/photo/), no un video. El motor yt-dlp solo soporta videos y audios (prueba con un enlace de video /video/)."

    private const val CACHE_DIR_NAME = "clipsaver_info"
    private const val CACHE_MAX_AGE_MS = 15 * 60 * 1000L
    private const val CACHE_PRUNE_AGE_MS = 30 * 60 * 1000L

    private val initMutex = Mutex()
    @Volatile
    private var initialized = false

    private val redirectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class CachedInfoFiles(
        val infoJsonFile: File,
        val cookiesFile: File?
    )

    suspend fun ensureInitialized(context: Context) = withContext(Dispatchers.IO) {
        if (initialized) return@withContext
        initMutex.withLock {
            if (initialized) return@withLock
            val appContext = context.applicationContext
            YoutubeDL.getInstance().init(appContext)
            FFmpeg.getInstance().init(appContext)
            initialized = true
        }
    }

    suspend fun getVersion(context: Context): String? = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized(context)
            YoutubeDL.getInstance().version(context.applicationContext)
        }.getOrNull()
    }

    suspend fun updateEngine(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized(context)
            val appContext = context.applicationContext
            val status = runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel._NIGHTLY)
            }.getOrElse {
                YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel._STABLE)
            }
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> {
                    val v = YoutubeDL.getInstance().version(appContext)
                    "Motor yt-dlp actualizado${if (!v.isNullOrBlank()) " a $v" else ""}."
                }
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE ->
                    "Ya tienes la última versión disponible de yt-dlp."
                else -> "Verificación de actualización finalizada."
            }
        }
    }

    suspend fun resolveVideo(
        context: Context,
        videoUrl: String,
        userCookiesFile: File? = null
    ): Result<VideoMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInitialized(context)
            val cacheDir = ensureCacheDir(context)
            pruneOldCache(cacheDir)

            val trimmed = videoUrl.trim()
            val expanded = if (trimmed.contains("vt.tiktok.com", ignoreCase = true) ||
                trimmed.contains("vm.tiktok.com", ignoreCase = true)
            ) {
                resolveRedirectUrl(trimmed)
            } else {
                trimmed
            }

            if (UrlUtils.isTikTokPhotoUrl(expanded)) {
                val converted = UrlUtils.convertTikTokPhotoToVideoUrl(expanded)
                if (converted != null) {
                    val fallbackAttempt = runCatching {
                        extractAndCacheMetadata(
                            cacheDir = cacheDir,
                            targetUrl = converted,
                            aliasUrls = listOf(trimmed, expanded, converted),
                            userCookiesFile = userCookiesFile
                        )
                    }.getOrNull()
                    if (fallbackAttempt != null) {
                        return@runCatching fallbackAttempt
                    }
                }
                throw IllegalStateException(TIKTOK_PHOTO_MESSAGE)
            }

            extractAndCacheMetadata(
                cacheDir = cacheDir,
                targetUrl = expanded,
                aliasUrls = listOf(trimmed, expanded),
                userCookiesFile = userCookiesFile
            )
        }
    }

    private suspend fun extractAndCacheMetadata(
        cacheDir: File,
        targetUrl: String,
        aliasUrls: List<String>,
        userCookiesFile: File?
    ): VideoMetadata {
        val primaryKey = cacheKey(targetUrl)
        val infoFile = File(cacheDir, "$primaryKey.info.json")
        val autoCookiesFile = File(cacheDir, "$primaryKey.cookies.txt")
        val effectiveCookies = userCookiesFile?.takeIf { it.exists() && it.length() > 0L } ?: autoCookiesFile
        val processId = "resolve_$primaryKey"

        val request = YoutubeDLRequest(targetUrl).apply {
            addOption("--no-playlist")
            addOption("--no-update")
            addOption("--skip-download")
            addOption("--dump-single-json")
            addOption("--cookies", effectiveCookies.absolutePath)
        }

        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
            }
        }

        val response = try {
            YoutubeDL.getInstance().execute(request, processId, null)
        } finally {
            cancelHandle?.dispose()
        }

        val outText = response.out.orEmpty()
        val start = outText.indexOf('{')
        val end = outText.lastIndexOf('}')
        if (start < 0 || end <= start) {
            throw IOException(
                response.err?.takeIf { it.isNotBlank() }
                    ?: "yt-dlp no devolvió metadatos válidos para este enlace."
            )
        }

        val jsonStr = outText.substring(start, end + 1)
        val json = JSONObject(jsonStr)
        runCatching {
            infoFile.writeText(jsonStr)
            val hasAutoCookies = autoCookiesFile.exists() && autoCookiesFile.length() > 0L
            aliasUrls.distinct().forEach { alias ->
                val aliasKey = cacheKey(alias)
                if (aliasKey != primaryKey) {
                    File(cacheDir, "$aliasKey.info.json").writeText(jsonStr)
                    if (hasAutoCookies) {
                        autoCookiesFile.copyTo(File(cacheDir, "$aliasKey.cookies.txt"), overwrite = true)
                    }
                }
            }
        }

        return mapJsonInfo(targetUrl, json)
    }

    private fun resolveRedirectUrl(url: String): String {
        return runCatching {
            val headReq = Request.Builder().url(url).head().build()
            redirectClient.newCall(headReq).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (resp.isSuccessful && finalUrl.isNotBlank()) return@runCatching finalUrl
            }
            val rangeReq = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .get()
                .build()
            redirectClient.newCall(rangeReq).execute().use { resp ->
                resp.request.url.toString().ifBlank { url }
            }
        }.getOrDefault(url)
    }

    suspend fun downloadLocal(
        context: Context,
        spec: DownloadRequestSpec,
        repository: VideoRepository,
        userCookiesFile: File? = null,
        onProgress: (DownloadProgress) -> Unit
    ): Result<SavedFileResult> = withContext(Dispatchers.IO) {
        val tempDir = File(context.cacheDir, "clipsaver_dl/${spec.id}")
        runCatching {
            ensureInitialized(context)
            if (tempDir.exists()) tempDir.deleteRecursively()
            tempDir.mkdirs()

            onProgress(
                DownloadProgress(
                    bytesRead = 0L,
                    totalBytes = -1L,
                    phase = DownloadPhase.PREPARING,
                    title = spec.title
                )
            )

            val effectiveSource = UrlUtils.convertTikTokPhotoToVideoUrl(spec.sourceUrl) ?: spec.sourceUrl.trim()
            val cached = getFreshInfoCache(context, spec.sourceUrl)
                ?: getFreshInfoCache(context, effectiveSource)

            val job = currentCoroutineContext()[Job]
            val cancelHandle = job?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    runCatching { YoutubeDL.getInstance().destroyProcessById(spec.id) }
                }
            }

            val callback: (Float, Long, String) -> Unit = { progress, etaInSeconds, line ->
                val pct = if (progress in 0f..100f) (progress / 100f) else null
                val speed = UrlUtils.parseSpeedFromYtDlpLine(line)
                val eta = if (etaInSeconds > 0L) etaInSeconds else null
                onProgress(
                    DownloadProgress(
                        bytesRead = 0L,
                        totalBytes = -1L,
                        phase = if (pct != null && pct > 0f) {
                            DownloadPhase.TRANSFERRING
                        } else {
                            DownloadPhase.PREPARING
                        },
                        title = spec.title,
                        progressPercent = pct,
                        speedText = speed,
                        etaSeconds = eta
                    )
                )
            }

            try {
                if (cached != null) {
                    val cachedRequest = buildDownloadRequest(tempDir, spec, effectiveSource, cached, userCookiesFile)
                    try {
                        YoutubeDL.getInstance().execute(cachedRequest, spec.id, callback)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        deleteInfoCache(context, spec.sourceUrl)
                        deleteInfoCache(context, effectiveSource)
                        if (tempDir.exists()) {
                            tempDir.listFiles()?.forEach { it.deleteRecursively() }
                        }
                        val freshRequest = buildDownloadRequest(tempDir, spec, effectiveSource, null, userCookiesFile)
                        YoutubeDL.getInstance().execute(freshRequest, spec.id, callback)
                    }
                } else {
                    val freshRequest = buildDownloadRequest(tempDir, spec, effectiveSource, null, userCookiesFile)
                    YoutubeDL.getInstance().execute(freshRequest, spec.id, callback)
                }
            } finally {
                cancelHandle?.dispose()
            }

            val allFiles = tempDir.listFiles().orEmpty().filter {
                it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl")
            }

            // Save separate .srt subtitle files alongside if requested
            if (spec.separateSrt && !spec.isAudio) {
                allFiles.filter { it.extension.equals("srt", ignoreCase = true) }.forEach { srtFile ->
                    runCatching {
                        val srtName = "${spec.displayFileName.substringBeforeLast('.')}.srt"
                        repository.saveLocalFileToDestination(
                            context = context,
                            sourceFile = srtFile,
                            displayFileName = srtName,
                            isAudio = false,
                            customFolderUri = spec.customFolderUri
                        )
                    }
                }
            }

            val mediaFiles = allFiles.filterNot {
                it.extension.equals("srt", ignoreCase = true) ||
                    it.extension.equals("vtt", ignoreCase = true)
            }
            val outputFile = mediaFiles.maxByOrNull { it.length() }
                ?: throw IOException("yt-dlp no generó ningún archivo de salida.")

            val realExt = outputFile.extension.lowercase().ifBlank {
                if (spec.isAudio) "mp3" else "mp4"
            }
            val finalDisplayName = "${spec.displayFileName.substringBeforeLast('.')}.$realExt"

            repository.saveLocalFileToDestination(
                context = context,
                sourceFile = outputFile,
                displayFileName = finalDisplayName,
                isAudio = spec.isAudio,
                customFolderUri = spec.customFolderUri
            )
        }.also {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    suspend fun extractAudioToTempFile(
        context: Context,
        sourceUrl: String,
        outDir: File,
        userCookiesFile: File? = null
    ): File? = withContext(Dispatchers.IO) {
        val targetUrl = UrlUtils.convertTikTokPhotoToVideoUrl(sourceUrl) ?: sourceUrl.trim()
        if (!UrlUtils.isValidHttpUrl(targetUrl)) return@withContext null

        val processId = "slide_audio_${System.currentTimeMillis()}"
        runCatching {
            ensureInitialized(context)
            outDir.mkdirs()
            val request = YoutubeDLRequest(targetUrl).apply {
                addOption("--no-playlist")
                addOption("--no-update")
                addOption("-f", "bestaudio/best")
                addOption("-x")
                addOption("--audio-format", "m4a")
                addOption("-o", "${outDir.absolutePath}/extracted_audio.%(ext)s")
                userCookiesFile?.takeIf { it.exists() && it.length() > 0L }?.let {
                    addOption("--cookies", it.absolutePath)
                }
            }

            val job = currentCoroutineContext()[Job]
            val cancelHandle = job?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
                }
            }
            try {
                YoutubeDL.getInstance().execute(request, processId, null)
            } finally {
                cancelHandle?.dispose()
            }

            outDir.listFiles().orEmpty()
                .filter {
                    it.isFile && it.name.startsWith("extracted_audio") &&
                        !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && it.length() > 0L
                }
                .maxByOrNull { it.length() }
        }.getOrNull()
    }

    suspend fun renderEditedSlideshowMp4(
        context: Context,
        imageFiles: List<File>,
        durationsSec: List<Float>,
        audioFile: File?,
        audioStartSec: Float,
        transition: SlideshowTransition,
        aspectRatio: SlideshowAspectRatio,
        outputBaseName: String,
        customFolderUri: String?,
        repository: VideoRepository
    ): Result<SavedFileResult> = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "clipsaver_slideshow/${System.currentTimeMillis()}")
        runCatching {
            if (imageFiles.isEmpty()) throw IllegalArgumentException("No hay imágenes para crear el video.")
            if (imageFiles.size != durationsSec.size) {
                throw IllegalArgumentException("Cada imagen debe tener una duración válida.")
            }
            ensureInitialized(context)
            workDir.mkdirs()

            val safeDurations = durationsSec.map { SlideshowMath.clampSlideDuration(it) }
            val totalSec = safeDurations.sumOf { it.toDouble() }.toFloat().coerceAtLeast(SlideshowMath.MIN_SLIDE_SEC)
            val totalStr = String.format(Locale.US, "%.2f", totalSec)
            val hasAudio = audioFile != null && audioFile.exists() && audioFile.length() > 0L
            val safeAudioStart = audioStartSec.coerceAtLeast(0f)

            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val ffmpegBin = File(nativeDir, "libffmpeg.so")
            val ffmpegLibDir = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
            val ldPath = listOfNotNull(
                ffmpegLibDir.absolutePath.takeIf { ffmpegLibDir.exists() },
                nativeDir.absolutePath
            ).joinToString(":")

            val outMp4 = File(workDir, "edited_slideshow.mp4")
            val useXfade = transition == SlideshowTransition.FADE && imageFiles.size >= 2

            fun runFfmpegWithCodec(codecArgs: List<String>): Pair<Int, String> {
                if (outMp4.exists()) outMp4.delete()
                val cmd = mutableListOf(ffmpegBin.absolutePath, "-y")

                if (useXfade) {
                    val (inputDurs, filterGraph) = SlideshowMath.buildXfadeFilterGraph(
                        durationsSec = safeDurations,
                        width = aspectRatio.width,
                        height = aspectRatio.height
                    )
                    imageFiles.forEachIndexed { idx, file ->
                        val durStr = String.format(Locale.US, "%.2f", inputDurs[idx])
                        cmd.addAll(listOf("-loop", "1", "-t", durStr, "-i", file.absolutePath))
                    }
                    val audioInputIdx = imageFiles.size
                    if (hasAudio) {
                        if (safeAudioStart > 0f) {
                            cmd.addAll(listOf("-ss", String.format(Locale.US, "%.2f", safeAudioStart)))
                        }
                        cmd.addAll(listOf("-i", audioFile!!.absolutePath))
                    }
                    cmd.addAll(listOf("-filter_complex", filterGraph, "-map", "[vout]"))
                    if (hasAudio) {
                        cmd.addAll(listOf("-map", "${audioInputIdx}:a:0?"))
                    }
                } else {
                    val concatFile = File(workDir, "list.txt")
                    val script = SlideshowMath.buildConcatScript(
                        filePaths = imageFiles.map { it.absolutePath },
                        durationsSec = safeDurations
                    )
                    concatFile.writeText(script)
                    cmd.addAll(listOf("-f", "concat", "-safe", "0", "-i", concatFile.absolutePath))
                    if (hasAudio) {
                        if (safeAudioStart > 0f) {
                            cmd.addAll(listOf("-ss", String.format(Locale.US, "%.2f", safeAudioStart)))
                        }
                        cmd.addAll(listOf("-i", audioFile!!.absolutePath))
                    }
                    val w = aspectRatio.width
                    val h = aspectRatio.height
                    cmd.addAll(
                        listOf(
                            "-vf",
                            "scale=${w}:${h}:force_original_aspect_ratio=decrease,pad=${w}:${h}:(ow-iw)/2:(oh-ih)/2:black,setsar=1,format=yuv420p"
                        )
                    )
                }

                cmd.addAll(listOf("-r", "30"))
                cmd.addAll(codecArgs)
                cmd.addAll(listOf("-pix_fmt", "yuv420p"))

                if (hasAudio) {
                    if (totalSec >= 2.0f) {
                        val fadeStart = String.format(Locale.US, "%.2f", (totalSec - 0.8f).coerceAtLeast(0.5f))
                        cmd.addAll(listOf("-af", "afade=t=out:st=${fadeStart}:d=0.8"))
                    }
                    cmd.addAll(listOf("-c:a", "aac", "-b:a", "160k"))
                }

                cmd.addAll(listOf("-t", totalStr, "-movflags", "+faststart", outMp4.absolutePath))

                val pb = ProcessBuilder(cmd)
                    .directory(workDir)
                    .redirectErrorStream(true)
                pb.environment()["LD_LIBRARY_PATH"] = ldPath
                val process = pb.start()
                val log = process.inputStream.bufferedReader().readText()
                val code = process.waitFor()
                return code to log
            }

            var (exitCode, logOutput) = runFfmpegWithCodec(
                listOf("-c:v", "libx264", "-preset", "ultrafast", "-crf", "23")
            )
            if (exitCode != 0 || !outMp4.exists() || outMp4.length() == 0L) {
                val fallback = runFfmpegWithCodec(listOf("-c:v", "mpeg4", "-q:v", "3"))
                exitCode = fallback.first
                logOutput = fallback.second
            }

            if (exitCode != 0 || !outMp4.exists() || outMp4.length() == 0L) {
                throw IOException(
                    "FFmpeg no pudo generar el video (código $exitCode): ${logOutput.takeLast(240)}"
                )
            }

            val safeName = UrlUtils.sanitizeFileName(outputBaseName.ifBlank { "carrusel_editado" })
            repository.saveLocalFileToDestination(
                context = context,
                sourceFile = outMp4,
                displayFileName = "${safeName}.mp4",
                isAudio = false,
                customFolderUri = customFolderUri
            )
        }.also {
            runCatching { workDir.deleteRecursively() }
        }
    }

    suspend fun createCarouselVideoMp4(
        context: Context,
        imageFiles: List<File>,
        audioFile: File?,
        outputBaseName: String,
        customFolderUri: String?,
        repository: VideoRepository
    ): Result<SavedFileResult> = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "clipsaver_slideshow/${System.currentTimeMillis()}")
        runCatching {
            if (imageFiles.isEmpty()) throw IllegalArgumentException("No hay imágenes para crear el video.")
            ensureInitialized(context)
            workDir.mkdirs()

            val concatFile = File(workDir, "list.txt")
            val content = buildString {
                imageFiles.forEach { file ->
                    val escaped = file.absolutePath.replace("'", "'\\''")
                    append("file '").append(escaped).append("'\n")
                    append("duration 3\n")
                }
                val lastEscaped = imageFiles.last().absolutePath.replace("'", "'\\''")
                append("file '").append(lastEscaped).append("'\n")
            }
            concatFile.writeText(content)

            val outMp4 = File(workDir, "slideshow.mp4")
            val nativeDir = File(context.applicationInfo.nativeLibraryDir)
            val ffmpegBin = File(nativeDir, "libffmpeg.so")
            val ffmpegLibDir = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
            val command = mutableListOf(
                ffmpegBin.absolutePath,
                "-y",
                "-f", "concat",
                "-safe", "0",
                "-i", concatFile.absolutePath
            )
            if (audioFile != null && audioFile.exists() && audioFile.length() > 0L) {
                command.addAll(listOf("-i", audioFile.absolutePath))
            }
            command.addAll(
                listOf(
                    "-vf", "scale=1080:1920:force_original_aspect_ratio=decrease,pad=1080:1920:(ow-iw)/2:(oh-ih)/2:black,format=yuv420p",
                    "-r", "30",
                    "-c:v", "libx264",
                    "-preset", "ultrafast",
                    "-pix_fmt", "yuv420p"
                )
            )
            if (audioFile != null && audioFile.exists() && audioFile.length() > 0L) {
                command.addAll(listOf("-c:a", "aac", "-shortest"))
            }
            command.add(outMp4.absolutePath)

            val pb = ProcessBuilder(command)
                .directory(workDir)
                .redirectErrorStream(true)
            val ldPath = listOfNotNull(
                ffmpegLibDir.absolutePath.takeIf { ffmpegLibDir.exists() },
                nativeDir.absolutePath
            ).joinToString(":")
            pb.environment()["LD_LIBRARY_PATH"] = ldPath

            val process = pb.start()
            val logOutput = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            if (exitCode != 0 || !outMp4.exists() || outMp4.length() == 0L) {
                throw IOException(
                    "FFmpeg no pudo generar el video (código $exitCode): ${logOutput.takeLast(240)}"
                )
            }

            repository.saveLocalFileToDestination(
                context = context,
                sourceFile = outMp4,
                displayFileName = "${UrlUtils.sanitizeFileName(outputBaseName)}_carrusel.mp4",
                isAudio = false,
                customFolderUri = customFolderUri
            )
        }.also {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun buildDownloadRequest(
        tempDir: File,
        spec: DownloadRequestSpec,
        effectiveSource: String,
        cached: CachedInfoFiles?,
        userCookiesFile: File?
    ): YoutubeDLRequest {
        val request = if (cached != null) {
            YoutubeDLRequest(emptyList()).apply {
                addOption("--load-info-json", cached.infoJsonFile.absolutePath)
                val cookiesToUse = userCookiesFile?.takeIf { it.exists() && it.length() > 0L }
                    ?: cached.cookiesFile?.takeIf { it.exists() && it.length() > 0L }
                cookiesToUse?.let { addOption("--cookies", it.absolutePath) }
            }
        } else {
            YoutubeDLRequest(effectiveSource).apply {
                userCookiesFile?.takeIf { it.exists() && it.length() > 0L }?.let {
                    addOption("--cookies", it.absolutePath)
                }
            }
        }

        return request.apply {
            addOption("--no-playlist")
            addOption("--no-update")
            addOption("-o", "${tempDir.absolutePath}/output.%(ext)s")

            when {
                spec.formatId == "audio_only" -> {
                    addOption("-f", "bestaudio/best")
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                }

                spec.formatId == "audio_m4a" -> {
                    addOption("-f", "bestaudio/best")
                    addOption("-x")
                    addOption("--audio-format", "m4a")
                }

                spec.formatId == "best" -> {
                    addOption("-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best")
                    addOption("--merge-output-format", "mp4")
                }

                else -> {
                    addOption("-f", spec.formatId)
                    addOption("--merge-output-format", "mp4")
                }
            }

            // Optional clip trimming
            val start = UrlUtils.parseTrimTimestamp(spec.trimStart)
            val end = UrlUtils.parseTrimTimestamp(spec.trimEnd)
            if (start != null || end != null) {
                val section = "*${start ?: "0"}-${end ?: "inf"}"
                addOption("--download-sections", section)
                addOption("--force-keyframes-at-cuts")
            }

            if (spec.embedMetadata) {
                addOption("--embed-metadata")
                if (spec.isAudio) {
                    addOption("--embed-thumbnail")
                }
            }

            if (spec.includeSubtitles && !spec.isAudio) {
                addOption("--write-subs")
                addOption("--sub-langs", spec.subtitleLang.ifBlank { "all,-live_chat" })
                if (spec.separateSrt) {
                    addOption("--convert-subs", "srt")
                } else {
                    addOption("--embed-subs")
                }
            }
        }
    }

    fun formatReadableError(error: Throwable): String {
        val raw = buildString {
            val msg = error.message?.trim().orEmpty()
            val causeMsg = error.cause?.message?.trim().orEmpty()
            when {
                msg.isNotBlank() && causeMsg.isNotBlank() && !msg.contains(causeMsg) -> {
                    append(msg)
                    append(" (")
                    append(causeMsg)
                    append(")")
                }
                msg.isNotBlank() -> append(msg)
                causeMsg.isNotBlank() -> append(causeMsg)
                else -> append(error.javaClass.simpleName)
            }
        }
        val lower = raw.lowercase()
        if (lower.contains("tiktok.com") && lower.contains("/photo/")) {
            return TIKTOK_PHOTO_MESSAGE
        }
        if (lower.contains("unable to extract webpage video data") || lower.contains("impersonation")) {
            return "TikTok bloqueó temporalmente la lectura directa desde el teléfono. Pulsa Reintentar o actualiza el motor en Ajustes → Actualizar motor yt-dlp."
        }
        val needsUpdateHint = lower.contains("tiktok") ||
            lower.contains("extractor") ||
            lower.contains("unable to extract") ||
            lower.contains("unsupported url") ||
            lower.contains("http error 403")
        return if (needsUpdateHint) {
            "$raw\nSugerencia: abre Ajustes → Actualizar motor yt-dlp e inténtalo de nuevo."
        } else {
            raw
        }
    }

    private fun mapJsonInfo(sourceUrl: String, info: JSONObject): VideoMetadata {
        val formatsOut = mutableListOf(
            VideoFormat(
                id = "best",
                label = "Auto (Full HD)",
                resolution = "Auto (Full HD)",
                ext = "mp4",
                isAudio = false
            )
        )

        data class FormatCandidate(
            val height: Int,
            val size: Long?,
            val noWatermark: Boolean,
            val isMp4: Boolean
        )

        val bestByHeight = mutableMapOf<Int, FormatCandidate>()
        val rawFormats = info.optJSONArray("formats")
        if (rawFormats != null) {
            for (i in 0 until rawFormats.length()) {
                val fmt = rawFormats.optJSONObject(i) ?: continue
                val vcodec = fmt.optString("vcodec")
                if (vcodec.isBlank() || vcodec == "none" || vcodec == "null") continue
                val height = fmt.optInt("height", 0)
                if (height <= 0) continue

                val size = when {
                    fmt.has("filesize") && !fmt.isNull("filesize") -> fmt.optLong("filesize").takeIf { it > 0L }
                    fmt.has("filesize_approx") && !fmt.isNull("filesize_approx") -> fmt.optLong("filesize_approx").takeIf { it > 0L }
                    else -> null
                }
                val note = fmt.optString("format_note").lowercase()
                val noWatermark = !note.contains("watermark") || note.contains("no watermark") || note.contains("no_watermark")
                val isMp4 = fmt.optString("ext").equals("mp4", ignoreCase = true)
                val candidate = FormatCandidate(height, size, noWatermark, isMp4)
                val existing = bestByHeight[height]
                val better = existing == null ||
                    (candidate.noWatermark && !existing.noWatermark) ||
                    (candidate.noWatermark == existing.noWatermark && candidate.isMp4 && !existing.isMp4) ||
                    (candidate.noWatermark == existing.noWatermark && candidate.isMp4 == existing.isMp4 && (candidate.size ?: 0L) > (existing.size ?: 0L))
                if (better) {
                    bestByHeight[height] = candidate
                }
            }
        }

        bestByHeight.keys.sortedDescending().forEach { height ->
            val size = bestByHeight[height]?.size
            val resLabel = if (height >= 1080) "${height}p Full HD" else "${height}p"
            val selector = "bestvideo[height<=$height][ext=mp4]+bestaudio[ext=m4a]/best[height<=$height][ext=mp4]/best[height<=$height]"
            formatsOut += VideoFormat(
                id = selector,
                label = "$resLabel (MP4)",
                resolution = resLabel,
                ext = "mp4",
                fileSizeBytes = size,
                isAudio = false
            )
        }

        formatsOut += VideoFormat(
            id = "audio_only",
            label = "Solo audio (MP3)",
            resolution = "Solo audio MP3",
            ext = "mp3",
            isAudio = true
        )
        formatsOut += VideoFormat(
            id = "audio_m4a",
            label = "Solo audio (M4A)",
            resolution = "Solo audio M4A",
            ext = "m4a",
            isAudio = true
        )

        val title = info.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: "Video sin título"
        val author = listOf(
            info.optString("uploader"),
            info.optString("creator"),
            info.optString("channel")
        ).firstOrNull { it.isNotBlank() && it != "null" } ?: "Autor desconocido"
        val duration = if (info.has("duration") && !info.isNull("duration")) {
            info.optDouble("duration").toInt().takeIf { it > 0 }
        } else {
            null
        }
        val thumbnail = info.optString("thumbnail").takeIf { it.isNotBlank() && it != "null" }

        return VideoMetadata(
            sourceUrl = sourceUrl,
            title = title,
            author = author,
            durationSeconds = duration,
            thumbnailUrl = thumbnail,
            formats = formatsOut
        )
    }

    private fun ensureCacheDir(context: Context): File =
        File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }

    private fun cacheKey(url: String): String {
        val normalized = UrlUtils.normalizeUrlForComparison(url)
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun pruneOldCache(dir: File) {
        val cutoff = System.currentTimeMillis() - CACHE_PRUNE_AGE_MS
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }

    private fun getFreshInfoCache(context: Context, url: String): CachedInfoFiles? {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        if (!dir.exists()) return null
        val key = cacheKey(url)
        val infoFile = File(dir, "$key.info.json")
        if (!infoFile.exists() || infoFile.length() == 0L) return null
        if (System.currentTimeMillis() - infoFile.lastModified() > CACHE_MAX_AGE_MS) return null
        val cookiesFile = File(dir, "$key.cookies.txt").takeIf { it.exists() && it.length() > 0L }
        return CachedInfoFiles(infoJsonFile = infoFile, cookiesFile = cookiesFile)
    }

    private fun deleteInfoCache(context: Context, url: String) {
        val dir = File(context.cacheDir, CACHE_DIR_NAME)
        val key = cacheKey(url)
        runCatching { File(dir, "$key.info.json").delete() }
        runCatching { File(dir, "$key.cookies.txt").delete() }
    }
}
