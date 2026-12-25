package com.clipsaver.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.clipsaver.app.MainActivity
import com.clipsaver.app.R
import com.clipsaver.app.data.LocalThumbCache
import com.clipsaver.app.data.LocalYtDlpEngine
import com.clipsaver.app.data.SettingsStore
import com.clipsaver.app.data.VideoRepository
import com.clipsaver.app.model.DownloadPhase
import com.clipsaver.app.model.DownloadProgress
import com.clipsaver.app.model.DownloadRecord
import com.clipsaver.app.model.DownloadRequestSpec
import com.clipsaver.app.model.EngineMode
import com.clipsaver.app.model.QueueItemStatus
import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.ArrayDeque

class DownloadForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository = VideoRepository()
    private lateinit var settingsStore: SettingsStore
    private lateinit var notificationManager: NotificationManager

    private val queueLock = Any()
    private val pendingQueue = ArrayDeque<DownloadRequestSpec>()
    private val cancelledIds = mutableSetOf<String>()

    private var activeSpecId: String? = null
    private var activeJob: Job? = null
    private var isProcessing = false
    private var lastNotificationUpdateMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(applicationContext)
        DownloadCoordinator.attachStore(settingsStore)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannels()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ENQUEUE_DOWNLOAD -> {
                val spec = extractSpec(intent)
                if (spec != null) {
                    enqueueSpec(spec)
                } else if (!isProcessing) {
                    stopSelfCleanly()
                }
            }

            ACTION_CANCEL_ITEM -> {
                val jobId = intent.getStringExtra(EXTRA_JOB_ID).orEmpty()
                if (jobId.isNotBlank()) cancelItem(jobId)
            }

            ACTION_CANCEL_ALL -> cancelAll()

            else -> {
                if (!isProcessing) stopSelfCleanly()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        activeJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun enqueueSpec(spec: DownloadRequestSpec) {
        DownloadCoordinator.enqueue(spec)
        val shouldStart: Boolean
        synchronized(queueLock) {
            cancelledIds.remove(spec.id)
            pendingQueue.addLast(spec)
            shouldStart = !isProcessing
            if (shouldStart) isProcessing = true
        }

        val pendingCount = synchronized(queueLock) { pendingQueue.size + if (activeSpecId != null) 1 else 0 }
        val notif = buildProgressNotification(
            title = spec.title,
            progress = DownloadProgress(0L, -1L, DownloadPhase.PREPARING, spec.title),
            queueCount = pendingCount,
            activeJobId = activeSpecId ?: spec.id
        )
        ServiceCompat.startForeground(
            this,
            NOTIF_ID_PROGRESS,
            notif,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )

        if (shouldStart) processNext()
    }

    private fun cancelItem(jobId: String) {
        var cancelCurrent = false
        synchronized(queueLock) {
            if (activeSpecId == jobId) {
                cancelCurrent = true
            } else {
                cancelledIds.add(jobId)
                pendingQueue.removeAll { it.id == jobId }
            }
        }
        if (cancelCurrent) {
            activeJob?.cancel()
        } else {
            DownloadCoordinator.markCancelled(jobId)
            val remaining = synchronized(queueLock) { pendingQueue.size + if (activeSpecId != null) 1 else 0 }
            if (remaining == 0 && !isProcessing) stopSelfCleanly()
        }
    }

    private fun cancelAll() {
        synchronized(queueLock) {
            while (pendingQueue.isNotEmpty()) {
                val removed = pendingQueue.removeFirst()
                DownloadCoordinator.markCancelled(removed.id)
            }
        }
        if (activeJob != null) activeJob?.cancel() else stopSelfCleanly()
    }

    private fun processNext() {
        val nextSpec: DownloadRequestSpec?
        val remainingCount: Int
        synchronized(queueLock) {
            while (pendingQueue.isNotEmpty() && cancelledIds.remove(pendingQueue.first().id)) {
                pendingQueue.removeFirst()
            }
            nextSpec = if (pendingQueue.isNotEmpty()) pendingQueue.removeFirst() else null
            activeSpecId = nextSpec?.id
            remainingCount = pendingQueue.size + if (nextSpec != null) 1 else 0
            if (nextSpec == null) isProcessing = false
        }

        if (nextSpec == null) {
            stopSelfCleanly()
            return
        }

        DownloadCoordinator.updateItem(nextSpec.id) {
            it.copy(status = QueueItemStatus.PREPARING, errorMessage = null)
        }
        notificationManager.notify(
            NOTIF_ID_PROGRESS,
            buildProgressNotification(
                title = nextSpec.title,
                progress = DownloadProgress(0L, -1L, DownloadPhase.PREPARING, nextSpec.title),
                queueCount = remainingCount,
                activeJobId = nextSpec.id
            )
        )

        activeJob = serviceScope.launch {
            try {
                val onProgress: (DownloadProgress) -> Unit = { progress ->
                    DownloadCoordinator.updateItem(nextSpec.id) { item ->
                        item.copy(
                            status = if (progress.phase == DownloadPhase.PREPARING) {
                                QueueItemStatus.PREPARING
                            } else {
                                QueueItemStatus.DOWNLOADING
                            },
                            progressPercent = progress.fraction,
                            bytesRead = progress.bytesRead,
                            totalBytes = progress.totalBytes,
                            speedText = progress.speedText,
                            etaSeconds = progress.etaSeconds
                        )
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastNotificationUpdateMs >= 450L || progress.phase == DownloadPhase.PREPARING) {
                        lastNotificationUpdateMs = now
                        val totalQueue = synchronized(queueLock) { pendingQueue.size + 1 }
                        notificationManager.notify(
                            NOTIF_ID_PROGRESS,
                            buildProgressNotification(
                                title = nextSpec.title,
                                progress = progress,
                                queueCount = totalQueue,
                                activeJobId = nextSpec.id
                            )
                        )
                    }
                }

                val isDirect = UrlUtils.isDirectVideoUrl(nextSpec.sourceUrl) &&
                    nextSpec.downloadUrl == nextSpec.sourceUrl

                val userCookies = if (settingsStore.hasUserCookies()) settingsStore.getUserCookiesFile() else null

                val result = when {
                    isDirect || nextSpec.engineMode == EngineMode.REMOTE_SERVER -> {
                        repository.downloadToGallery(
                            context = applicationContext,
                            downloadUrl = nextSpec.downloadUrl,
                            displayFileName = nextSpec.displayFileName,
                            title = nextSpec.title,
                            isAudio = nextSpec.isAudio,
                            apiKey = nextSpec.apiKey,
                            customFolderUri = nextSpec.customFolderUri,
                            onProgress = onProgress
                        )
                    }

                    else -> {
                        LocalYtDlpEngine.downloadLocal(
                            context = applicationContext,
                            spec = nextSpec,
                            repository = repository,
                            userCookiesFile = userCookies,
                            onProgress = onProgress
                        )
                    }
                }

                result.onSuccess { saved ->
                    val localThumb = LocalThumbCache.cacheThumbnailLocally(
                        applicationContext,
                        nextSpec.id,
                        nextSpec.thumbnailUrl
                    )
                    val record = DownloadRecord(
                        id = nextSpec.id,
                        title = nextSpec.title,
                        resolution = nextSpec.resolution,
                        fileName = saved.fileName,
                        uriString = saved.uriString,
                        sizeBytes = saved.bytesWritten,
                        timestampMillis = System.currentTimeMillis(),
                        sourceUrl = nextSpec.sourceUrl,
                        thumbnailUrl = nextSpec.thumbnailUrl,
                        isAudio = nextSpec.isAudio,
                        isPhoto = false,
                        localThumbPath = localThumb,
                        platform = UrlUtils.detectPlatform(nextSpec.sourceUrl),
                        fileExists = true,
                        author = runCatching { Uri.parse(nextSpec.sourceUrl).host?.removePrefix("www.") }.getOrNull().orEmpty()
                    )
                    settingsStore.appendHistory(record)
                    val folder = if (!nextSpec.customFolderUri.isNullOrBlank()) {
                        "carpeta elegida"
                    } else if (nextSpec.isAudio) {
                        "Music/ClipSaver"
                    } else {
                        "Movies/ClipSaver"
                    }
                    val msg = "Guardado en $folder: ${saved.fileName} (${UrlUtils.formatBytes(saved.bytesWritten)})"
                    DownloadCoordinator.markCompleted(nextSpec.id, msg)
                    showCompletionNotification(record)
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    val message = if (!isDirect && nextSpec.engineMode == EngineMode.LOCAL_DEVICE) {
                        LocalYtDlpEngine.formatReadableError(error)
                    } else {
                        formatNetworkError(error, nextSpec.backendUrl)
                    }
                    DownloadCoordinator.markFailed(nextSpec.id, message)
                    showErrorNotification(nextSpec.title, message)
                }
            } catch (_: CancellationException) {
                DownloadCoordinator.markCancelled(nextSpec.id)
            } finally {
                processNext()
            }
        }
    }

    private fun buildProgressNotification(
        title: String,
        progress: DownloadProgress,
        queueCount: Int,
        activeJobId: String
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getService(
            this,
            activeJobId.hashCode(),
            Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL_ITEM
                putExtra(EXTRA_JOB_ID, activeJobId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val fraction = progress.fraction
        val contentParts = mutableListOf<String>()
        if (queueCount > 1) contentParts += "Cola: $queueCount"
        when {
            progress.phase == DownloadPhase.PREPARING -> contentParts += "Preparando..."
            fraction != null -> contentParts += "${(fraction * 100).toInt()}%"
            progress.bytesRead > 0L -> contentParts += UrlUtils.formatBytes(progress.bytesRead)
        }
        progress.speedText?.let { contentParts += it }
        UrlUtils.formatEta(progress.etaSeconds)?.let { contentParts += "ETA $it" }

        val builder = NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(title)
            .setContentText(contentParts.joinToString(" · "))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Cancelar", cancelIntent)

        if (fraction != null) {
            builder.setProgress(100, (fraction * 100).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    private fun showCompletionNotification(record: DownloadRecord) {
        val mime = if (record.isAudio) "audio/*" else "video/*"
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(record.uriString), mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val contentPending = PendingIntent.getActivity(
            this,
            record.id.hashCode(),
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_COMPLETED)
            .setSmallIcon(if (record.isAudio) R.drawable.ic_audio else R.drawable.ic_video)
            .setContentTitle("Descarga completada")
            .setContentText("${record.title} (${UrlUtils.formatBytes(record.sizeBytes)})")
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .build()

        notificationManager.notify(System.currentTimeMillis().toInt(), notif)
    }

    private fun showErrorNotification(title: String, message: String) {
        val notif = NotificationCompat.Builder(this, CHANNEL_COMPLETED)
            .setSmallIcon(R.drawable.ic_error)
            .setContentTitle("Error al descargar: $title")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .build()

        notificationManager.notify(System.currentTimeMillis().toInt(), notif)
    }

    private fun stopSelfCleanly() {
        activeSpecId = null
        activeJob = null
        isProcessing = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannels() {
        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS,
            "Descargas en curso",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progreso de la cola de descargas de Clip Saver"
        }

        val completedChannel = NotificationChannel(
            CHANNEL_COMPLETED,
            "Descargas finalizadas",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avisos cuando una descarga termina o falla"
        }

        notificationManager.createNotificationChannel(progressChannel)
        notificationManager.createNotificationChannel(completedChannel)
    }

    private fun extractSpec(intent: Intent): DownloadRequestSpec? {
        val id = intent.getStringExtra(EXTRA_JOB_ID).orEmpty()
        val sourceUrl = intent.getStringExtra(EXTRA_SOURCE_URL).orEmpty()
        if (id.isBlank() || sourceUrl.isBlank()) return null

        val modeName = intent.getStringExtra(EXTRA_ENGINE_MODE).orEmpty()
        val engineMode = runCatching { EngineMode.valueOf(modeName) }.getOrDefault(EngineMode.LOCAL_DEVICE)

        return DownloadRequestSpec(
            id = id,
            engineMode = engineMode,
            sourceUrl = sourceUrl,
            downloadUrl = intent.getStringExtra(EXTRA_DOWNLOAD_URL).orEmpty(),
            formatId = intent.getStringExtra(EXTRA_FORMAT_ID).orEmpty().ifBlank { "best" },
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Video" },
            resolution = intent.getStringExtra(EXTRA_RESOLUTION).orEmpty().ifBlank { "Auto" },
            displayFileName = intent.getStringExtra(EXTRA_DISPLAY_FILE_NAME).orEmpty().ifBlank { "video.mp4" },
            isAudio = intent.getBooleanExtra(EXTRA_IS_AUDIO, false),
            embedMetadata = intent.getBooleanExtra(EXTRA_EMBED_METADATA, true),
            includeSubtitles = intent.getBooleanExtra(EXTRA_INCLUDE_SUBTITLES, false),
            thumbnailUrl = intent.getStringExtra(EXTRA_THUMBNAIL_URL),
            apiKey = intent.getStringExtra(EXTRA_API_KEY).orEmpty(),
            backendUrl = intent.getStringExtra(EXTRA_BACKEND_URL).orEmpty(),
            customFolderUri = intent.getStringExtra(EXTRA_CUSTOM_FOLDER_URI),
            trimStart = intent.getStringExtra(EXTRA_TRIM_START).orEmpty(),
            trimEnd = intent.getStringExtra(EXTRA_TRIM_END).orEmpty(),
            subtitleLang = intent.getStringExtra(EXTRA_SUBTITLE_LANG).orEmpty().ifBlank { "all,-live_chat" },
            separateSrt = intent.getBooleanExtra(EXTRA_SEPARATE_SRT, false)
        )
    }

    private fun formatNetworkError(error: Throwable, backendUrl: String): String {
        return when (error) {
            is ConnectException, is UnknownHostException ->
                "No se pudo conectar con tu servidor ($backendUrl). Verifica que backend/server.py esté encendido."
            is SocketTimeoutException ->
                "Tiempo de espera agotado al descargar desde $backendUrl."
            else -> error.message ?: "Ocurrió un error inesperado."
        }
    }

    companion object {
        const val ACTION_ENQUEUE_DOWNLOAD = "com.clipsaver.app.action.ENQUEUE_DOWNLOAD"
        const val ACTION_CANCEL_ITEM = "com.clipsaver.app.action.CANCEL_ITEM"
        const val ACTION_CANCEL_ALL = "com.clipsaver.app.action.CANCEL_ALL"

        const val EXTRA_JOB_ID = "extra_job_id"
        const val EXTRA_ENGINE_MODE = "extra_engine_mode"
        const val EXTRA_SOURCE_URL = "extra_source_url"
        const val EXTRA_DOWNLOAD_URL = "extra_download_url"
        const val EXTRA_FORMAT_ID = "extra_format_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_RESOLUTION = "extra_resolution"
        const val EXTRA_DISPLAY_FILE_NAME = "extra_display_file_name"
        const val EXTRA_IS_AUDIO = "extra_is_audio"
        const val EXTRA_EMBED_METADATA = "extra_embed_metadata"
        const val EXTRA_INCLUDE_SUBTITLES = "extra_include_subtitles"
        const val EXTRA_THUMBNAIL_URL = "extra_thumbnail_url"
        const val EXTRA_API_KEY = "extra_api_key"
        const val EXTRA_BACKEND_URL = "extra_backend_url"
        const val EXTRA_CUSTOM_FOLDER_URI = "extra_custom_folder_uri"
        const val EXTRA_TRIM_START = "extra_trim_start"
        const val EXTRA_TRIM_END = "extra_trim_end"
        const val EXTRA_SUBTITLE_LANG = "extra_subtitle_lang"
        const val EXTRA_SEPARATE_SRT = "extra_separate_srt"

        private const val CHANNEL_PROGRESS = "clipsaver_downloads"
        private const val CHANNEL_COMPLETED = "clipsaver_completed"
        private const val NOTIF_ID_PROGRESS = 1001

        fun enqueue(context: Context, spec: DownloadRequestSpec) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_ENQUEUE_DOWNLOAD
                putExtra(EXTRA_JOB_ID, spec.id)
                putExtra(EXTRA_ENGINE_MODE, spec.engineMode.name)
                putExtra(EXTRA_SOURCE_URL, spec.sourceUrl)
                putExtra(EXTRA_DOWNLOAD_URL, spec.downloadUrl)
                putExtra(EXTRA_FORMAT_ID, spec.formatId)
                putExtra(EXTRA_TITLE, spec.title)
                putExtra(EXTRA_RESOLUTION, spec.resolution)
                putExtra(EXTRA_DISPLAY_FILE_NAME, spec.displayFileName)
                putExtra(EXTRA_IS_AUDIO, spec.isAudio)
                putExtra(EXTRA_EMBED_METADATA, spec.embedMetadata)
                putExtra(EXTRA_INCLUDE_SUBTITLES, spec.includeSubtitles)
                putExtra(EXTRA_THUMBNAIL_URL, spec.thumbnailUrl)
                putExtra(EXTRA_API_KEY, spec.apiKey)
                putExtra(EXTRA_BACKEND_URL, spec.backendUrl)
                putExtra(EXTRA_CUSTOM_FOLDER_URI, spec.customFolderUri)
                putExtra(EXTRA_TRIM_START, spec.trimStart)
                putExtra(EXTRA_TRIM_END, spec.trimEnd)
                putExtra(EXTRA_SUBTITLE_LANG, spec.subtitleLang)
                putExtra(EXTRA_SEPARATE_SRT, spec.separateSrt)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelItem(context: Context, jobId: String) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL_ITEM
                putExtra(EXTRA_JOB_ID, jobId)
            }
            context.startService(intent)
        }
    }
}
