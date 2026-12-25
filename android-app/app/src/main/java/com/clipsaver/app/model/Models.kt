package com.clipsaver.app.model

enum class EngineMode {
    LOCAL_DEVICE,
    REMOTE_SERVER
}

enum class AppThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class HistoryFilter {
    ALL,
    VIDEO,
    AUDIO,
    PHOTO
}

enum class PlatformFilter(val label: String) {
    ALL("Todas"),
    TIKTOK("TikTok"),
    INSTAGRAM("Instagram"),
    X("X"),
    OTHER("Otras")
}

enum class FileNameTemplate(val id: String, val label: String) {
    TITLE_ONLY("title", "{titulo}"),
    AUTHOR_TITLE("author_title", "{autor}_{titulo}"),
    AUTHOR_TITLE_DATE("author_title_date", "{autor}_{titulo}_{fecha}")
}

enum class SubtitleLanguage(val code: String, val label: String) {
    ALL("all,-live_chat", "Todos"),
    ES("es,es-419", "Español"),
    EN("en", "Inglés")
}

enum class QueueItemStatus {
    QUEUED,
    PREPARING,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class VideoFormat(
    val id: String,
    val label: String,
    val resolution: String,
    val ext: String,
    val fileSizeBytes: Long? = null,
    val isAudio: Boolean = false
)

data class VideoMetadata(
    val sourceUrl: String,
    val title: String,
    val author: String,
    val durationSeconds: Int?,
    val thumbnailUrl: String?,
    val formats: List<VideoFormat>
)

data class CarouselSlide(
    val index: Int,
    val imageUrl: String,
    val selected: Boolean = true
)

data class CarouselMetadata(
    val sourceUrl: String,
    val title: String,
    val author: String,
    val slides: List<CarouselSlide>,
    val audioUrl: String? = null,
    val canTryYtDlpAudio: Boolean = false
)

data class DownloadRecord(
    val id: String,
    val title: String,
    val resolution: String,
    val fileName: String,
    val uriString: String,
    val sizeBytes: Long,
    val timestampMillis: Long,
    val sourceUrl: String,
    val thumbnailUrl: String? = null,
    val isAudio: Boolean = false,
    val isPhoto: Boolean = false,
    val slideUriStrings: List<String> = emptyList(),
    val localThumbPath: String? = null,
    val platform: String = "",
    val fileExists: Boolean = true,
    val author: String = ""
)

enum class DownloadPhase {
    PREPARING,
    TRANSFERRING
}

data class DownloadProgress(
    val bytesRead: Long,
    val totalBytes: Long,
    val phase: DownloadPhase = DownloadPhase.PREPARING,
    val title: String = "",
    val progressPercent: Float? = null,
    val speedBytesPerSec: Long? = null,
    val speedText: String? = null,
    val etaSeconds: Long? = null
) {
    val fraction: Float?
        get() = when {
            progressPercent != null -> progressPercent.coerceIn(0f, 1f)
            phase == DownloadPhase.TRANSFERRING && totalBytes > 0L ->
                (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> null
        }
}

data class DownloadRequestSpec(
    val id: String,
    val engineMode: EngineMode,
    val sourceUrl: String,
    val downloadUrl: String,
    val formatId: String,
    val title: String,
    val resolution: String,
    val displayFileName: String,
    val isAudio: Boolean,
    val embedMetadata: Boolean,
    val includeSubtitles: Boolean,
    val thumbnailUrl: String?,
    val apiKey: String,
    val backendUrl: String,
    val customFolderUri: String?,
    val trimStart: String = "",
    val trimEnd: String = "",
    val subtitleLang: String = "all,-live_chat",
    val separateSrt: Boolean = false
)

data class QueuedDownloadItem(
    val spec: DownloadRequestSpec,
    val status: QueueItemStatus = QueueItemStatus.QUEUED,
    val progressPercent: Float? = null,
    val bytesRead: Long = 0L,
    val totalBytes: Long = -1L,
    val speedText: String? = null,
    val etaSeconds: Long? = null,
    val errorMessage: String? = null
)

sealed interface BackendConnectionStatus {
    data object Unknown : BackendConnectionStatus
    data object Checking : BackendConnectionStatus
    data class Connected(val message: String) : BackendConnectionStatus
    data class Error(val message: String) : BackendConnectionStatus
}

enum class AppTab {
    DOWNLOAD,
    HISTORY
}

enum class SlideshowTransition(val label: String) {
    CUT("Corte directo"),
    FADE("Fundido")
}

enum class SlideshowAspectRatio(val label: String, val width: Int, val height: Int) {
    VERTICAL_9_16("9:16 Vertical", 1080, 1920),
    SQUARE_1_1("1:1 Cuadrado", 1080, 1080),
    HORIZONTAL_16_9("16:9 Horizontal", 1920, 1080)
}

data class EditableSlide(
    val id: String,
    val imageSource: String,
    val durationSec: Float = 3.0f
)

data class SlideshowEditorState(
    val sourceUrl: String,
    val title: String,
    val author: String,
    val outputName: String,
    val slides: List<EditableSlide>,
    val originalAudioUrl: String? = null,
    val canExtractYtDlpAudio: Boolean = false,
    val customAudioUri: String? = null,
    val includeAudio: Boolean = true,
    val audioStartSec: Float = 0f,
    val transition: SlideshowTransition = SlideshowTransition.CUT,
    val aspectRatio: SlideshowAspectRatio = SlideshowAspectRatio.VERTICAL_9_16
)

data class ApkAssetCandidate(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val hasUpdate: Boolean,
    val releaseTitle: String,
    val releaseNotes: String,
    val publishedAt: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val releaseUrl: String
)

enum class AppUpdateInstallPhase {
    IDLE,
    CHECKING,
    DOWNLOADING,
    NEEDS_PERMISSION,
    INSTALLING,
    SUCCESS,
    ERROR
}

data class AppUpdateState(
    val installedVersion: String = "3.2.0",
    val phase: AppUpdateInstallPhase = AppUpdateInstallPhase.IDLE,
    val info: AppUpdateInfo? = null,
    val downloadPercent: Int? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val cachedApkFileName: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val showDialog: Boolean = false
)

data class UiState(
    val urlInput: String = "",
    val engineMode: EngineMode = EngineMode.LOCAL_DEVICE,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val useDynamicColor: Boolean = false,
    val fileNameTemplate: FileNameTemplate = FileNameTemplate.TITLE_ONLY,
    val customFolderUri: String? = null,
    val hasUserCookies: Boolean = false,
    val appLockEnabled: Boolean = false,
    val isAppUnlocked: Boolean = true,
    val cacheSizeBytes: Long = 0L,
    val ytDlpVersion: String? = null,
    val isUpdatingYtDlp: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val updateCheckMessage: String? = null,
    val backendUrl: String = DEFAULT_BACKEND_URL,
    val apiKey: String = "",
    val hasConfiguredBackend: Boolean = false,
    val isDiscoveringLan: Boolean = false,
    val backendStatus: BackendConnectionStatus = BackendConnectionStatus.Unknown,
    val clipboardSuggestionUrl: String? = null,
    val isLoadingMetadata: Boolean = false,
    val isSavingThumbnail: Boolean = false,
    val metadata: VideoMetadata? = null,
    val carousel: CarouselMetadata? = null,
    val isSavingCarousel: Boolean = false,
    val isConvertingCarouselVideo: Boolean = false,
    val carouselSaveProgress: Pair<Int, Int>? = null,
    val failedCarouselSlideIndices: Set<Int> = emptySet(),
    val selectedFormatId: String = "best",
    val customFileName: String = "",
    val embedMetadata: Boolean = true,
    val includeSubtitles: Boolean = false,
    val subtitleLanguage: SubtitleLanguage = SubtitleLanguage.ALL,
    val separateSrt: Boolean = false,
    val trimStart: String = "",
    val trimEnd: String = "",
    val isDuplicateSource: Boolean = false,
    val queue: List<QueuedDownloadItem> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val history: List<DownloadRecord> = emptyList(),
    val historySearchQuery: String = "",
    val historyFilter: HistoryFilter = HistoryFilter.ALL,
    val historyPlatformFilter: PlatformFilter = PlatformFilter.ALL,
    val selectedHistoryIds: Set<String> = emptySet(),
    val playingRecord: DownloadRecord? = null,
    val viewingPhotoUris: List<String>? = null,
    val viewingPhotoInitialIndex: Int = 0,
    val viewingPhotoTitle: String = "",
    val showSettingsDialog: Boolean = false,
    val showBatchDialog: Boolean = false,
    val slideshowEditor: SlideshowEditorState? = null,
    val appUpdate: AppUpdateState = AppUpdateState(),
    val hasUnseenHistory: Boolean = false,
    val selectedTab: AppTab = AppTab.DOWNLOAD
) {
    val isDownloading: Boolean
        get() = queue.any {
            it.status == QueueItemStatus.PREPARING ||
                it.status == QueueItemStatus.DOWNLOADING ||
                it.status == QueueItemStatus.QUEUED
        }
}

const val DEFAULT_BACKEND_URL = "http://192.168.1.100:8000"
