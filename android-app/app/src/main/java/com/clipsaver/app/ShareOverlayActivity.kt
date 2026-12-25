package com.clipsaver.app

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clipsaver.app.data.CarouselExtractor
import com.clipsaver.app.data.LocalThumbCache
import com.clipsaver.app.data.LocalYtDlpEngine
import com.clipsaver.app.data.SettingsStore
import com.clipsaver.app.data.VideoRepository
import com.clipsaver.app.model.CarouselMetadata
import com.clipsaver.app.model.DownloadRecord
import com.clipsaver.app.model.DownloadRequestSpec
import com.clipsaver.app.model.EngineMode
import com.clipsaver.app.model.VideoMetadata
import com.clipsaver.app.service.DownloadForegroundService
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.ui.components.CompactFileNameField
import com.clipsaver.app.ui.components.CrimsonGradientButton
import com.clipsaver.app.ui.components.FormatSelectorPill
import com.clipsaver.app.ui.components.formatAuthorHandle
import com.clipsaver.app.ui.theme.ClipSaverTheme
import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

class ShareOverlayActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rawShared = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        } else ""
        val extractedUrl = UrlUtils.extractFirstUrl(rawShared)
        if (extractedUrl == null) {
            Toast.makeText(this, "No se encontró un enlace válido para Clip Saver.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val settingsStore = SettingsStore(this)
        val repository = VideoRepository()
        val engineMode = settingsStore.loadEngineMode()
        val themeMode = settingsStore.loadThemeMode()
        val useDynamicColor = settingsStore.loadUseDynamicColor()
        val backendUrl = settingsStore.loadBackendUrl()
        val apiKey = settingsStore.loadApiKey()
        val customFolderUri = settingsStore.loadCustomFolderUri()
        val userCookies = if (settingsStore.hasUserCookies()) settingsStore.getUserCookiesFile() else null
        val isDuplicate = settingsStore.loadHistory().any {
            UrlUtils.normalizeUrlForComparison(it.sourceUrl) == UrlUtils.normalizeUrlForComparison(extractedUrl)
        }

        setContent {
            ClipSaverTheme(themeMode = themeMode, useDynamicColor = useDynamicColor) {
                val scope = rememberCoroutineScope()
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                var isLoading by remember { mutableStateOf(!UrlUtils.isDirectVideoUrl(extractedUrl)) }
                var isSavingCarousel by remember { mutableStateOf(false) }
                var metadata by remember { mutableStateOf<VideoMetadata?>(null) }
                var carousel by remember { mutableStateOf<CarouselMetadata?>(null) }
                var selectedFormatId by remember { mutableStateOf("best") }
                var customFileName by remember { mutableStateOf(UrlUtils.extractFileNameFromUrl(extractedUrl)) }
                var errorMessage by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(extractedUrl) {
                    if (UrlUtils.isDirectVideoUrl(extractedUrl)) {
                        isLoading = false
                        return@LaunchedEffect
                    }
                    if (UrlUtils.isDirectImageUrl(extractedUrl)) {
                        CarouselExtractor.extractCarousel(extractedUrl).onSuccess {
                            carousel = it
                            customFileName = UrlUtils.sanitizeFileName(it.title)
                        }.onFailure { errorMessage = it.message }
                        isLoading = false
                        return@LaunchedEffect
                    }

                    val expanded = if (extractedUrl.contains("vt.tiktok.com", ignoreCase = true) ||
                        extractedUrl.contains("vm.tiktok.com", ignoreCase = true)
                    ) CarouselExtractor.resolveShortTikTokUrl(extractedUrl) else extractedUrl

                    if (UrlUtils.isTikTokPhotoUrl(expanded)) {
                        val c = CarouselExtractor.extractCarousel(expanded).getOrNull()
                        if (c != null && c.slides.isNotEmpty()) {
                            carousel = c
                            customFileName = UrlUtils.sanitizeFileName(c.title)
                            isLoading = false
                            return@LaunchedEffect
                        }
                    }

                    val result = when (engineMode) {
                        EngineMode.LOCAL_DEVICE -> LocalYtDlpEngine.resolveVideo(this@ShareOverlayActivity, expanded, userCookies)
                        EngineMode.REMOTE_SERVER -> repository.resolveVideo(backendUrl, expanded, apiKey)
                    }
                    result.onSuccess { meta ->
                        metadata = meta
                        selectedFormatId = meta.formats.firstOrNull()?.id ?: "best"
                        customFileName = UrlUtils.sanitizeFileName(meta.title)
                        isLoading = false
                    }.onFailure { err ->
                        errorMessage = if (engineMode == EngineMode.LOCAL_DEVICE) LocalYtDlpEngine.formatReadableError(err) else err.message ?: "No se pudo analizar el enlace."
                        isLoading = false
                    }
                }

                ModalBottomSheet(
                    onDismissRequest = { finish() },
                    sheetState = sheetState,
                    containerColor = ClipSaverPalette.SheetDark,
                    scrimColor = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    dragHandle = {
                        Box(modifier = Modifier.padding(top = 12.dp, bottom = 6.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
                    }
                ) {
                    val selectedFormat = metadata?.formats?.find { it.id == selectedFormatId } ?: metadata?.formats?.firstOrNull()
                    val isAudioSelected = selectedFormat?.isAudio == true

                    Column(
                        modifier = Modifier.fillMaxWidth().animateContentSize(animationSpec = tween(220)).padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(color = ClipSaverPalette.Crimson.copy(alpha = 0.16f), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, ClipSaverPalette.Crimson.copy(alpha = 0.4f)), modifier = Modifier.size(34.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(painterResource(if (carousel != null) R.drawable.ic_image else R.drawable.ic_download), contentDescription = null, tint = ClipSaverPalette.CrimsonGradStart, modifier = Modifier.size(18.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Clip Saver", fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = ClipSaverPalette.TextPrimary)
                                Text(if (carousel != null) "Carrusel · ${carousel!!.slides.size} foto(s)" else if (engineMode == EngineMode.LOCAL_DEVICE) "Descarga rápida · Local" else "Descarga rápida · Servidor", fontSize = 11.5.sp, color = ClipSaverPalette.TextSecondary)
                            }
                            Surface(color = ClipSaverPalette.ChipUnselectedBg, shape = CircleShape, border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder), modifier = Modifier.size(30.dp).clickable { finish() }) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = ClipSaverPalette.TextSecondary, modifier = Modifier.size(15.dp))
                                }
                            }
                        }

                        if (isDuplicate) {
                            Surface(color = ClipSaverPalette.Crimson.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, ClipSaverPalette.Crimson.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth()) {
                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = ClipSaverPalette.CrimsonGradStart, modifier = Modifier.size(15.dp))
                                    Text("Este enlace ya aparece en tu historial.", fontSize = 11.5.sp, color = ClipSaverPalette.CrimsonSoftText)
                                }
                            }
                        }

                        when {
                            isLoading -> {
                                Surface(color = ClipSaverPalette.FieldBg, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, ClipSaverPalette.FieldBorder), modifier = Modifier.fillMaxWidth()) {
                                    Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = ClipSaverPalette.CrimsonGradStart)
                                        Text("Analizando enlace...", fontSize = 13.5.sp, color = ClipSaverPalette.TextPrimary.copy(alpha = 0.9f))
                                    }
                                }
                            }

                            errorMessage != null -> {
                                Surface(color = Color(0xFF3F121D), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Color(0xFFFF5A79).copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth()) {
                                    Text(errorMessage.orEmpty(), fontSize = 12.5.sp, color = Color(0xFFFFD6E0), modifier = Modifier.padding(12.dp))
                                }
                            }

                            carousel != null -> {
                                val c = carousel!!
                                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    c.slides.forEach { slide ->
                                        AsyncImage(
                                            model = slide.imageUrl,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(width = 78.dp, height = 104.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, ClipSaverPalette.Crimson.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                        )
                                    }
                                }
                                CompactFileNameField(value = customFileName, onValueChange = { customFileName = it }, label = "Nombre base de las fotos")
                            }

                            metadata != null -> {
                                val meta = metadata!!
                                Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ClipSaverPalette.CardDark).border(1.dp, ClipSaverPalette.CardBorder, RoundedCornerShape(14.dp)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (meta.thumbnailUrl != null) {
                                        Box(modifier = Modifier.size(width = 92.dp, height = 60.dp).clip(RoundedCornerShape(10.dp)).background(ClipSaverPalette.FieldBg)) {
                                            AsyncImage(model = meta.thumbnailUrl, contentDescription = meta.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            Box(modifier = Modifier.fillMaxWidth().height(26.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
                                            meta.durationSeconds?.let { d ->
                                                Surface(color = Color.Black.copy(alpha = 0.65f), shape = RoundedCornerShape(5.dp), modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)) {
                                                    Text(UrlUtils.formatDuration(d), fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                                                }
                                            }
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(meta.title, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(formatAuthorHandle(meta.author), fontSize = 12.sp, color = ClipSaverPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                CompactFileNameField(value = customFileName, onValueChange = { customFileName = it })
                                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("Calidad y formato", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.TextPrimary.copy(alpha = 0.9f))
                                        selectedFormat?.let { fmt -> Text(fmt.ext.uppercase(Locale.ROOT), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.CrimsonGradStart) }
                                    }
                                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        meta.formats.forEach { format ->
                                            FormatSelectorPill(format = format, selected = selectedFormatId == format.id, onClick = { selectedFormatId = format.id })
                                        }
                                    }
                                }
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = ClipSaverPalette.ChipUnselectedBg,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, ClipSaverPalette.FieldBorder),
                                modifier = Modifier.weight(0.95f).height(52.dp).clip(RoundedCornerShape(14.dp)).clickable {
                                    startActivity(Intent(this@ShareOverlayActivity, MainActivity::class.java).apply {
                                        putExtra(MainActivity.EXTRA_SHARED_URL, extractedUrl)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    })
                                    finish()
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("Abrir app", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.TextPrimary)
                                }
                            }

                            val activeCarousel = carousel
                            CrimsonGradientButton(
                                text = when {
                                    activeCarousel != null && isSavingCarousel -> "Guardando..."
                                    activeCarousel != null -> "Guardar ${activeCarousel.slides.size} fotos"
                                    isAudioSelected -> "Bajar audio"
                                    else -> "Descargar"
                                },
                                iconRes = if (activeCarousel != null) R.drawable.ic_image else if (isAudioSelected) R.drawable.ic_audio else R.drawable.ic_download,
                                enabled = !isLoading && !isSavingCarousel,
                                modifier = Modifier.weight(1.45f),
                                onClick = {
                                    if (activeCarousel != null) {
                                        isSavingCarousel = true
                                        scope.launch {
                                            val base = UrlUtils.sanitizeFileName(customFileName.ifBlank { activeCarousel.title })
                                            val savedUris = mutableListOf<String>()
                                            var bytesTotal = 0L
                                            withContext(Dispatchers.IO) {
                                                activeCarousel.slides.forEachIndexed { idx, slide ->
                                                    repository.downloadImageToGallery(
                                                        context = this@ShareOverlayActivity,
                                                        imageUrl = slide.imageUrl,
                                                        fileNameBase = "${base}_${String.format(Locale.US, "%02d", idx + 1)}",
                                                        customFolderUri = customFolderUri
                                                    ).onSuccess {
                                                        savedUris += it.uriString
                                                        bytesTotal += it.bytesWritten
                                                    }
                                                }
                                                if (savedUris.isNotEmpty()) {
                                                    val rid = UUID.randomUUID().toString()
                                                    val localThumb = LocalThumbCache.cacheThumbnailLocally(this@ShareOverlayActivity, rid, activeCarousel.slides.firstOrNull()?.imageUrl)
                                                    settingsStore.appendHistory(
                                                        DownloadRecord(
                                                            id = rid,
                                                            title = base,
                                                            resolution = if (savedUris.size == 1) "1 foto" else "${savedUris.size} fotos",
                                                            fileName = "$base.jpg",
                                                            uriString = savedUris.first(),
                                                            sizeBytes = bytesTotal,
                                                            timestampMillis = System.currentTimeMillis(),
                                                            sourceUrl = activeCarousel.sourceUrl,
                                                            thumbnailUrl = activeCarousel.slides.firstOrNull()?.imageUrl,
                                                            isPhoto = true,
                                                            slideUriStrings = savedUris,
                                                            localThumbPath = localThumb,
                                                            platform = UrlUtils.detectPlatform(activeCarousel.sourceUrl),
                                                            author = activeCarousel.author
                                                        )
                                                    )
                                                }
                                            }
                                            Toast.makeText(this@ShareOverlayActivity, "Guardadas ${savedUris.size} foto(s) en Pictures/ClipSaver", Toast.LENGTH_SHORT).show()
                                            finish()
                                        }
                                        return@CrimsonGradientButton
                                    }

                                    val isDirect = UrlUtils.isDirectVideoUrl(extractedUrl)
                                    val meta = metadata
                                    val fmt = meta?.formats?.find { it.id == selectedFormatId } ?: meta?.formats?.firstOrNull()
                                    val isAudio = if (isDirect) UrlUtils.isAudioExtension(extractedUrl.substringBefore('?').substringAfterLast('.', "")) else fmt?.isAudio == true
                                    val ext = if (isDirect) extractedUrl.substringBefore('?').substringAfterLast('.', "mp4").lowercase() else fmt?.ext ?: if (isAudio) "mp3" else "mp4"
                                    val safeTitle = customFileName.ifBlank { meta?.title ?: "video" }
                                    val downloadUrl = if (isDirect) extractedUrl else if (engineMode == EngineMode.REMOTE_SERVER) repository.buildBackendDownloadUrl(backendUrl, extractedUrl, fmt?.id ?: "best") else ""

                                    if (isDirect && !UrlUtils.isSecureDirectDownloadUrl(extractedUrl)) {
                                        Toast.makeText(this@ShareOverlayActivity, "Por seguridad, solo se permiten descargas directas por HTTPS.", Toast.LENGTH_SHORT).show()
                                        return@CrimsonGradientButton
                                    }

                                    DownloadForegroundService.enqueue(
                                        this@ShareOverlayActivity,
                                        DownloadRequestSpec(
                                            id = UUID.randomUUID().toString(),
                                            engineMode = if (isDirect) EngineMode.REMOTE_SERVER else engineMode,
                                            sourceUrl = extractedUrl,
                                            downloadUrl = downloadUrl,
                                            formatId = fmt?.id ?: "best",
                                            title = safeTitle,
                                            resolution = if (isDirect) "Directo" else (fmt?.resolution ?: "Auto"),
                                            displayFileName = "${UrlUtils.sanitizeFileName(safeTitle)}.$ext",
                                            isAudio = isAudio,
                                            embedMetadata = true,
                                            includeSubtitles = false,
                                            thumbnailUrl = meta?.thumbnailUrl,
                                            apiKey = apiKey,
                                            backendUrl = backendUrl,
                                            customFolderUri = customFolderUri
                                        )
                                    )
                                    Toast.makeText(this@ShareOverlayActivity, "Añadido a la cola de Clip Saver", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
