package com.clipsaver.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clipsaver.app.R
import com.clipsaver.app.model.DownloadRecord
import com.clipsaver.app.model.QueueItemStatus
import com.clipsaver.app.model.QueuedDownloadItem
import com.clipsaver.app.model.SubtitleLanguage
import com.clipsaver.app.model.UiState
import com.clipsaver.app.model.VideoMetadata
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.ui.components.CompactFileNameField
import com.clipsaver.app.ui.components.CrimsonGradientButton
import com.clipsaver.app.ui.components.FormatSelectorPill
import com.clipsaver.app.ui.components.SleekToggle
import com.clipsaver.app.ui.components.formatAuthorHandle
import com.clipsaver.app.util.UrlUtils
import java.io.File
import java.util.Locale

private val InputBg = Color(0xFF222327)
private val InputBorder = Color(0xFF34363C)

@Composable
fun HomeTab(
    state: UiState,
    onUrlChanged: (String) -> Unit,
    onClearUrl: () -> Unit,
    onAcceptClipboard: () -> Unit,
    onDismissClipboard: () -> Unit,
    onDownloadClick: () -> Unit,
    onOpenBatch: () -> Unit,
    onOpenAppUpdate: () -> Unit = {},
    onSelectFormat: (String) -> Unit,
    onCustomFileNameChanged: (String) -> Unit,
    onEmbedMetadataChanged: (Boolean) -> Unit,
    onIncludeSubtitlesChanged: (Boolean) -> Unit,
    onSubtitleLanguageChanged: (SubtitleLanguage) -> Unit,
    onSeparateSrtChanged: (Boolean) -> Unit,
    onTrimStartChanged: (String) -> Unit,
    onTrimEndChanged: (String) -> Unit,
    onSaveThumbnail: () -> Unit,
    onEnqueueDownload: () -> Unit,
    onToggleCarouselSlide: (Int) -> Unit,
    onSelectAllCarouselSlides: (Boolean) -> Unit,
    onPreviewCarouselSlide: (List<String>, Int, String) -> Unit,
    onSaveCarousel: () -> Unit,
    onCancelCarouselSave: () -> Unit,
    onRetryFailedCarousel: () -> Unit,
    onEditCarouselVideo: () -> Unit,
    onDownloadCarouselAudio: () -> Unit,
    onRetryQueueItem: (String) -> Unit,
    onCancelQueueItem: (String) -> Unit,
    onRemoveQueueItem: (String) -> Unit,
    onClearFinishedQueue: () -> Unit,
    onPlayHistoryItem: (DownloadRecord) -> Unit,
    onGoToHistory: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        state.appUpdate.info?.takeIf { it.hasUpdate }?.let { updateInfo ->
            Surface(
                color = ClipSaverPalette.Crimson.copy(alpha = 0.16f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ClipSaverPalette.Crimson.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAppUpdate() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        painterResource(R.drawable.ic_refresh),
                        contentDescription = null,
                        tint = ClipSaverPalette.CrimsonGradStart,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Nueva versión v${updateInfo.latestVersion} disponible",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ClipSaverPalette.TextPrimary
                        )
                        Text(
                            text = "Toca aquí para descargar e instalar en un clic.",
                            style = MaterialTheme.typography.labelSmall,
                            color = ClipSaverPalette.CrimsonSoftText
                        )
                    }
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = ClipSaverPalette.CrimsonGradStart,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        state.clipboardSuggestionUrl?.let { clipUrl ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAcceptClipboard() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_paste), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enlace detectado en el portapapeles", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(clipUrl, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                    }
                    IconButton(onClick = onDismissClipboard, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Descartar", tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isDark = MaterialTheme.colorScheme.background == ClipSaverPalette.BgObsidian
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDark) InputBg else MaterialTheme.colorScheme.surface)
                        .border(1.dp, if (isDark) InputBorder else MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        .padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (state.urlInput.isEmpty()) {
                            Text("Ingrese el enlace del medio...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        BasicTextField(
                            value = state.urlInput,
                            onValueChange = onUrlChanged,
                            singleLine = true,
                            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                            cursorBrush = SolidColor(ClipSaverPalette.Crimson),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (state.urlInput.isNotEmpty()) {
                        IconButton(onClick = onClearUrl, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Limpiar", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(
                        onClick = {
                            val pasted = clipboard.getText()?.text.orEmpty()
                            if (pasted.isNotBlank()) onUrlChanged(UrlUtils.extractFirstUrl(pasted) ?: pasted.trim())
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(painterResource(R.drawable.ic_paste), contentDescription = "Pegar", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }

                Button(
                    onClick = onDownloadClick,
                    enabled = state.urlInput.isNotBlank() && !state.isLoadingMetadata,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClipSaverPalette.Crimson,
                        contentColor = Color.White,
                        disabledContainerColor = ClipSaverPalette.Crimson.copy(alpha = 0.45f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f)
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp),
                    modifier = Modifier.height(54.dp)
                ) {
                    if (state.isLoadingMetadata) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text("Descargar", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (state.isDuplicateSource && state.urlInput.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 4.dp)) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = ClipSaverPalette.Crimson, modifier = Modifier.size(14.dp))
                    Text("Este enlace ya está en tu historial.", style = MaterialTheme.typography.labelSmall, color = ClipSaverPalette.Crimson)
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceAround) {
            PlatformShortcut("TikTok", R.drawable.ic_tiktok, true, SolidColor(Color.Black), Color(0xFF2D2E34)) {
                openExternalPlatform(context, "com.zhiliaoapp.musically", "https://www.tiktok.com")
            }
            PlatformShortcut("Instagram", R.drawable.ic_instagram, false, Brush.linearGradient(listOf(Color(0xFFF58529), Color(0xFFDD2A7B), Color(0xFF8134AF))), Color.Transparent) {
                openExternalPlatform(context, "com.instagram.android", "https://www.instagram.com")
            }
            PlatformShortcut("Facebook", R.drawable.ic_facebook, false, SolidColor(Color(0xFF1877F2)), Color.Transparent) {
                openExternalPlatform(context, "com.facebook.katana", "https://www.facebook.com")
            }
            PlatformShortcut("X", R.drawable.ic_x, false, SolidColor(Color.Black), Color(0xFF2D2E34)) {
                openExternalPlatform(context, "com.twitter.android", "https://x.com")
            }
        }

        BatchDownloadCard(history = state.history, onOpenBatch = onOpenBatch, onPlayItem = onPlayHistoryItem)

        state.errorMessage?.let { error ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), shape = RoundedCornerShape(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(painterResource(R.drawable.ic_error), contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }

        state.statusMessage?.let { message ->
            if (!state.isLoadingMetadata) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, ClipSaverPalette.SuccessGreen.copy(alpha = 0.4f))) {
                    Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = ClipSaverPalette.SuccessGreen, modifier = Modifier.size(20.dp))
                        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        if (state.queue.isNotEmpty()) {
            QueueCard(items = state.queue, onCancel = onCancelQueueItem, onRetry = onRetryQueueItem, onRemove = onRemoveQueueItem, onClearFinished = onClearFinishedQueue)
        }

        AnimatedVisibility(visible = state.metadata != null, enter = fadeIn(tween(220)) + expandVertically(tween(260)), exit = fadeOut(tween(150)) + shrinkVertically(tween(180))) {
            state.metadata?.let { meta ->
                MetadataCard(
                    metadata = meta,
                    selectedFormatId = state.selectedFormatId,
                    customFileName = state.customFileName,
                    embedMetadata = state.embedMetadata,
                    includeSubtitles = state.includeSubtitles,
                    subtitleLanguage = state.subtitleLanguage,
                    separateSrt = state.separateSrt,
                    trimStart = state.trimStart,
                    trimEnd = state.trimEnd,
                    isSavingThumbnail = state.isSavingThumbnail,
                    onSelectFormat = onSelectFormat,
                    onCustomFileNameChanged = onCustomFileNameChanged,
                    onEmbedMetadataChanged = onEmbedMetadataChanged,
                    onIncludeSubtitlesChanged = onIncludeSubtitlesChanged,
                    onSubtitleLanguageChanged = onSubtitleLanguageChanged,
                    onSeparateSrtChanged = onSeparateSrtChanged,
                    onTrimStartChanged = onTrimStartChanged,
                    onTrimEndChanged = onTrimEndChanged,
                    onSaveThumbnail = onSaveThumbnail,
                    onDismiss = onClearUrl,
                    onEnqueue = onEnqueueDownload
                )
            }
        }

        AnimatedVisibility(visible = state.carousel != null, enter = fadeIn(tween(220)) + expandVertically(tween(260)), exit = fadeOut(tween(150)) + shrinkVertically(tween(180))) {
            state.carousel?.let { carousel ->
                CarouselCard(
                    carousel = carousel,
                    customFileName = state.customFileName,
                    isSaving = state.isSavingCarousel,
                    isConvertingVideo = state.isConvertingCarouselVideo,
                    saveProgress = state.carouselSaveProgress,
                    failedIndices = state.failedCarouselSlideIndices,
                    onCustomFileNameChanged = onCustomFileNameChanged,
                    onToggleSlide = onToggleCarouselSlide,
                    onSelectAll = onSelectAllCarouselSlides,
                    onPreviewSlide = { idx ->
                        onPreviewCarouselSlide(carousel.slides.map { it.imageUrl }, idx, carousel.title)
                    },
                    onSaveSelected = onSaveCarousel,
                    onCancelSave = onCancelCarouselSave,
                    onRetryFailed = onRetryFailedCarousel,
                    onEditCarouselVideo = onEditCarouselVideo,
                    onDownloadAudio = onDownloadCarouselAudio,
                    onDismiss = onClearUrl
                )
            }
        }

        if (state.metadata == null && state.carousel == null && state.queue.isEmpty()) {
            if (state.history.isNotEmpty()) {
                RecentDownloadsCard(items = state.history.take(3), onPlayItem = onPlayHistoryItem, onSeeAll = onGoToHistory)
            } else {
                CleanTipsCard()
            }
        }
    }
}

@Composable
private fun PlatformShortcut(name: String, iconRes: Int, useOriginalColors: Boolean, backgroundBrush: Brush, borderColor: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onClick() }) {
        Box(
            modifier = Modifier.size(54.dp).clip(CircleShape).background(backgroundBrush).border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(iconRes), contentDescription = name, tint = if (useOriginalColors) Color.Unspecified else Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = 12.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.9f))
    }
}

