package com.clipsaver.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipsaver.app.data.AppUpdater
import com.clipsaver.app.data.CacheManager
import com.clipsaver.app.data.CarouselExtractor
import com.clipsaver.app.data.LanDiscovery
import com.clipsaver.app.data.LocalThumbCache
import com.clipsaver.app.data.LocalYtDlpEngine
import com.clipsaver.app.data.SettingsStore
import com.clipsaver.app.data.UpdateChecker
import com.clipsaver.app.data.VideoRepository
import com.clipsaver.app.model.AppTab
import com.clipsaver.app.model.AppThemeMode
import com.clipsaver.app.model.AppUpdateInstallPhase
import com.clipsaver.app.model.AppUpdateState
import com.clipsaver.app.model.BackendConnectionStatus
import com.clipsaver.app.model.CarouselMetadata
import com.clipsaver.app.model.CarouselSlide
import com.clipsaver.app.model.DownloadRecord
import com.clipsaver.app.model.DownloadRequestSpec
import com.clipsaver.app.model.EditableSlide
import com.clipsaver.app.model.EngineMode
import com.clipsaver.app.model.FileNameTemplate
import com.clipsaver.app.model.HistoryFilter
import com.clipsaver.app.model.PlatformFilter
import com.clipsaver.app.model.SlideshowEditorState
import com.clipsaver.app.model.SubtitleLanguage
import com.clipsaver.app.model.UiState
import com.clipsaver.app.service.DownloadCoordinator
import com.clipsaver.app.service.DownloadForegroundService
import com.clipsaver.app.service.UpdateInstallReceiver
import com.clipsaver.app.util.SlideshowMath
import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsStore = SettingsStore(application)
    private val repository = VideoRepository()
    private val dateStampFormat = SimpleDateFormat("yyyyMMdd", Locale.US)

    private val initialLockEnabled = settingsStore.loadAppLockEnabled()

    private val _uiState = MutableStateFlow(
        UiState(
            engineMode = settingsStore.loadEngineMode(),
            themeMode = settingsStore.loadThemeMode(),
            useDynamicColor = settingsStore.loadUseDynamicColor(),
            fileNameTemplate = settingsStore.loadFileNameTemplate(),
            customFolderUri = settingsStore.loadCustomFolderUri(),
            hasUserCookies = settingsStore.hasUserCookies(),
            appLockEnabled = initialLockEnabled,
            isAppUnlocked = !initialLockEnabled,
            backendUrl = settingsStore.loadBackendUrl(),
            apiKey = settingsStore.loadApiKey(),
            hasConfiguredBackend = settingsStore.hasConfiguredBackend(),
            appUpdate = AppUpdateState(installedVersion = AppUpdater.getInstalledVersionName(application)),
            history = settingsStore.loadHistory()
        )
    )
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var lastObservedEventVersion = 0L
    private var lastDismissedClipboardUrl: String? = null
    private var carouselSaveJob: Job? = null
    private var appUpdateJob: Job? = null

    init {
        DownloadCoordinator.restoreFromStore(settingsStore)
        lastObservedEventVersion = DownloadCoordinator.state.value.eventVersion

        viewModelScope.launch {
            DownloadCoordinator.state.collect { queueState ->
                val hasNewEvent = queueState.eventVersion != lastObservedEventVersion
                if (hasNewEvent) lastObservedEventVersion = queueState.eventVersion

                _uiState.update { current ->
                    val updatedHistory = if (hasNewEvent) settingsStore.loadHistory() else current.history
                    val grewHistory = hasNewEvent && updatedHistory.size > current.history.size
                    current.copy(
                        queue = queueState.items,
                        history = updatedHistory,
                        hasUnseenHistory = if (grewHistory && current.selectedTab != AppTab.HISTORY) {
                            true
                        } else {
                            current.hasUnseenHistory
                        },
                        statusMessage = if (hasNewEvent && queueState.lastEventMessage != null) {
                            queueState.lastEventMessage
                        } else current.statusMessage,
                        errorMessage = if (hasNewEvent && queueState.lastEventError != null) {
                            queueState.lastEventError
                        } else current.errorMessage
                    )
                }
                if (hasNewEvent) {
                    refreshHistoryAvailability()
                    refreshCacheSize()
                }
            }
        }
        refreshHistoryAvailability()
        refreshCacheSize()
        loadLocalEngineVersion()

        viewModelScope.launch {
            UpdateInstallReceiver.installEvents.collect { evt ->
                _uiState.update { state ->
                    val nextPhase = when (evt.statusName) {
                        "success" -> AppUpdateInstallPhase.SUCCESS
                        "cancelled" -> AppUpdateInstallPhase.IDLE
                        else -> AppUpdateInstallPhase.ERROR
                    }
                    state.copy(
                        appUpdate = state.appUpdate.copy(
                            phase = nextPhase,
                            statusMessage = if (evt.statusName == "success" || evt.statusName == "cancelled") evt.message else null,
                            errorMessage = if (evt.statusName == "failed") evt.message else null
                        )
                    )
                }
            }
        }
        checkForAppUpdate(silent = true)
    }

    private fun loadLocalEngineVersion() {
        viewModelScope.launch {
            val version = LocalYtDlpEngine.getVersion(getApplication())
            _uiState.update { it.copy(ytDlpVersion = version) }
        }
    }

    private fun formattedName(title: String, author: String): String {
        return UrlUtils.applyFileNameTemplate(
            template = _uiState.value.fileNameTemplate,
            title = title,
            author = author,
            dateString = dateStampFormat.format(Date())
        )
    }

    fun unlockApp() {
        _uiState.update { it.copy(isAppUnlocked = true) }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        settingsStore.saveAppLockEnabled(enabled)
        _uiState.update { it.copy(appLockEnabled = enabled, isAppUnlocked = true) }
    }

    fun checkClipboardText(rawText: String?) {
        val candidate = rawText?.let { UrlUtils.extractFirstUrl(it) } ?: return
        val currentUrl = _uiState.value.urlInput.trim()
        if (UrlUtils.normalizeUrlForComparison(candidate) == UrlUtils.normalizeUrlForComparison(currentUrl)) return
        if (candidate == lastDismissedClipboardUrl) return
        _uiState.update { it.copy(clipboardSuggestionUrl = candidate) }
    }

    fun acceptClipboardSuggestion() {
        val url = _uiState.value.clipboardSuggestionUrl ?: return
        _uiState.update {
            it.copy(
                urlInput = url,
                clipboardSuggestionUrl = null,
                isDuplicateSource = checkIsDuplicate(url)
            )
        }
        analyzeOrDownload()
    }

    fun dismissClipboardSuggestion() {
        lastDismissedClipboardUrl = _uiState.value.clipboardSuggestionUrl
        _uiState.update { it.copy(clipboardSuggestionUrl = null) }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update {
            it.copy(
                selectedTab = tab,
                selectedHistoryIds = if (tab != AppTab.HISTORY) emptySet() else it.selectedHistoryIds,
                hasUnseenHistory = if (tab == AppTab.HISTORY) false else it.hasUnseenHistory
            )
        }
        if (tab == AppTab.HISTORY) {
            refreshHistoryAvailability()
        }
    }

    fun openBatchDialog() {
        _uiState.update { it.copy(showBatchDialog = true) }
    }

    fun closeBatchDialog() {
        _uiState.update { it.copy(showBatchDialog = false) }
    }

    fun enqueueBatchUrls(rawMultilineText: String, audioOnly: Boolean, maxItems: Int = 20) {
        val allUrls = rawMultilineText
            .lineSequence()
            .mapNotNull { UrlUtils.extractFirstUrl(it) }
            .distinctBy { UrlUtils.normalizeUrlForComparison(it) }
            .toList()

        val urls = if (maxItems > 0) allUrls.take(maxItems) else allUrls
        if (urls.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "No se encontraron enlaces válidos (http:// o https://) en la lista.")
            }
            return
        }

        val state = _uiState.value
        urls.forEachIndexed { index, url ->
            val isDirect = UrlUtils.isDirectVideoUrl(url)
            val isAudio = audioOnly || (isDirect && UrlUtils.isAudioExtension(url.substringBefore('?').substringAfterLast('.', "")))
            val formatId = when {
                isDirect -> "direct"
                audioOnly -> "audio_only"
                else -> "best"
            }
            val ext = when {
                isDirect -> url.substringBefore('?').substringAfterLast('.', if (isAudio) "mp3" else "mp4").lowercase()
                audioOnly -> "mp3"
                else -> "mp4"
            }
            val title = UrlUtils.extractFileNameFromUrl(url).let {
                if (it == "video") "Lote ${index + 1}" else it
            }
            val downloadUrl = when {
                isDirect -> url
                state.engineMode == EngineMode.REMOTE_SERVER ->
                    runCatching { repository.buildBackendDownloadUrl(state.backendUrl, url, formatId) }.getOrDefault("")
                else -> ""
            }
            val spec = DownloadRequestSpec(
                id = UUID.randomUUID().toString(),
                engineMode = if (isDirect) EngineMode.REMOTE_SERVER else state.engineMode,
                sourceUrl = url,
                downloadUrl = downloadUrl,
                formatId = formatId,
                title = title,
                resolution = if (audioOnly) "Solo audio MP3" else "Auto (Full HD)",
                displayFileName = "${UrlUtils.sanitizeFileName(title)}.$ext",
                isAudio = isAudio,
                embedMetadata = state.embedMetadata,
                includeSubtitles = state.includeSubtitles && !audioOnly,
                thumbnailUrl = null,
                apiKey = state.apiKey,
                backendUrl = state.backendUrl,
                customFolderUri = state.customFolderUri,
                subtitleLang = state.subtitleLanguage.code,
                separateSrt = state.separateSrt
            )
            DownloadForegroundService.enqueue(getApplication(), spec)
        }

        val truncatedNote = if (allUrls.size > urls.size) " (limitado a ${urls.size} de ${allUrls.size})" else ""
        _uiState.update {
            it.copy(
                showBatchDialog = false,
                errorMessage = null,
                statusMessage = "Añadidos ${urls.size} enlace(s) a la cola$truncatedNote."
            )
        }
    }

    fun onUrlChanged(value: String) {
        _uiState.update {
            it.copy(
                urlInput = value,
                metadata = if (value.trim() != it.metadata?.sourceUrl) null else it.metadata,
                carousel = if (value.trim() != it.carousel?.sourceUrl) null else it.carousel,
                carouselSaveProgress = null,
                failedCarouselSlideIndices = emptySet(),
                isDuplicateSource = checkIsDuplicate(value),
                errorMessage = null,
                statusMessage = null
            )
        }
    }

    fun clearUrl() {
        _uiState.update {
            it.copy(
                urlInput = "",
                metadata = null,
                carousel = null,
                carouselSaveProgress = null,
                failedCarouselSlideIndices = emptySet(),
                customFileName = "",
                trimStart = "",
                trimEnd = "",
                selectedFormatId = "best",
                isDuplicateSource = false,
                errorMessage = null,
                statusMessage = null
            )
        }
    }

    fun onCustomFileNameChanged(name: String) {
        _uiState.update { it.copy(customFileName = name) }
    }

    fun onEmbedMetadataChanged(enabled: Boolean) {
        _uiState.update { it.copy(embedMetadata = enabled) }
    }

    fun onIncludeSubtitlesChanged(enabled: Boolean) {
        _uiState.update { it.copy(includeSubtitles = enabled) }
    }

    fun onSubtitleLanguageChanged(lang: SubtitleLanguage) {
        _uiState.update { it.copy(subtitleLanguage = lang) }
    }

    fun onSeparateSrtChanged(enabled: Boolean) {
        _uiState.update { it.copy(separateSrt = enabled) }
    }

    fun onTrimStartChanged(value: String) {
        _uiState.update { it.copy(trimStart = value) }
    }

    fun onTrimEndChanged(value: String) {
        _uiState.update { it.copy(trimEnd = value) }
    }

    fun setFileNameTemplate(template: FileNameTemplate) {
        settingsStore.saveFileNameTemplate(template)
        _uiState.update { it.copy(fileNameTemplate = template) }
    }

    fun onSharedTextReceived(rawText: String) {
        val extracted = UrlUtils.extractFirstUrl(rawText) ?: rawText.trim()
        if (extracted.isBlank()) return

        _uiState.update {
            it.copy(
                urlInput = extracted,
                selectedTab = AppTab.DOWNLOAD,
                metadata = null,
                carousel = null,
                isDuplicateSource = checkIsDuplicate(extracted),
                errorMessage = null,
                statusMessage = "Enlace cargado."
            )
        }

        if (!UrlUtils.isValidHttpUrl(extracted)) return
        when {
            UrlUtils.isDirectImageUrl(extracted) -> analyzeCarousel(extracted)
            UrlUtils.isDirectVideoUrl(extracted) -> enqueueDirectDownload(extracted)
            else -> analyzeVideo(extracted)
        }
    }

    fun onConnectDeepLink(uriString: String) {
        val data = UrlUtils.parseConnectDeepLink(uriString) ?: run {
            _uiState.update { it.copy(errorMessage = "El código QR de conexión no es válido.") }
            return
        }
        val apiKey = data.apiKey.orEmpty()
        settingsStore.saveEngineMode(EngineMode.REMOTE_SERVER)
        settingsStore.saveBackendUrl(data.serverUrl, markConfigured = true)
        settingsStore.saveApiKey(apiKey)

        _uiState.update {
            it.copy(
                engineMode = EngineMode.REMOTE_SERVER,
                backendUrl = data.serverUrl,
                apiKey = apiKey,
                hasConfiguredBackend = true,
                showSettingsDialog = true,
                statusMessage = "Servidor enlazado desde código QR."
            )
        }
        testBackendConnection(data.serverUrl, apiKey)
    }

    fun selectFormat(formatId: String) {
        _uiState.update { it.copy(selectedFormatId = formatId) }
    }

    fun analyzeOrDownload() {
        val rawInput = _uiState.value.urlInput
        val extractedUrl = UrlUtils.extractFirstUrl(rawInput) ?: rawInput.trim()

        if (!UrlUtils.isValidHttpUrl(extractedUrl)) {
            _uiState.update {
                it.copy(errorMessage = "Ingresa o pega un enlace válido que empiece por http:// o https://")
            }
            return
        }

        if (extractedUrl != rawInput) {
            _uiState.update { it.copy(urlInput = extractedUrl, isDuplicateSource = checkIsDuplicate(extractedUrl)) }
        }

        when {
            UrlUtils.isDirectImageUrl(extractedUrl) -> analyzeCarousel(extractedUrl)
            UrlUtils.isDirectVideoUrl(extractedUrl) -> enqueueDirectDownload(extractedUrl)
            else -> analyzeVideo(extractedUrl)
        }
    }

    private fun analyzeCarousel(url: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingMetadata = true,
                    metadata = null,
                    carousel = null,
                    carouselSaveProgress = null,
                    failedCarouselSlideIndices = emptySet(),
                    errorMessage = null,
                    statusMessage = "Extrayendo fotos del carrusel..."
                )
            }
            CarouselExtractor.extractCarousel(url)
                .onSuccess { carouselMeta ->
                    _uiState.update {
                        it.copy(
                            isLoadingMetadata = false,
                            carousel = carouselMeta,
                            metadata = null,
                            customFileName = formattedName(carouselMeta.title, carouselMeta.author),
                            statusMessage = "Carrusel detectado: ${carouselMeta.slides.size} foto(s) listas para guardar.",
                            errorMessage = null
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoadingMetadata = false,
                            carousel = null,
                            statusMessage = null,
                            errorMessage = error.message ?: "No se pudo leer el carrusel de fotos."
                        )
                    }
                }
        }
    }

    fun toggleCarouselSlide(index: Int) {
        _uiState.update { state ->
            val current = state.carousel ?: return@update state
            val updatedSlides = current.slides.map { slide ->
                if (slide.index == index) slide.copy(selected = !slide.selected) else slide
            }
            state.copy(carousel = current.copy(slides = updatedSlides))
        }
    }

    fun selectAllCarouselSlides(selectAll: Boolean) {
        _uiState.update { state ->
            val current = state.carousel ?: return@update state
            state.copy(carousel = current.copy(slides = current.slides.map { it.copy(selected = selectAll) }))
        }
    }

    fun cancelCarouselSave() {
        carouselSaveJob?.cancel()
        carouselSaveJob = null
        _uiState.update {
            it.copy(
                isSavingCarousel = false,
                carouselSaveProgress = null,
                statusMessage = "Guardado de carrusel cancelado."
            )
        }
    }

    fun retryFailedCarouselSlides() {
        val state = _uiState.value
        val carousel = state.carousel ?: return
        val failedIndices = state.failedCarouselSlideIndices
        if (failedIndices.isEmpty()) return
        val toRetry = carousel.slides.filter { it.index in failedIndices }
        saveCarouselSlidesInternal(carousel, toRetry)
    }

    fun saveSelectedCarouselImages() {
        val state = _uiState.value
        val carousel = state.carousel ?: return
        val selectedSlides = carousel.slides.filter { it.selected }
        if (selectedSlides.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Selecciona al menos una foto para guardar.") }
            return
        }
        saveCarouselSlidesInternal(carousel, selectedSlides)
    }

    private fun saveCarouselSlidesInternal(
        carousel: CarouselMetadata,
        slidesToSave: List<CarouselSlide>
    ) {
        val state = _uiState.value
        val baseName = UrlUtils.sanitizeFileName(state.customFileName.trim().ifBlank { carousel.title })
        val customFolderUri = state.customFolderUri

        carouselSaveJob?.cancel()
        carouselSaveJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSavingCarousel = true,
                    carouselSaveProgress = 0 to slidesToSave.size,
                    failedCarouselSlideIndices = emptySet(),
                    errorMessage = null,
                    statusMessage = "Guardando ${slidesToSave.size} foto(s) en paralelo..."
                )
            }

            val semaphore = Semaphore(3)
            val mutex = Mutex()
            val savedResults = mutableListOf<Triple<Int, String, Long>>()
            val failedIndices = mutableSetOf<Int>()
            var completed = 0
            var lastError: String? = null

            try {
                withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    slidesToSave.map { slide ->
                        async {
                            semaphore.withPermit {
                                val numberedName = "${baseName}_${String.format(Locale.US, "%02d", slide.index + 1)}"
                                val res = repository.downloadImageToGallery(
                                    context = app,
                                    imageUrl = slide.imageUrl,
                                    fileNameBase = numberedName,
                                    customFolderUri = customFolderUri
                                )
                                mutex.withLock {
                                    completed += 1
                                    res.onSuccess { saved ->
                                        savedResults += Triple(slide.index, saved.uriString, saved.bytesWritten)
                                    }.onFailure { err ->
                                        if (err is CancellationException) throw err
                                        failedIndices += slide.index
                                        lastError = err.message
                                    }
                                    _uiState.update {
                                        it.copy(carouselSaveProgress = completed to slidesToSave.size)
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            } catch (_: CancellationException) {
                return@launch
            }

            val orderedUris = savedResults.sortedBy { it.first }.map { it.second }
            val totalBytes = savedResults.sumOf { it.third }

            if (orderedUris.isNotEmpty()) {
                val recordId = UUID.randomUUID().toString()
                val firstThumb = carousel.slides.firstOrNull { it.index == savedResults.minByOrNull { r -> r.first }?.first }?.imageUrl
                    ?: carousel.slides.firstOrNull()?.imageUrl
                val localThumb = LocalThumbCache.cacheThumbnailLocally(getApplication(), recordId, firstThumb)

                val record = DownloadRecord(
                    id = recordId,
                    title = baseName,
                    resolution = if (orderedUris.size == 1) "1 foto" else "${orderedUris.size} fotos",
                    fileName = "${baseName}.jpg",
                    uriString = orderedUris.first(),
                    sizeBytes = totalBytes,
                    timestampMillis = System.currentTimeMillis(),
                    sourceUrl = carousel.sourceUrl,
                    thumbnailUrl = firstThumb,
                    isAudio = false,
                    isPhoto = true,
                    slideUriStrings = orderedUris,
                    localThumbPath = localThumb,
                    platform = UrlUtils.detectPlatform(carousel.sourceUrl),
                    fileExists = true,
                    author = carousel.author
                )
                val updatedHistory = settingsStore.appendHistory(record)
                _uiState.update {
                    it.copy(
                        history = updatedHistory,
                        hasUnseenHistory = it.selectedTab != AppTab.HISTORY
                    )
                }
            }

            val destination = if (!customFolderUri.isNullOrBlank()) "carpeta elegida" else "Pictures/ClipSaver"
            _uiState.update {
                it.copy(
                    isSavingCarousel = false,
                    carouselSaveProgress = null,
                    failedCarouselSlideIndices = failedIndices,
                    statusMessage = if (orderedUris.isNotEmpty()) {
                        "Guardadas ${orderedUris.size} de ${slidesToSave.size} foto(s) en $destination."
                    } else null,
                    errorMessage = if (failedIndices.isNotEmpty() && orderedUris.isEmpty()) {
                        lastError ?: "No se pudieron guardar las imágenes."
                    } else if (failedIndices.isNotEmpty()) {
                        "Fallaron ${failedIndices.size} foto(s). Puedes pulsar Reintentar fallidas."
                    } else null
                )
            }
            refreshCacheSize()
        }
    }

    fun openSlideshowEditorFromCarousel() {
        val state = _uiState.value
        val carousel = state.carousel ?: return
        val selectedSlides = carousel.slides.filter { it.selected }
        if (selectedSlides.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Selecciona al menos una foto para editar el video.") }
            return
        }
        val baseName = UrlUtils.sanitizeFileName(state.customFileName.trim().ifBlank { carousel.title })
        val editorSlides = selectedSlides.map { slide ->
            EditableSlide(
                id = UUID.randomUUID().toString(),
                imageSource = slide.imageUrl,
                durationSec = 3.0f
            )
        }
        val hasAudio = !carousel.audioUrl.isNullOrBlank() || carousel.canTryYtDlpAudio
        _uiState.update {
            it.copy(
                errorMessage = null,
                slideshowEditor = SlideshowEditorState(
                    sourceUrl = carousel.sourceUrl,
                    title = carousel.title,
                    author = carousel.author,
                    outputName = "${baseName}_video",
                    slides = editorSlides,
                    originalAudioUrl = carousel.audioUrl,
                    canExtractYtDlpAudio = carousel.canTryYtDlpAudio,
                    includeAudio = hasAudio
                )
            )
        }
    }

    fun openSlideshowEditorFromHistory(record: DownloadRecord) {
        if (!record.isPhoto || !record.fileExists) return
        val uris = if (record.slideUriStrings.isNotEmpty()) record.slideUriStrings else listOf(record.uriString)
        if (uris.isEmpty()) return
        val baseName = UrlUtils.sanitizeFileName(record.title)
        val editorSlides = uris.map { uri ->
            EditableSlide(
                id = UUID.randomUUID().toString(),
                imageSource = uri,
                durationSec = 3.0f
            )
        }
        val canTryOriginalAudio = UrlUtils.isTikTokPhotoUrl(record.sourceUrl)
        _uiState.update {
            it.copy(
                errorMessage = null,
                slideshowEditor = SlideshowEditorState(
                    sourceUrl = record.sourceUrl,
                    title = record.title,
                    author = record.author,
                    outputName = "${baseName}_video",
                    slides = editorSlides,
                    originalAudioUrl = null,
                    canExtractYtDlpAudio = canTryOriginalAudio,
                    includeAudio = canTryOriginalAudio
                )
            )
        }
    }

    fun closeSlideshowEditor() {
        if (_uiState.value.isConvertingCarouselVideo) return
        _uiState.update { it.copy(slideshowEditor = null) }
    }

    fun updateSlideshowEditor(transform: (SlideshowEditorState) -> SlideshowEditorState) {
        _uiState.update { state ->
            val current = state.slideshowEditor ?: return@update state
            state.copy(slideshowEditor = transform(current))
        }
    }

    fun updateSlideDuration(slideId: String, durationSec: Float) {
        val clamped = SlideshowMath.clampSlideDuration(durationSec)
        updateSlideshowEditor { editor ->
            editor.copy(
                slides = editor.slides.map { slide ->
                    if (slide.id == slideId) slide.copy(durationSec = clamped) else slide
                }
            )
        }
    }

    fun moveSlide(index: Int, delta: Int) {
        updateSlideshowEditor { editor ->
            val target = index + delta
            if (index !in editor.slides.indices || target !in editor.slides.indices) return@updateSlideshowEditor editor
            val mutable = editor.slides.toMutableList()
            val item = mutable.removeAt(index)
            mutable.add(target, item)
            editor.copy(slides = mutable)
        }
    }

    fun removeSlide(slideId: String) {
        updateSlideshowEditor { editor ->
            if (editor.slides.size <= 1) return@updateSlideshowEditor editor
            editor.copy(slides = editor.slides.filterNot { it.id == slideId })
        }
    }

    fun setTargetTotalDuration(targetSec: Float) {
        updateSlideshowEditor { editor ->
            editor.copy(slides = SlideshowMath.rescaleToTotalDuration(editor.slides, targetSec))
        }
    }

    fun exportEditedSlideshow() {
        val state = _uiState.value
        val editor = state.slideshowEditor ?: return
        if (editor.slides.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Añade al menos una foto para exportar el video.") }
            return
        }
        val app = getApplication<Application>()
        val userCookies = if (settingsStore.hasUserCookies()) settingsStore.getUserCookiesFile() else null
        val baseName = UrlUtils.sanitizeFileName(editor.outputName.trim().ifBlank { editor.title })
        val totalSec = SlideshowMath.totalDuration(editor.slides)

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isConvertingCarouselVideo = true,
                    errorMessage = null,
                    statusMessage = "Renderizando video editado (${SlideshowMath.formatSeconds(totalSec)})..."
                )
            }

            val tempDir = File(app.cacheDir, "clipsaver_dl/editor_${System.currentTimeMillis()}")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    tempDir.mkdirs()
                    val http = OkHttpClient.Builder()
                        .connectTimeout(15, TimeUnit.SECONDS)
                        .readTimeout(30, TimeUnit.SECONDS)
                        .build()

                    val imageFiles = editor.slides.mapIndexed { idx, slide ->
                        val src = slide.imageSource.trim()
                        val outFile = File(tempDir, "img_${String.format(Locale.US, "%02d", idx)}.jpg")
                        when {
                            src.startsWith("http://", ignoreCase = true) || src.startsWith("https://", ignoreCase = true) -> {
                                if (!UrlUtils.isSecureDirectDownloadUrl(src)) {
                                    throw IllegalArgumentException("URL de imagen no segura.")
                                }
                                http.newCall(Request.Builder().url(src).get().build()).execute().use { resp ->
                                    if (!resp.isSuccessful) throw IllegalStateException("Error descargando foto ${idx + 1}.")
                                    FileOutputStream(outFile).use { out -> resp.body?.byteStream()?.copyTo(out) }
                                }
                            }
                            src.startsWith("content://", ignoreCase = true) || src.startsWith("file://", ignoreCase = true) -> {
                                val uri = Uri.parse(src)
                                val stream = app.contentResolver.openInputStream(uri)
                                    ?: throw IllegalStateException("No se pudo abrir la foto ${idx + 1} desde la galería.")
                                stream.use { input ->
                                    FileOutputStream(outFile).use { out -> input.copyTo(out) }
                                }
                            }
                            else -> {
                                val localFile = File(src)
                                if (!localFile.exists()) {
                                    throw IllegalStateException("No se encontró la imagen ${idx + 1}.")
                                }
                                localFile.copyTo(outFile, overwrite = true)
                            }
                        }
                        if (!outFile.exists() || outFile.length() == 0L) {
                            throw IllegalStateException("La foto ${idx + 1} está vacía o dañada.")
                        }
                        outFile
                    }

                    val audioFile: File? = if (!editor.includeAudio) {
                        null
                    } else {
                        resolveEditorAudioFile(
                            app = app,
                            editor = editor,
                            tempDir = tempDir,
                            http = http,
                            userCookies = userCookies
                        )
                    }

                    LocalYtDlpEngine.renderEditedSlideshowMp4(
                        context = app,
                        imageFiles = imageFiles,
                        durationsSec = editor.slides.map { it.durationSec },
                        audioFile = audioFile,
                        audioStartSec = editor.audioStartSec,
                        transition = editor.transition,
                        aspectRatio = editor.aspectRatio,
                        outputBaseName = baseName,
                        customFolderUri = state.customFolderUri,
                        repository = repository
                    ).getOrThrow()
                }.also {
                    runCatching { tempDir.deleteRecursively() }
                }
            }

            result.onSuccess { saved ->
                val recordId = UUID.randomUUID().toString()
                val firstImage = editor.slides.firstOrNull()?.imageSource
                val remoteThumb = firstImage?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                val localThumb = if (remoteThumb != null) {
                    LocalThumbCache.cacheThumbnailLocally(app, recordId, remoteThumb)
                } else null
                val record = DownloadRecord(
                    id = recordId,
                    title = baseName,
                    resolution = "${editor.aspectRatio.label.substringBefore(' ')} · ${SlideshowMath.formatSeconds(totalSec)}",
                    fileName = saved.fileName,
                    uriString = saved.uriString,
                    sizeBytes = saved.bytesWritten,
                    timestampMillis = System.currentTimeMillis(),
                    sourceUrl = editor.sourceUrl,
                    thumbnailUrl = remoteThumb,
                    isAudio = false,
                    isPhoto = false,
                    localThumbPath = localThumb,
                    platform = UrlUtils.detectPlatform(editor.sourceUrl),
                    fileExists = true,
                    author = editor.author
                )
                val updatedHistory = settingsStore.appendHistory(record)
                _uiState.update {
                    it.copy(
                        isConvertingCarouselVideo = false,
                        slideshowEditor = null,
                        history = updatedHistory,
                        hasUnseenHistory = it.selectedTab != AppTab.HISTORY,
                        playingRecord = record,
                        statusMessage = "Video exportado: ${saved.fileName} (${UrlUtils.formatBytes(saved.bytesWritten)})"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isConvertingCarouselVideo = false,
                        errorMessage = err.message ?: "No se pudo exportar el video editado."
                    )
                }
            }
            refreshCacheSize()
        }
    }

    private suspend fun resolveEditorAudioFile(
        app: Application,
        editor: SlideshowEditorState,
        tempDir: File,
        http: OkHttpClient,
        userCookies: File?
    ): File? {
        // 1. Custom audio selected by the user
        editor.customAudioUri?.takeIf { it.isNotBlank() }?.let { uriStr ->
            val outAudio = File(tempDir, "custom_audio.m4a")
            runCatching {
                app.contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
                    FileOutputStream(outAudio).use { out -> input.copyTo(out) }
                }
            }
            if (outAudio.exists() && outAudio.length() > 0L) return outAudio
        }

        // 2. Original direct audio URL from CarouselExtractor
        editor.originalAudioUrl
            ?.takeIf { UrlUtils.isSecureDirectDownloadUrl(it) }
            ?.let { audioUrl ->
                val outAudio = File(tempDir, "original_audio.mp3")
                runCatching {
                    http.newCall(Request.Builder().url(audioUrl).get().build()).execute().use { resp ->
                        if (resp.isSuccessful) {
                            FileOutputStream(outAudio).use { out -> resp.body?.byteStream()?.copyTo(out) }
                        }
                    }
                }
                if (outAudio.exists() && outAudio.length() > 0L) return outAudio
            }

        // 3. Extract original audio track via yt-dlp on converted /video/ URL
        if (editor.canExtractYtDlpAudio) {
            return LocalYtDlpEngine.extractAudioToTempFile(
                context = app,
                sourceUrl = editor.sourceUrl,
                outDir = tempDir,
                userCookiesFile = userCookies
            )
        }
        return null
    }

    fun convertCarouselToVideoMp4() {
        val state = _uiState.value
        val carousel = state.carousel ?: return
        val selectedSlides = carousel.slides.filter { it.selected }
        if (selectedSlides.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Selecciona al menos una foto para crear el video.") }
            return
        }

        val baseName = UrlUtils.sanitizeFileName(state.customFileName.trim().ifBlank { carousel.title })
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isConvertingCarouselVideo = true,
                    errorMessage = null,
                    statusMessage = "Creando video MP4 desde el carrusel (FFmpeg)..."
                )
            }

            val tempDir = File(getApplication<Application>().cacheDir, "clipsaver_dl/slide_vid_${System.currentTimeMillis()}")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    tempDir.mkdirs()
                    val http = OkHttpClient.Builder()
                        .connectTimeout(15, TimeUnit.SECONDS)
                        .readTimeout(30, TimeUnit.SECONDS)
                        .build()

                    val imageFiles = selectedSlides.mapIndexed { idx, slide ->
                        if (!UrlUtils.isSecureDirectDownloadUrl(slide.imageUrl)) {
                            throw IllegalArgumentException("URL de imagen no segura.")
                        }
                        val outFile = File(tempDir, "img_${String.format(Locale.US, "%02d", idx)}.jpg")
                        http.newCall(Request.Builder().url(slide.imageUrl).get().build()).execute().use { resp ->
                            if (!resp.isSuccessful) throw IllegalStateException("Error descargando foto ${idx + 1}.")
                            FileOutputStream(outFile).use { out -> resp.body?.byteStream()?.copyTo(out) }
                        }
                        outFile
                    }

                    val audioFile = carousel.audioUrl
                        ?.takeIf { UrlUtils.isSecureDirectDownloadUrl(it) }
                        ?.let { audioUrl ->
                            val outAudio = File(tempDir, "audio.mp3")
                            runCatching {
                                http.newCall(Request.Builder().url(audioUrl).get().build()).execute().use { resp ->
                                    if (resp.isSuccessful) {
                                        FileOutputStream(outAudio).use { out -> resp.body?.byteStream()?.copyTo(out) }
                                    }
                                }
                            }
                            outAudio.takeIf { it.exists() && it.length() > 0L }
                        }

                    LocalYtDlpEngine.createCarouselVideoMp4(
                        context = getApplication(),
                        imageFiles = imageFiles,
                        audioFile = audioFile,
                        outputBaseName = baseName,
                        customFolderUri = state.customFolderUri,
                        repository = repository
                    ).getOrThrow()
                }.also {
                    runCatching { tempDir.deleteRecursively() }
                }
            }

            result.onSuccess { saved ->
                val recordId = UUID.randomUUID().toString()
                val firstThumb = selectedSlides.firstOrNull()?.imageUrl
                val localThumb = LocalThumbCache.cacheThumbnailLocally(getApplication(), recordId, firstThumb)
                val record = DownloadRecord(
                    id = recordId,
                    title = "$baseName (Carrusel MP4)",
                    resolution = "1080p MP4",
                    fileName = saved.fileName,
                    uriString = saved.uriString,
                    sizeBytes = saved.bytesWritten,
                    timestampMillis = System.currentTimeMillis(),
                    sourceUrl = carousel.sourceUrl,
                    thumbnailUrl = firstThumb,
                    isAudio = false,
                    isPhoto = false,
                    localThumbPath = localThumb,
                    platform = UrlUtils.detectPlatform(carousel.sourceUrl),
                    fileExists = true,
                    author = carousel.author
                )
                val updatedHistory = settingsStore.appendHistory(record)
                _uiState.update {
                    it.copy(
                        isConvertingCarouselVideo = false,
                        history = updatedHistory,
                        hasUnseenHistory = it.selectedTab != AppTab.HISTORY,
                        statusMessage = "Video MP4 creado: ${saved.fileName} (${UrlUtils.formatBytes(saved.bytesWritten)})"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isConvertingCarouselVideo = false,
                        errorMessage = err.message ?: "No se pudo convertir el carrusel a video."
                    )
                }
            }
            refreshCacheSize()
        }
    }

    fun downloadCarouselAudio() {
        val state = _uiState.value
        val carousel = state.carousel ?: return
        val baseTitle = state.customFileName.trim().ifBlank { carousel.title }

        val directAudioUrl = carousel.audioUrl
        if (!directAudioUrl.isNullOrBlank() && UrlUtils.isSecureDirectDownloadUrl(directAudioUrl)) {
            val spec = DownloadRequestSpec(
                id = UUID.randomUUID().toString(),
                engineMode = EngineMode.REMOTE_SERVER,
                sourceUrl = directAudioUrl,
                downloadUrl = directAudioUrl,
                formatId = "direct",
                title = baseTitle,
                resolution = "Audio carrusel",
                displayFileName = "${UrlUtils.sanitizeFileName(baseTitle)}.mp3",
                isAudio = true,
                embedMetadata = false,
                includeSubtitles = false,
                thumbnailUrl = carousel.slides.firstOrNull()?.imageUrl,
                apiKey = "",
                backendUrl = "",
                customFolderUri = state.customFolderUri
            )
            DownloadForegroundService.enqueue(getApplication(), spec)
            _uiState.update { it.copy(statusMessage = "Audio del carrusel añadido a la cola.") }
            return
        }

        val convertedVideoUrl = UrlUtils.convertTikTokPhotoToVideoUrl(carousel.sourceUrl)
        if (carousel.canTryYtDlpAudio && convertedVideoUrl != null) {
            val downloadUrl = if (state.engineMode == EngineMode.REMOTE_SERVER) {
                runCatching {
                    repository.buildBackendDownloadUrl(state.backendUrl, convertedVideoUrl, "audio_only")
                }.getOrDefault("")
            } else ""
            val spec = DownloadRequestSpec(
                id = UUID.randomUUID().toString(),
                engineMode = state.engineMode,
                sourceUrl = convertedVideoUrl,
                downloadUrl = downloadUrl,
                formatId = "audio_only",
                title = baseTitle,
                resolution = "Solo audio MP3",
                displayFileName = "${UrlUtils.sanitizeFileName(baseTitle)}.mp3",
                isAudio = true,
                embedMetadata = state.embedMetadata,
                includeSubtitles = false,
                thumbnailUrl = carousel.slides.firstOrNull()?.imageUrl,
                apiKey = state.apiKey,
                backendUrl = state.backendUrl,
                customFolderUri = state.customFolderUri
            )
            DownloadForegroundService.enqueue(getApplication(), spec)
            _uiState.update { it.copy(statusMessage = "Intentando extraer audio del carrusel en la cola.") }
        }
    }

    private fun analyzeVideo(videoUrl: String) {
        val state = _uiState.value
        val userCookies = if (settingsStore.hasUserCookies()) settingsStore.getUserCookiesFile() else null

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingMetadata = true,
                    metadata = null,
                    carousel = null,
                    carouselSaveProgress = null,
                    failedCarouselSlideIndices = emptySet(),
                    trimStart = "",
                    trimEnd = "",
                    errorMessage = null,
                    statusMessage = if (state.engineMode == EngineMode.LOCAL_DEVICE) {
                        "Analizando en el dispositivo (yt-dlp local)..."
                    } else {
                        "Analizando enlace en tu servidor..."
                    }
                )
            }

            val expandedForCheck = if (videoUrl.contains("vt.tiktok.com", ignoreCase = true) ||
                videoUrl.contains("vm.tiktok.com", ignoreCase = true)
            ) {
                CarouselExtractor.resolveShortTikTokUrl(videoUrl)
            } else videoUrl

            if (UrlUtils.isTikTokPhotoUrl(expandedForCheck)) {
                val carouselAttempt = CarouselExtractor.extractCarousel(expandedForCheck).getOrNull()
                if (carouselAttempt != null && carouselAttempt.slides.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            isLoadingMetadata = false,
                            carousel = carouselAttempt,
                            metadata = null,
                            customFileName = formattedName(carouselAttempt.title, carouselAttempt.author),
                            isDuplicateSource = checkIsDuplicate(expandedForCheck),
                            statusMessage = "Carrusel detectado: ${carouselAttempt.slides.size} foto(s) listas para guardar.",
                            errorMessage = null
                        )
                    }
                    return@launch
                }
            }

            val result = when (state.engineMode) {
                EngineMode.LOCAL_DEVICE -> LocalYtDlpEngine.resolveVideo(getApplication(), expandedForCheck, userCookies)
                EngineMode.REMOTE_SERVER -> repository.resolveVideo(state.backendUrl, expandedForCheck, state.apiKey)
            }

            result.onSuccess { meta ->
                _uiState.update {
                    it.copy(
                        isLoadingMetadata = false,
                        metadata = meta,
                        customFileName = formattedName(meta.title, meta.author),
                        selectedFormatId = meta.formats.firstOrNull()?.id ?: "best",
                        isDuplicateSource = checkIsDuplicate(meta.sourceUrl),
                        statusMessage = "Listo. Elige formato o solo audio y pulsa Descargar.",
                        errorMessage = null,
                        backendStatus = if (state.engineMode == EngineMode.REMOTE_SERVER) {
                            BackendConnectionStatus.Connected("Servidor conectado")
                        } else it.backendStatus
                    )
                }
            }.onFailure { error ->
                val readable = if (state.engineMode == EngineMode.REMOTE_SERVER) {
                    formatNetworkError(error, state.backendUrl)
                } else {
                    LocalYtDlpEngine.formatReadableError(error)
                }
                _uiState.update {
                    it.copy(
                        isLoadingMetadata = false,
                        metadata = null,
                        statusMessage = null,
                        errorMessage = readable
                    )
                }
            }
        }
    }

    fun enqueueSelectedDownload() {
        val state = _uiState.value
        val metadata = state.metadata ?: return
        val selectedFormat = metadata.formats.find { it.id == state.selectedFormatId }
            ?: metadata.formats.firstOrNull()

        val downloadUrl = if (state.engineMode == EngineMode.REMOTE_SERVER) {
            try {
                repository.buildBackendDownloadUrl(state.backendUrl, metadata.sourceUrl, selectedFormat?.id)
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(errorMessage = e.message) }
                return
            }
        } else ""

        val isAudio = selectedFormat?.isAudio == true
        val ext = selectedFormat?.ext?.ifBlank { if (isAudio) "mp3" else "mp4" }
            ?: if (isAudio) "mp3" else "mp4"
        val cleanTitle = state.customFileName.trim().ifBlank { metadata.title }
        val fileName = "${UrlUtils.sanitizeFileName(cleanTitle)}.$ext"

        val spec = DownloadRequestSpec(
            id = UUID.randomUUID().toString(),
            engineMode = state.engineMode,
            sourceUrl = metadata.sourceUrl,
            downloadUrl = downloadUrl,
            formatId = selectedFormat?.id ?: "best",
            title = cleanTitle,
            resolution = selectedFormat?.resolution ?: if (isAudio) "Solo audio" else "Auto",
            displayFileName = fileName,
            isAudio = isAudio,
            embedMetadata = state.embedMetadata,
            includeSubtitles = state.includeSubtitles,
            thumbnailUrl = metadata.thumbnailUrl,
            apiKey = state.apiKey,
            backendUrl = state.backendUrl,
            customFolderUri = state.customFolderUri,
            trimStart = state.trimStart,
            trimEnd = state.trimEnd,
            subtitleLang = state.subtitleLanguage.code,
            separateSrt = state.separateSrt
        )
        DownloadForegroundService.enqueue(getApplication(), spec)
        _uiState.update { it.copy(statusMessage = "Añadido a la cola: $cleanTitle") }
    }

    private fun enqueueDirectDownload(directUrl: String) {
        if (!UrlUtils.isSecureDirectDownloadUrl(directUrl)) {
            _uiState.update {
                it.copy(errorMessage = "Por seguridad, solo se permiten enlaces directos por HTTPS.")
            }
            return
        }
        val state = _uiState.value
        val baseTitle = UrlUtils.extractFileNameFromUrl(directUrl)
        val rawExt = directUrl.substringBefore('?').substringAfterLast('.', "mp4").lowercase()
        val isAudio = UrlUtils.isAudioExtension(rawExt)
        val ext = when {
            rawExt in setOf("mp4", "mov", "webm", "mkv", "m4v", "mp3", "m4a", "ogg", "wav", "opus") -> rawExt
            isAudio -> "m4a"
            else -> "mp4"
        }

        val spec = DownloadRequestSpec(
            id = UUID.randomUUID().toString(),
            engineMode = EngineMode.REMOTE_SERVER,
            sourceUrl = directUrl,
            downloadUrl = directUrl,
            formatId = "direct",
            title = baseTitle,
            resolution = if (isAudio) "Audio directo" else "Directo",
            displayFileName = "$baseTitle.$ext",
            isAudio = isAudio,
            embedMetadata = false,
            includeSubtitles = false,
            thumbnailUrl = null,
            apiKey = "",
            backendUrl = "",
            customFolderUri = state.customFolderUri
        )
        DownloadForegroundService.enqueue(getApplication(), spec)
        _uiState.update { it.copy(statusMessage = "Añadido a la cola: $baseTitle") }
    }

    fun saveThumbnail() {
        val meta = _uiState.value.metadata ?: return
        val thumbUrl = meta.thumbnailUrl ?: return
        val baseTitle = _uiState.value.customFileName.ifBlank { meta.title }
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingThumbnail = true, errorMessage = null) }
            repository.downloadThumbnailToGallery(getApplication(), thumbUrl, baseTitle)
                .onSuccess { saved ->
                    _uiState.update {
                        it.copy(
                            isSavingThumbnail = false,
                            statusMessage = "Portada guardada en Pictures/ClipSaver: ${saved.fileName}"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isSavingThumbnail = false,
                            errorMessage = err.message ?: "No se pudo guardar la portada."
                        )
                    }
                }
        }
    }

    fun importCookiesFromUri(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        settingsStore.importUserCookies(stream)
                    } ?: false
                }.getOrDefault(false)
            }
            _uiState.update {
                it.copy(
                    hasUserCookies = ok || settingsStore.hasUserCookies(),
                    statusMessage = if (ok) "cookies.txt importado correctamente." else null,
                    errorMessage = if (!ok) "No se pudo leer el archivo cookies.txt." else null
                )
            }
        }
    }

    fun clearUserCookies() {
        settingsStore.clearUserCookies()
        _uiState.update {
            it.copy(hasUserCookies = false, statusMessage = "Cookies eliminadas.")
        }
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            val size = CacheManager.calculateCacheBytes(getApplication())
            _uiState.update { it.copy(cacheSizeBytes = size) }
        }
    }

    fun clearTempCache() {
        viewModelScope.launch {
            val freed = CacheManager.clearTempCache(getApplication())
            val remaining = CacheManager.calculateCacheBytes(getApplication())
            _uiState.update {
                it.copy(
                    cacheSizeBytes = remaining,
                    statusMessage = "Caché liberada: ${UrlUtils.formatBytes(freed)}"
                )
            }
        }
    }

    fun openAppUpdateDialog() {
        val current = _uiState.value.appUpdate
        _uiState.update { it.copy(appUpdate = it.appUpdate.copy(showDialog = true)) }
        if (current.info == null && current.phase != AppUpdateInstallPhase.CHECKING && current.phase != AppUpdateInstallPhase.DOWNLOADING) {
            checkForAppUpdate(silent = false)
        }
    }

    fun closeAppUpdateDialog() {
        _uiState.update { it.copy(appUpdate = it.appUpdate.copy(showDialog = false)) }
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        if (_uiState.value.appUpdate.phase == AppUpdateInstallPhase.DOWNLOADING) return
        viewModelScope.launch {
            if (!silent) {
                _uiState.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            phase = AppUpdateInstallPhase.CHECKING,
                            statusMessage = "Buscando actualizaciones en GitHub...",
                            errorMessage = null
                        )
                    )
                }
            }
            AppUpdater.checkForAppUpdate(getApplication())
                .onSuccess { info ->
                    _uiState.update { state ->
                        val msg = if (info.hasUpdate) {
                            "Nueva versión disponible: v${info.latestVersion}"
                        } else {
                            "Tienes la última versión (v${info.currentVersion})."
                        }
                        state.copy(
                            appUpdate = state.appUpdate.copy(
                                installedVersion = info.currentVersion,
                                phase = AppUpdateInstallPhase.IDLE,
                                info = info,
                                statusMessage = if (silent && !info.hasUpdate) null else msg,
                                errorMessage = null
                            )
                        )
                    }
                }
                .onFailure { err ->
                    if (!silent) {
                        _uiState.update { state ->
                            state.copy(
                                appUpdate = state.appUpdate.copy(
                                    phase = AppUpdateInstallPhase.ERROR,
                                    statusMessage = null,
                                    errorMessage = err.message ?: "No se pudo verificar actualizaciones."
                                )
                            )
                        }
                    }
                }
        }
    }

    fun startAppUpdateDownloadAndInstall() {
        val info = _uiState.value.appUpdate.info ?: return
        if (!info.hasUpdate || info.apkUrl.isBlank()) return

        appUpdateJob?.cancel()
        appUpdateJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    appUpdate = state.appUpdate.copy(
                        phase = AppUpdateInstallPhase.DOWNLOADING,
                        downloadPercent = 0,
                        downloadedBytes = 0L,
                        totalBytes = info.apkSizeBytes.takeIf { it > 0L } ?: -1L,
                        statusMessage = "Descargando ${info.apkName}...",
                        errorMessage = null
                    )
                )
            }
            val app = getApplication<Application>()
            val downloadResult = AppUpdater.downloadUpdateApk(
                context = app,
                url = info.apkUrl,
                fileName = info.apkName,
                onProgress = { pct, downloaded, total ->
                    _uiState.update { state ->
                        state.copy(
                            appUpdate = state.appUpdate.copy(
                                downloadPercent = pct,
                                downloadedBytes = downloaded,
                                totalBytes = total
                            )
                        )
                    }
                }
            )

            downloadResult.onSuccess { apkFile ->
                if (!AppUpdater.canRequestPackageInstalls(app)) {
                    _uiState.update { state ->
                        state.copy(
                            appUpdate = state.appUpdate.copy(
                                phase = AppUpdateInstallPhase.NEEDS_PERMISSION,
                                cachedApkFileName = apkFile.name,
                                downloadPercent = 100,
                                statusMessage = "Descarga completa. Activa \"Instalar apps desconocidas\" para continuar.",
                                errorMessage = null
                            )
                        )
                    }
                    return@onSuccess
                }
                _uiState.update { state ->
                    state.copy(
                        appUpdate = state.appUpdate.copy(
                            phase = AppUpdateInstallPhase.INSTALLING,
                            cachedApkFileName = apkFile.name,
                            downloadPercent = 100,
                            statusMessage = "Abriendo instalador de Android...",
                            errorMessage = null
                        )
                    )
                }
                AppUpdater.installApk(app, apkFile)
                    .onFailure { err ->
                        _uiState.update { state ->
                            state.copy(
                                appUpdate = state.appUpdate.copy(
                                    phase = AppUpdateInstallPhase.ERROR,
                                    statusMessage = null,
                                    errorMessage = err.message ?: "No se pudo abrir el instalador."
                                )
                            )
                        }
                    }
            }.onFailure { err ->
                if (err is CancellationException) {
                    _uiState.update { state ->
                        state.copy(
                            appUpdate = state.appUpdate.copy(
                                phase = AppUpdateInstallPhase.IDLE,
                                downloadPercent = null,
                                statusMessage = "Descarga de actualización cancelada.",
                                errorMessage = null
                            )
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            appUpdate = state.appUpdate.copy(
                                phase = AppUpdateInstallPhase.ERROR,
                                downloadPercent = null,
                                statusMessage = null,
                                errorMessage = err.message ?: "Error al descargar la actualización."
                            )
                        )
                    }
                }
            }
        }
    }

    fun cancelAppUpdateDownload() {
        appUpdateJob?.cancel()
        appUpdateJob = null
        _uiState.update { state ->
            state.copy(
                appUpdate = state.appUpdate.copy(
                    phase = AppUpdateInstallPhase.IDLE,
                    downloadPercent = null,
                    statusMessage = "Descarga cancelada.",
                    errorMessage = null
                )
            )
        }
    }

    fun openInstallPermissionSettings() {
        AppUpdater.openInstallPermissionSettings(getApplication())
            .onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        appUpdate = state.appUpdate.copy(
                            errorMessage = err.message ?: "No se pudieron abrir los ajustes de instalación."
                        )
                    )
                }
            }
    }

    fun installCachedAppUpdate() {
        val app = getApplication<Application>()
        val fileName = _uiState.value.appUpdate.cachedApkFileName ?: return
        val apkFile = File(AppUpdater.getCacheDir(app), AppUpdater.sanitizeApkFileName(fileName))
        if (!AppUpdater.canRequestPackageInstalls(app)) {
            _uiState.update { state ->
                state.copy(
                    appUpdate = state.appUpdate.copy(
                        phase = AppUpdateInstallPhase.NEEDS_PERMISSION,
                        statusMessage = "Activa \"Instalar apps desconocidas\" para Clip Saver y regresa."
                    )
                )
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                appUpdate = state.appUpdate.copy(
                    phase = AppUpdateInstallPhase.INSTALLING,
                    statusMessage = "Abriendo instalador de Android...",
                    errorMessage = null
                )
            )
        }
        AppUpdater.installApk(app, apkFile)
            .onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        appUpdate = state.appUpdate.copy(
                            phase = AppUpdateInstallPhase.ERROR,
                            statusMessage = null,
                            errorMessage = err.message ?: "No se pudo abrir el instalador."
                        )
                    )
                }
            }
    }

    fun saveCachedAppUpdateToDownloads() {
        val fileName = _uiState.value.appUpdate.cachedApkFileName ?: return
        viewModelScope.launch {
            AppUpdater.saveCachedApkToDownloads(getApplication(), fileName)
                .onSuccess { path ->
                    _uiState.update { state ->
                        state.copy(
                            appUpdate = state.appUpdate.copy(
                                statusMessage = "APK guardado en $path. Ábrelo desde Archivos para instalar."
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            appUpdate = state.appUpdate.copy(
                                errorMessage = err.message ?: "No se pudo guardar el APK en Descargas."
                            )
                        )
                    }
                }
        }
    }

    fun onAppResumedForUpdate() {
        val upd = _uiState.value.appUpdate
        if (upd.phase == AppUpdateInstallPhase.NEEDS_PERMISSION &&
            upd.cachedApkFileName != null &&
            AppUpdater.canRequestPackageInstalls(getApplication())
        ) {
            installCachedAppUpdate()
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdate = true, updateCheckMessage = null) }
            UpdateChecker.checkLatestYtDlp(_uiState.value.ytDlpVersion)
                .onSuccess { msg ->
                    _uiState.update { it.copy(isCheckingUpdate = false, updateCheckMessage = msg) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateCheckMessage = err.message ?: "No se pudo comprobar actualizaciones."
                        )
                    }
                }
        }
    }

    fun retryQueueItem(id: String) {
        val existing = _uiState.value.queue.find { it.spec.id == id } ?: return
        val retrySpec = existing.spec.copy(id = UUID.randomUUID().toString())
        DownloadCoordinator.removeItem(id)
        DownloadForegroundService.enqueue(getApplication(), retrySpec)
    }

    fun cancelQueueItem(id: String) {
        DownloadForegroundService.cancelItem(getApplication(), id)
    }

    fun removeQueueItem(id: String) {
        DownloadCoordinator.removeItem(id)
    }

    fun clearFinishedQueue() {
        DownloadCoordinator.clearFinished()
    }

    fun updateLocalYtDlp() {
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingYtDlp = true, errorMessage = null) }
            LocalYtDlpEngine.updateEngine(getApplication())
                .onSuccess { msg ->
                    val newVer = LocalYtDlpEngine.getVersion(getApplication())
                    _uiState.update {
                        it.copy(
                            isUpdatingYtDlp = false,
                            ytDlpVersion = newVer,
                            updateCheckMessage = msg,
                            statusMessage = msg
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isUpdatingYtDlp = false,
                            errorMessage = err.message ?: "No se pudo actualizar yt-dlp."
                        )
                    }
                }
        }
    }

    fun openSettings() {
        refreshCacheSize()
        _uiState.update { it.copy(showSettingsDialog = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(showSettingsDialog = false) }
    }

    fun setEngineMode(mode: EngineMode) {
        settingsStore.saveEngineMode(mode)
        _uiState.update { it.copy(engineMode = mode, metadata = null, carousel = null) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        settingsStore.saveThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        settingsStore.saveUseDynamicColor(enabled)
        _uiState.update { it.copy(useDynamicColor = enabled) }
    }

    fun setCustomFolderUri(uriString: String?) {
        settingsStore.saveCustomFolderUri(uriString)
        _uiState.update { it.copy(customFolderUri = uriString) }
    }

    fun clearApiKey() {
        settingsStore.clearApiKey()
        _uiState.update { it.copy(apiKey = "") }
    }

    fun saveBackendSettings(rawUrl: String, rawApiKey: String) {
        val normalized = UrlUtils.normalizeBaseUrl(rawUrl)
        if (!UrlUtils.isValidHttpUrl(normalized)) {
            _uiState.update {
                it.copy(
                    backendStatus = BackendConnectionStatus.Error(
                        "URL inválida. Ejemplo: https://tu-servidor.com"
                    )
                )
            }
            return
        }
        if (!UrlUtils.isSecureBackendUrl(normalized)) {
            _uiState.update {
                it.copy(
                    backendStatus = BackendConnectionStatus.Error(
                        "Por seguridad, Clip Saver exige HTTPS para servidores remotos (HTTP solo en localhost)."
                    )
                )
            }
            return
        }

        val cleanKey = rawApiKey.trim()
        settingsStore.saveBackendUrl(normalized, markConfigured = true)
        settingsStore.saveApiKey(cleanKey)
        _uiState.update {
            it.copy(
                backendUrl = normalized,
                apiKey = cleanKey,
                hasConfiguredBackend = true,
                backendStatus = BackendConnectionStatus.Unknown,
                showSettingsDialog = false
            )
        }
    }

    fun testBackendConnection(rawUrl: String, rawApiKey: String) {
        val normalized = UrlUtils.normalizeBaseUrl(rawUrl)
        val cleanKey = rawApiKey.trim()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    backendUrl = normalized,
                    apiKey = cleanKey,
                    backendStatus = BackendConnectionStatus.Checking
                )
            }
            repository.checkBackendHealth(normalized, cleanKey)
                .onSuccess { message ->
                    settingsStore.saveBackendUrl(normalized, markConfigured = true)
                    settingsStore.saveApiKey(cleanKey)
                    _uiState.update {
                        it.copy(
                            hasConfiguredBackend = true,
                            backendStatus = BackendConnectionStatus.Connected(message)
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            backendStatus = BackendConnectionStatus.Error(
                                formatNetworkError(error, normalized)
                            )
                        )
                    }
                }
        }
    }

    fun discoverServerOnLan(onFound: (String) -> Unit) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isDiscoveringLan = true, backendStatus = BackendConnectionStatus.Checking)
            }
            LanDiscovery.discoverServer()
                .onSuccess { server ->
                    _uiState.update {
                        it.copy(
                            isDiscoveringLan = false,
                            backendUrl = server.url,
                            backendStatus = BackendConnectionStatus.Connected(
                                buildString {
                                    append("Encontrado en Wi-Fi: ${server.url}")
                                    if (server.authRequired) append(" (requiere API Key)")
                                }
                            )
                        )
                    }
                    settingsStore.saveBackendUrl(server.url, markConfigured = true)
                    _uiState.update { it.copy(hasConfiguredBackend = true) }
                    onFound(server.url)
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            isDiscoveringLan = false,
                            backendStatus = BackendConnectionStatus.Error(
                                "No se encontró ningún servidor en tu Wi-Fi."
                            )
                        )
                    }
                }
        }
    }

    fun onHistorySearchChanged(query: String) {
        _uiState.update { it.copy(historySearchQuery = query) }
    }

    fun onHistoryFilterChanged(filter: HistoryFilter) {
        _uiState.update { it.copy(historyFilter = filter) }
    }

    fun onHistoryPlatformFilterChanged(filter: PlatformFilter) {
        _uiState.update { it.copy(historyPlatformFilter = filter) }
    }

    fun toggleHistorySelection(id: String) {
        _uiState.update { state ->
            val next = if (id in state.selectedHistoryIds) {
                state.selectedHistoryIds - id
            } else {
                state.selectedHistoryIds + id
            }
            state.copy(selectedHistoryIds = next)
        }
    }

    fun clearHistorySelection() {
        _uiState.update { it.copy(selectedHistoryIds = emptySet()) }
    }

    fun deleteSelectedHistory(deleteFiles: Boolean) {
        val ids = _uiState.value.selectedHistoryIds
        if (ids.isEmpty()) return
        val targets = _uiState.value.history.filter { it.id in ids }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                targets.forEach { target ->
                    if (deleteFiles) {
                        val uris = if (target.slideUriStrings.isNotEmpty()) target.slideUriStrings else listOf(target.uriString)
                        uris.forEach { repository.deleteSavedFile(app, it) }
                    }
                    LocalThumbCache.deleteThumbnail(target.localThumbPath)
                }
            }
            val updated = _uiState.value.history.filterNot { it.id in ids }
            settingsStore.saveHistory(updated)
            _uiState.update {
                it.copy(
                    history = updated,
                    selectedHistoryIds = emptySet(),
                    isDuplicateSource = checkIsDuplicate(it.urlInput, updated)
                )
            }
        }
    }

    fun openPlayer(record: DownloadRecord) {
        if (record.isPhoto) {
            val uris = if (record.slideUriStrings.isNotEmpty()) record.slideUriStrings else listOf(record.uriString)
            openPhotoViewer(uris, 0, record.title)
        } else {
            _uiState.update { it.copy(playingRecord = record) }
        }
    }

    fun closePlayer() {
        _uiState.update { it.copy(playingRecord = null) }
    }

    fun openPhotoViewer(uris: List<String>, initialIndex: Int, title: String) {
        if (uris.isEmpty()) return
        _uiState.update {
            it.copy(
                viewingPhotoUris = uris,
                viewingPhotoInitialIndex = initialIndex.coerceIn(0, uris.lastIndex),
                viewingPhotoTitle = title
            )
        }
    }

    fun closePhotoViewer() {
        _uiState.update { it.copy(viewingPhotoUris = null) }
    }

    fun refreshHistoryAvailability() {
        val currentHistory = settingsStore.loadHistory()
        if (currentHistory.isEmpty()) {
            _uiState.update { it.copy(history = emptyList()) }
            return
        }
        viewModelScope.launch {
            val checked = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                currentHistory.map { record ->
                    record.copy(fileExists = repository.checkFileExists(app, record.uriString))
                }
            }
            _uiState.update {
                it.copy(
                    history = checked,
                    isDuplicateSource = checkIsDuplicate(it.urlInput, checked)
                )
            }
        }
    }

    fun deleteHistoryItem(id: String, deleteFromGallery: Boolean) {
        val target = _uiState.value.history.find { it.id == id }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (target != null) {
                    if (deleteFromGallery) {
                        val uris = if (target.slideUriStrings.isNotEmpty()) target.slideUriStrings else listOf(target.uriString)
                        uris.forEach { repository.deleteSavedFile(getApplication(), it) }
                    }
                    LocalThumbCache.deleteThumbnail(target.localThumbPath)
                }
            }
            val updated = _uiState.value.history.filterNot { it.id == id }
            settingsStore.saveHistory(updated)
            _uiState.update {
                it.copy(
                    history = updated,
                    selectedHistoryIds = it.selectedHistoryIds - id,
                    isDuplicateSource = checkIsDuplicate(it.urlInput, updated)
                )
            }
        }
    }

    fun clearHistory() {
        LocalThumbCache.clearAll(getApplication())
        settingsStore.saveHistory(emptyList())
        _uiState.update {
            it.copy(history = emptyList(), selectedHistoryIds = emptySet(), isDuplicateSource = false)
        }
    }

    private fun checkIsDuplicate(
        url: String,
        history: List<DownloadRecord> = _uiState.value.history
    ): Boolean {
        val target = UrlUtils.normalizeUrlForComparison(url)
        if (target.isBlank()) return false
        return history.any { UrlUtils.normalizeUrlForComparison(it.sourceUrl) == target }
    }

    private fun formatNetworkError(error: Throwable, backendUrl: String): String {
        return when (error) {
            is ConnectException, is UnknownHostException ->
                "No se pudo conectar con tu servidor ($backendUrl). Puedes cambiar al motor local en Ajustes."
            is SocketTimeoutException ->
                "Tiempo de espera agotado al conectar con $backendUrl."
            else -> error.message ?: "Ocurrió un error inesperado."
        }
    }
}
