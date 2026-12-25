package com.clipsaver.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.clipsaver.app.R
import com.clipsaver.app.model.EditableSlide
import com.clipsaver.app.model.SlideshowAspectRatio
import com.clipsaver.app.model.SlideshowEditorState
import com.clipsaver.app.model.SlideshowTransition
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.ui.components.CompactFileNameField
import com.clipsaver.app.ui.components.CrimsonGradientButton
import com.clipsaver.app.ui.components.SleekToggle
import com.clipsaver.app.util.SlideTimeRange
import com.clipsaver.app.util.SlideshowMath
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun CarouselEditorDialog(
    editor: SlideshowEditorState,
    isExporting: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onUpdateEditor: ((SlideshowEditorState) -> SlideshowEditorState) -> Unit,
    onUpdateSlideDuration: (String, Float) -> Unit,
    onMoveSlide: (Int, Int) -> Unit,
    onRemoveSlide: (String) -> Unit,
    onSetTargetTotal: (Float) -> Unit,
    onExport: () -> Unit
) {
    val context = LocalContext.current
    val ranges = remember(editor.slides) { SlideshowMath.computeTimeline(editor.slides) }
    val totalSec = remember(editor.slides) { SlideshowMath.totalDuration(editor.slides) }

    var isPlaying by remember { mutableStateOf(false) }
    var playheadSec by remember { mutableFloatStateOf(0f) }

    // Keep playhead within total bounds if durations shrink
    LaunchedEffect(totalSec) {
        if (playheadSec > totalSec) playheadSec = 0f
    }

    // Audio picker for custom track
    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onUpdateEditor {
                it.copy(
                    customAudioUri = uri.toString(),
                    includeAudio = true,
                    audioStartSec = 0f
                )
            }
        }
    }

    // Optional live audio preview with ExoPlayer when a direct URI is available
    val previewAudioUri = remember(editor.includeAudio, editor.customAudioUri, editor.originalAudioUrl) {
        if (!editor.includeAudio) null
        else editor.customAudioUri?.takeIf { it.isNotBlank() }
            ?: editor.originalAudioUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
    }

    val previewPlayer = remember(previewAudioUri) {
        previewAudioUri?.let { uriStr ->
            runCatching {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.parse(uriStr)))
                    prepare()
                }
            }.getOrNull()
        }
    }

    DisposableEffect(previewPlayer) {
        onDispose {
            previewPlayer?.release()
        }
    }

    // Stop playback while exporting
    LaunchedEffect(isExporting) {
        if (isExporting) {
            isPlaying = false
            previewPlayer?.pause()
        }
    }

    // Synchronize audio playback state with play/pause button
    LaunchedEffect(isPlaying, previewPlayer, editor.audioStartSec) {
        val player = previewPlayer ?: return@LaunchedEffect
        if (isPlaying) {
            val targetMs = ((editor.audioStartSec + playheadSec) * 1000f).toLong().coerceAtLeast(0L)
            runCatching {
                player.seekTo(targetMs)
                player.playWhenReady = true
            }
        } else {
            runCatching { player.playWhenReady = false }
        }
    }

    // 50ms ticker driving live timeline preview
    LaunchedEffect(isPlaying, totalSec) {
        if (!isPlaying) return@LaunchedEffect
        val tickMs = 50L
        while (isPlaying) {
            delay(tickMs)
            val next = playheadSec + (tickMs / 1000f)
            if (next >= totalSec) {
                playheadSec = 0f
                previewPlayer?.let { p ->
                    runCatching { p.seekTo((editor.audioStartSec * 1000f).toLong().coerceAtLeast(0L)) }
                }
            } else {
                playheadSec = next
            }
        }
    }

    val activeIndex = SlideshowMath.activeSlideIndexAt(ranges, playheadSec).coerceIn(0, editor.slides.lastIndex)
    val activeSlide = editor.slides[activeIndex]

    fun seekTo(sec: Float) {
        val clamped = sec.coerceIn(0f, totalSec)
        playheadSec = clamped
        previewPlayer?.let { p ->
            val targetMs = ((editor.audioStartSec + clamped) * 1000f).toLong().coerceAtLeast(0L)
            runCatching { p.seekTo(targetMs) }
        }
    }

    Dialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ClipSaverPalette.BgObsidian)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onDismiss, enabled = !isExporting) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cerrar editor",
                        tint = ClipSaverPalette.TextPrimary
                    )
                }
                Text(
                    text = "Editor de video",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = ClipSaverPalette.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = ClipSaverPalette.Crimson.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ClipSaverPalette.Crimson.copy(alpha = 0.45f)),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text(
                        text = SlideshowMath.formatSeconds(totalSec),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ClipSaverPalette.CrimsonSoftText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = ClipSaverPalette.DividerSubtle)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live preview stage
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(248.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF0B0B0D))
                        .border(1.dp, ClipSaverPalette.CardBorder, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val ratioValue = editor.aspectRatio.width.toFloat() / editor.aspectRatio.height.toFloat()
                    Box(
                        modifier = Modifier
                            .padding(8.dp)
                            .then(
                                if (ratioValue <= 1.05f) Modifier.fillMaxHeight()
                                else Modifier.fillMaxWidth()
                            )
                            .aspectRatio(ratioValue, matchHeightConstraintsFirst = ratioValue <= 1.05f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        if (editor.transition == SlideshowTransition.FADE) {
                            Crossfade(
                                targetState = activeSlide,
                                animationSpec = tween(durationMillis = 360),
                                label = "slidePreviewFade"
                            ) { slide ->
                                SlideImage(slide.imageSource, "Foto ${activeIndex + 1}")
                            }
                        } else {
                            SlideImage(activeSlide.imageSource, "Foto ${activeIndex + 1}")
                        }
                    }

                    // Bottom gradient overlay
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                )
                            )
                    )

                    // Status pill bottom-left
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "Foto ${activeIndex + 1} / ${editor.slides.size} · ${SlideshowMath.formatSeconds(playheadSec)} / ${SlideshowMath.formatSeconds(totalSec)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    // Play / Pause bottom-right
                    Surface(
                        color = ClipSaverPalette.Crimson,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .size(40.dp)
                            .clickable(enabled = !isExporting) { isPlaying = !isPlaying }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isPlaying) {
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 3.5.dp, height = 14.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color.White)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(width = 3.5.dp, height = 14.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color.White)
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Reproducir vista previa",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                // Segmented timeline + scrubber
                EditorCard(title = "Línea de tiempo") {
                    SegmentedTimelineBar(
                        ranges = ranges,
                        totalSec = totalSec,
                        activeIndex = activeIndex,
                        onSelectRange = { range -> seekTo(range.startSec) }
                    )

                    Slider(
                        value = playheadSec.coerceIn(0f, totalSec),
                        onValueChange = { seekTo(it) },
                        valueRange = 0f..totalSec,
                        enabled = !isExporting,
                        colors = SliderDefaults.colors(
                            thumbColor = ClipSaverPalette.CrimsonGradStart,
                            activeTrackColor = ClipSaverPalette.Crimson,
                            inactiveTrackColor = ClipSaverPalette.TrackDark
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Duración total rápida",
                        fontSize = 11.5.sp,
                        color = ClipSaverPalette.TextSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5f, 10f, 15f, 30f).forEach { target ->
                            val isSelected = kotlin.math.abs(totalSec - target) < 0.25f
                            EditorChoiceChip(
                                label = "${target.toInt()}s",
                                selected = isSelected,
                                enabled = !isExporting,
                                onClick = { onSetTargetTotal(target) }
                            )
                        }
                    }
                }

                // Per-photo duration & order cards
                EditorCard(title = "Fotos y tiempos (${editor.slides.size})") {
                    editor.slides.forEachIndexed { index, slide ->
                        val range = ranges.getOrNull(index)
                        SlideRowCard(
                            index = index,
                            totalSlides = editor.slides.size,
                            slide = slide,
                            range = range,
                            isActive = index == activeIndex,
                            enabled = !isExporting,
                            onTapPreview = { range?.let { seekTo(it.startSec) } },
                            onMoveUp = { onMoveSlide(index, -1) },
                            onMoveDown = { onMoveSlide(index, 1) },
                            onRemove = { onRemoveSlide(slide.id) },
                            onDurationChange = { onUpdateSlideDuration(slide.id, it) }
                        )
                    }
                }

                // Music / audio controls
                EditorCard(title = "Música de fondo") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Incluir música",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = ClipSaverPalette.TextPrimary
                            )
                            val sourceDesc = when {
                                !editor.includeAudio -> "El video se exportará en silencio"
                                !editor.customAudioUri.isNullOrBlank() -> "Audio personalizado seleccionado"
                                !editor.originalAudioUrl.isNullOrBlank() -> "Música original detectada"
                                editor.canExtractYtDlpAudio -> "Se intentará extraer la música original"
                                else -> "No hay música original · elige un audio"
                            }
                            Text(
                                text = sourceDesc,
                                fontSize = 11.5.sp,
                                color = ClipSaverPalette.TextSecondary
                            )
                        }
                        SleekToggle(
                            checked = editor.includeAudio,
                            onCheckedChange = { enabled ->
                                if (!isExporting) {
                                    onUpdateEditor { it.copy(includeAudio = enabled) }
                                }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = ClipSaverPalette.ChipUnselectedBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isExporting) { audioPicker.launch(arrayOf("audio/*")) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_audio),
                                    contentDescription = null,
                                    tint = ClipSaverPalette.CyanAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (editor.customAudioUri != null) "Cambiar audio" else "Elegir otro audio",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = ClipSaverPalette.TextPrimary
                                )
                            }
                        }

                        if (!editor.customAudioUri.isNullOrBlank()) {
                            Surface(
                                color = ClipSaverPalette.ChipUnselectedBg,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder),
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !isExporting) {
                                        onUpdateEditor { it.copy(customAudioUri = null, audioStartSec = 0f) }
                                    }
                                    .padding(horizontal = 12.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Quitar",
                                        fontSize = 12.sp,
                                        color = ClipSaverPalette.TextSecondary
                                    )
                                }
                            }
                        }
                    }

                    if (editor.includeAudio) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Inicio de la música",
                                    fontSize = 11.5.sp,
                                    color = ClipSaverPalette.TextSecondary
                                )
                                Text(
                                    text = SlideshowMath.formatSeconds(editor.audioStartSec),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ClipSaverPalette.CyanAccent
                                )
                            }
                            Slider(
                                value = editor.audioStartSec.coerceIn(0f, 60f),
                                onValueChange = { start ->
                                    val rounded = SlideshowMath.roundToTenth(start)
                                    onUpdateEditor { it.copy(audioStartSec = rounded) }
                                },
                                valueRange = 0f..60f,
                                enabled = !isExporting,
                                colors = SliderDefaults.colors(
                                    thumbColor = ClipSaverPalette.CyanAccent,
                                    activeTrackColor = ClipSaverPalette.CyanAccent,
                                    inactiveTrackColor = ClipSaverPalette.TrackDark
                                )
                            )
                        }
                    }
                }

                // Style & export settings
                EditorCard(title = "Estilo y exportación") {
                    Text(
                        text = "Transición entre fotos",
                        fontSize = 11.5.sp,
                        color = ClipSaverPalette.TextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SlideshowTransition.entries.forEach { transition ->
                            EditorChoiceChip(
                                label = transition.label,
                                selected = editor.transition == transition,
                                enabled = !isExporting,
                                onClick = { onUpdateEditor { it.copy(transition = transition) } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Formato de pantalla",
                        fontSize = 11.5.sp,
                        color = ClipSaverPalette.TextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SlideshowAspectRatio.entries.forEach { ratio ->
                            EditorChoiceChip(
                                label = ratio.label.substringBefore(' '),
                                selected = editor.aspectRatio == ratio,
                                enabled = !isExporting,
                                onClick = { onUpdateEditor { it.copy(aspectRatio = ratio) } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))
                    CompactFileNameField(
                        value = editor.outputName,
                        onValueChange = { name ->
                            if (!isExporting) {
                                onUpdateEditor { it.copy(outputName = name) }
                            }
                        },
                        label = "Nombre del archivo MP4",
                        placeholder = "carrusel_editado"
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = Color(0xFF3F121D),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFFFF5A79).copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = errorMessage,
                            fontSize = 12.sp,
                            color = Color(0xFFFFD6E0),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Sticky bottom export bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClipSaverPalette.SheetDark)
            ) {
                HorizontalDivider(thickness = 1.dp, color = ClipSaverPalette.DividerSubtle)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (isExporting) {
                        Surface(
                            color = ClipSaverPalette.Crimson.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ClipSaverPalette.Crimson.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Exportando MP4 (${SlideshowMath.formatSeconds(totalSec)})...",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    } else {
                        CrimsonGradientButton(
                            text = "Exportar video MP4 (${SlideshowMath.formatSeconds(totalSec)})",
                            iconRes = R.drawable.ic_video,
                            enabled = editor.slides.isNotEmpty(),
                            onClick = {
                                isPlaying = false
                                previewPlayer?.pause()
                                onExport()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideImage(source: String, contentDescription: String) {
    val model: Any = remember(source) {
        when {
            source.startsWith("http://", true) || source.startsWith("https://", true) -> source
            source.startsWith("content://", true) || source.startsWith("file://", true) -> Uri.parse(source)
            else -> File(source)
        }
    }
    AsyncImage(
        model = model,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun EditorCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = ClipSaverPalette.CardDark,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, ClipSaverPalette.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ClipSaverPalette.TextPrimary
            )
            content()
        }
    }
}

@Composable
private fun SegmentedTimelineBar(
    ranges: List<SlideTimeRange>,
    totalSec: Float,
    activeIndex: Int,
    onSelectRange: (SlideTimeRange) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ClipSaverPalette.FieldBg)
            .border(1.dp, ClipSaverPalette.FieldBorder, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        ranges.forEachIndexed { idx, range ->
            val weight = (range.durationSec / totalSec.coerceAtLeast(0.5f)).coerceAtLeast(0.05f)
            val isActive = idx == activeIndex
            val bgColor by animateColorAsState(
                targetValue = when {
                    isActive -> ClipSaverPalette.Crimson
                    idx % 2 == 0 -> Color(0xFF2B2D35)
                    else -> Color(0xFF233036)
                },
                animationSpec = tween(160),
                label = "timelineSegBg"
            )
            Box(
                modifier = Modifier
                    .weight(weight)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(7.dp))
                    .background(bgColor)
                    .clickable { onSelectRange(range) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${idx + 1}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) Color.White else ClipSaverPalette.TextPrimary.copy(alpha = 0.8f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SlideRowCard(
    index: Int,
    totalSlides: Int,
    slide: EditableSlide,
    range: SlideTimeRange?,
    isActive: Boolean,
    enabled: Boolean,
    onTapPreview: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onDurationChange: (Float) -> Unit
) {
    val borderColor = if (isActive) ClipSaverPalette.Crimson else ClipSaverPalette.DividerSubtle
    Surface(
        color = ClipSaverPalette.FieldBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isActive) 1.3.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 60.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black)
                        .clickable { onTapPreview() }
                ) {
                    SlideImage(slide.imageSource, "Foto ${index + 1}")
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Foto ${index + 1}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ClipSaverPalette.TextPrimary
                    )
                    if (range != null) {
                        Text(
                            text = "Aparece en ${SlideshowMath.formatSeconds(range.startSec)} → ${SlideshowMath.formatSeconds(range.endSec)}",
                            fontSize = 11.sp,
                            color = ClipSaverPalette.CyanAccent.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Duración: ${SlideshowMath.formatSeconds(slide.durationSec)}",
                        fontSize = 11.sp,
                        color = ClipSaverPalette.TextSecondary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = enabled && index > 0,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = "Subir foto",
                            tint = if (index > 0) ClipSaverPalette.TextPrimary else ClipSaverPalette.TextSecondary.copy(alpha = 0.35f),
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(-90f)
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = enabled && index < totalSlides - 1,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = "Bajar foto",
                            tint = if (index < totalSlides - 1) ClipSaverPalette.TextPrimary else ClipSaverPalette.TextSecondary.copy(alpha = 0.35f),
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(90f)
                        )
                    }
                    if (totalSlides > 1) {
                        IconButton(
                            onClick = onRemove,
                            enabled = enabled,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Quitar foto",
                                tint = Color(0xFFFF7A96),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StepChip(
                    label = "-0.5s",
                    enabled = enabled && slide.durationSec > SlideshowMath.MIN_SLIDE_SEC,
                    onClick = { onDurationChange(slide.durationSec - 0.5f) }
                )
                Slider(
                    value = slide.durationSec.coerceIn(0.5f, 20f),
                    onValueChange = { onDurationChange(SlideshowMath.roundToTenth(it)) },
                    valueRange = 0.5f..20f,
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = ClipSaverPalette.CrimsonGradStart,
                        activeTrackColor = ClipSaverPalette.Crimson,
                        inactiveTrackColor = ClipSaverPalette.TrackDark
                    ),
                    modifier = Modifier.weight(1f)
                )
                StepChip(
                    label = "+0.5s",
                    enabled = enabled && slide.durationSec < 20f,
                    onClick = { onDurationChange(slide.durationSec + 0.5f) }
                )
            }
        }
    }
}

@Composable
private fun StepChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = ClipSaverPalette.ChipUnselectedBg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) ClipSaverPalette.TextPrimary else ClipSaverPalette.TextSecondary.copy(alpha = 0.4f)
        )
    }
}

@Composable
private fun EditorChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) ClipSaverPalette.Crimson.copy(alpha = 0.18f) else ClipSaverPalette.ChipUnselectedBg,
        animationSpec = tween(160),
        label = "choiceBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) ClipSaverPalette.Crimson else ClipSaverPalette.ChipUnselectedBorder,
        animationSpec = tween(160),
        label = "choiceBorder"
    )
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) ClipSaverPalette.CrimsonSoftText else ClipSaverPalette.TextPrimary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