@Composable
private fun BatchDownloadCard(history: List<DownloadRecord>, onOpenBatch: () -> Unit, onPlayItem: (DownloadRecord) -> Unit) {
    val distinctRecents = remember(history) { history.distinctBy { it.author.ifBlank { it.title } }.take(6) }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Descarga por lotes", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpenBatch() }.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    Text("Más", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                    Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
                }
            }
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                distinctRecents.forEach { item ->
                    val thumbModel: Any? = item.localThumbPath?.takeIf { File(it).exists() }?.let { File(it) } ?: item.thumbnailUrl
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(66.dp).clickable { onPlayItem(item) }) {
                        Box(modifier = Modifier.size(62.dp)) {
                            Box(
                                modifier = Modifier.fillMaxSize().clip(CircleShape).border(2.dp, Brush.linearGradient(listOf(ClipSaverPalette.CyanAccent, ClipSaverPalette.Crimson)), CircleShape).padding(3.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumbModel != null) {
                                    AsyncImage(model = thumbModel, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(painterResource(if (item.isPhoto) R.drawable.ic_image else if (item.isAudio) R.drawable.ic_audio else R.drawable.ic_video), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(item.author.ifBlank { item.title }, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(66.dp).clickable { onOpenBatch() }) {
                    Box(modifier = Modifier.size(62.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).border(1.5.dp, ClipSaverPalette.Crimson.copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = "Añadir lote", tint = ClipSaverPalette.Crimson, modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Añadir", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun RecentDownloadsCard(items: List<DownloadRecord>, onPlayItem: (DownloadRecord) -> Unit, onSeeAll: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Recientes", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("Ver todo", fontSize = 13.sp, color = ClipSaverPalette.Crimson, modifier = Modifier.clickable { onSeeAll() })
            }
            items.forEach { record ->
                val thumbModel: Any? = record.localThumbPath?.takeIf { File(it).exists() }?.let { File(it) } ?: record.thumbnailUrl
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).clickable(enabled = record.fileExists) { onPlayItem(record) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(modifier = Modifier.size(width = 64.dp, height = 44.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                        if (thumbModel != null) {
                            AsyncImage(model = thumbModel, contentDescription = record.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(painterResource(if (record.isPhoto) R.drawable.ic_image else if (record.isAudio) R.drawable.ic_audio else R.drawable.ic_video), contentDescription = null, tint = ClipSaverPalette.Crimson)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(record.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${record.resolution} · ${UrlUtils.formatBytes(record.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Default.PlayArrow, contentDescription = "Abrir", tint = if (record.fileExists) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun CleanTipsCard() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(ClipSaverPalette.SuccessGreen))
                Text("Sin anuncios · Video, Audio y Carruseles", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text("Pega un enlace de video o carrusel (/photo/) arriba, o usa Compartir → Clip Saver para abrir el panel rápido.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MetadataCard(
    metadata: VideoMetadata,
    selectedFormatId: String,
    customFileName: String,
    embedMetadata: Boolean,
    includeSubtitles: Boolean,
    subtitleLanguage: SubtitleLanguage,
    separateSrt: Boolean,
    trimStart: String,
    trimEnd: String,
    isSavingThumbnail: Boolean,
    onSelectFormat: (String) -> Unit,
    onCustomFileNameChanged: (String) -> Unit,
    onEmbedMetadataChanged: (Boolean) -> Unit,
    onIncludeSubtitlesChanged: (Boolean) -> Unit,
    onSubtitleLanguageChanged: (SubtitleLanguage) -> Unit,
    onSeparateSrtChanged: (Boolean) -> Unit,
    onTrimStartChanged: (String) -> Unit,
    onTrimEndChanged: (String) -> Unit,
    onSaveThumbnail: () -> Unit,
    onDismiss: () -> Unit,
    onEnqueue: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val selectedFormat = metadata.formats.find { it.id == selectedFormatId }
    val isAudioSelected = selectedFormat?.isAudio == true
    var showAdvancedOptions by remember { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(targetValue = if (showAdvancedOptions) 90f else 0f, animationSpec = tween(180), label = "advChevron")

    Card(
        colors = CardDefaults.cardColors(containerColor = ClipSaverPalette.CardDark),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, ClipSaverPalette.CardBorder),
        modifier = Modifier.animateContentSize(animationSpec = tween(220))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (metadata.thumbnailUrl != null) {
                Box(modifier = Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(14.dp)).background(ClipSaverPalette.FieldBg)) {
                    AsyncImage(model = metadata.thumbnailUrl, contentDescription = metadata.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(modifier = Modifier.fillMaxWidth().height(76.dp).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))))
                    Surface(color = Color.Black.copy(alpha = 0.52f), shape = CircleShape, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(30.dp).clickable { onDismiss() }) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar vista previa", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                    metadata.durationSeconds?.let { duration ->
                        Surface(color = Color.Black.copy(alpha = 0.62f), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)), modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                            Text(UrlUtils.formatDuration(duration), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                    Surface(color = Color.Black.copy(alpha = 0.62f), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)), modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clickable(enabled = !isSavingThumbnail) { onSaveThumbnail() }) {
                        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(painterResource(R.drawable.ic_image), contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Text(if (isSavingThumbnail) "Guardando..." else "Portada", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = Color.White)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(metadata.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(formatAuthorHandle(metadata.author), fontSize = 12.5.sp, color = ClipSaverPalette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Surface(color = if (isAudioSelected) ClipSaverPalette.CyanAccent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(6.dp)) {
                        Text(if (isAudioSelected) "Audio" else "Video", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = if (isAudioSelected) ClipSaverPalette.CyanAccent else ClipSaverPalette.TextSecondary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }

            CompactFileNameField(value = customFileName, onValueChange = onCustomFileNameChanged)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Calidad y formato", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.TextPrimary.copy(alpha = 0.9f))
                    selectedFormat?.let { fmt -> Text(fmt.ext.uppercase(Locale.ROOT), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.CrimsonGradStart) }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    metadata.formats.forEach { format ->
                        FormatSelectorPill(format = format, selected = selectedFormatId == format.id, onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectFormat(format.id)
                        })
                    }
                }
            }

            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ClipSaverPalette.FieldBg).border(1.dp, ClipSaverPalette.DividerSubtle, RoundedCornerShape(12.dp))) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showAdvancedOptions = !showAdvancedOptions }.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Opciones avanzadas (recorte, subtítulos)", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = ClipSaverPalette.TextPrimary.copy(alpha = 0.92f))
                        if (!showAdvancedOptions) {
                            val trimHint = if (trimStart.isNotBlank() || trimEnd.isNotBlank()) " · Recorte activo" else ""
                            Text("Metadatos: ${if (embedMetadata) "Sí" else "No"}$trimHint", fontSize = 11.sp, color = ClipSaverPalette.TextSecondary)
                        }
                    }
                    Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = ClipSaverPalette.TextSecondary, modifier = Modifier.size(18.dp).rotate(chevronRotation))
                }

                AnimatedVisibility(visible = showAdvancedOptions) {
                    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        HorizontalDivider(thickness = 1.dp, color = ClipSaverPalette.DividerSubtle)
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isAudioSelected) "Incrustar metadatos y carátula" else "Incrustar metadatos", fontSize = 12.5.sp, color = ClipSaverPalette.TextPrimary.copy(alpha = 0.88f))
                            SleekToggle(checked = embedMetadata, onCheckedChange = onEmbedMetadataChanged)
                        }
                        if (!isAudioSelected) {
                            HorizontalDivider(thickness = 1.dp, color = ClipSaverPalette.DividerSubtle, modifier = Modifier.padding(horizontal = 12.dp))
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Subtítulos si existen", fontSize = 12.5.sp, color = ClipSaverPalette.TextPrimary.copy(alpha = 0.88f))
                                SleekToggle(checked = includeSubtitles, onCheckedChange = onIncludeSubtitlesChanged)
                            }
                            if (includeSubtitles) {
                                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SubtitleLanguage.entries.forEach { lang ->
                                        FilterChip(selected = subtitleLanguage == lang, onClick = { onSubtitleLanguageChanged(lang) }, label = { Text(lang.label, fontSize = 11.sp) })
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Guardar como .srt separado", fontSize = 12.sp, color = ClipSaverPalette.TextSecondary)
                                    SleekToggle(checked = separateSrt, onCheckedChange = onSeparateSrtChanged)
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = ClipSaverPalette.DividerSubtle, modifier = Modifier.padding(horizontal = 12.dp))
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Recortar clip (opcional, ej. 00:05 a 00:30)", fontSize = 11.5.sp, color = ClipSaverPalette.TextSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CompactFileNameField(value = trimStart, onValueChange = onTrimStartChanged, label = "Inicio", placeholder = "00:00", modifier = Modifier.weight(1f))
                                CompactFileNameField(value = trimEnd, onValueChange = onTrimEndChanged, label = "Fin", placeholder = "00:30", modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            CrimsonGradientButton(
                text = if (isAudioSelected) "Descargar audio" else "Descargar ahora",
                iconRes = if (isAudioSelected) R.drawable.ic_audio else R.drawable.ic_download,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onEnqueue()
                }
            )
        }
    }
}

@Composable
private fun QueueCard(
    items: List<QueuedDownloadItem>,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearFinished: () -> Unit
) {
    val hasFinished = items.any { it.status == QueueItemStatus.COMPLETED || it.status == QueueItemStatus.FAILED || it.status == QueueItemStatus.CANCELLED }
    Card(colors = CardDefaults.cardColors(containerColor = ClipSaverPalette.CardDark), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, ClipSaverPalette.CardBorder), modifier = Modifier.animateContentSize(animationSpec = tween(220))) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(R.drawable.ic_queue), contentDescription = null, tint = ClipSaverPalette.CrimsonGradStart, modifier = Modifier.size(18.dp))
                    Text("Cola de descargas", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.TextPrimary)
                    Surface(color = ClipSaverPalette.Crimson.copy(alpha = 0.18f), shape = RoundedCornerShape(6.dp)) {
                        Text("${items.size}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.CrimsonSoftText, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                }
                if (hasFinished) {
                    Text("Limpiar", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = ClipSaverPalette.TextSecondary, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onClearFinished() }.padding(horizontal = 6.dp, vertical = 4.dp))
                }
            }
            items.forEach { item ->
                val statusColor = when (item.status) {
                    QueueItemStatus.COMPLETED -> ClipSaverPalette.SuccessGreen
                    QueueItemStatus.FAILED -> Color(0xFFFF5A79)
                    QueueItemStatus.CANCELLED -> ClipSaverPalette.TextSecondary
                    QueueItemStatus.QUEUED -> ClipSaverPalette.CyanAccent
                    else -> ClipSaverPalette.CrimsonGradStart
                }
                val statusText = when (item.status) {
                    QueueItemStatus.QUEUED -> "En cola"
                    QueueItemStatus.PREPARING -> "Preparando"
                    QueueItemStatus.DOWNLOADING -> item.progressPercent?.let { "${(it * 100).toInt()}%" } ?: "Bajando"
                    QueueItemStatus.COMPLETED -> "Listo"
                    QueueItemStatus.FAILED -> "Error"
                    QueueItemStatus.CANCELLED -> "Cancelada"
                }
                Surface(color = ClipSaverPalette.FieldBg, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Color(0xFF282A30))) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(painterResource(if (item.spec.isAudio) R.drawable.ic_audio else R.drawable.ic_video), contentDescription = null, tint = ClipSaverPalette.TextSecondary, modifier = Modifier.size(16.dp))
                            Text(item.spec.title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = ClipSaverPalette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Surface(color = statusColor.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                                Text(statusText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = statusColor, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                            }
                        }
                        if (item.status == QueueItemStatus.PREPARING || item.status == QueueItemStatus.DOWNLOADING) {
                            val pct = item.progressPercent
                            if (pct != null) LinearProgressIndicator(progress = { pct }, color = ClipSaverPalette.CrimsonGradStart, trackColor = ClipSaverPalette.TrackDark, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)))
                            else LinearProgressIndicator(color = ClipSaverPalette.CrimsonGradStart, trackColor = ClipSaverPalette.TrackDark, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)))
                            val metrics = buildList {
                                if (item.bytesRead > 0L) add(if (item.totalBytes > 0L) "${UrlUtils.formatBytes(item.bytesRead)} / ${UrlUtils.formatBytes(item.totalBytes)}" else UrlUtils.formatBytes(item.bytesRead))
                                item.speedText?.let { add(it) }
                                UrlUtils.formatEta(item.etaSeconds)?.let { add("ETA $it") }
                            }.joinToString(" · ")
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(metrics.ifBlank { "Procesando..." }, fontSize = 11.5.sp, color = ClipSaverPalette.TextSecondary)
                                Text("Cancelar", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ClipSaverPalette.CrimsonGradStart, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onCancel(item.spec.id) }.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        } else {
                            item.errorMessage?.let { err -> Text(err, fontSize = 11.5.sp, color = Color(0xFFFF8DA3), maxLines = 3, overflow = TextOverflow.Ellipsis) }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                                if (item.status == QueueItemStatus.QUEUED) Text("Cancelar", fontSize = 12.sp, color = ClipSaverPalette.CrimsonGradStart, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onCancel(item.spec.id) }.padding(horizontal = 4.dp, vertical = 2.dp))
                                if (item.status == QueueItemStatus.FAILED || item.status == QueueItemStatus.CANCELLED) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onRetry(item.spec.id) }.padding(horizontal = 4.dp, vertical = 2.dp)) {
                                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, tint = ClipSaverPalette.CrimsonGradStart, modifier = Modifier.size(14.dp))
                                        Text("Reintentar", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ClipSaverPalette.CrimsonGradStart)
                                    }
                                }
                                if (item.status != QueueItemStatus.QUEUED) Text("Quitar", fontSize = 12.sp, color = ClipSaverPalette.TextSecondary, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onRemove(item.spec.id) }.padding(horizontal = 4.dp, vertical = 2.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun openExternalPlatform(context: Context, packageName: String, fallbackUrl: String) {
    runCatching {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) context.startActivity(launchIntent)
        else context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
    }.onFailure {
        Toast.makeText(context, "No se pudo abrir el enlace.", Toast.LENGTH_SHORT).show()
    }
}
