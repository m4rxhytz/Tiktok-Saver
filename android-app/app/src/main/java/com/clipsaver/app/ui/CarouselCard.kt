package com.clipsaver.app.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clipsaver.app.R
import com.clipsaver.app.model.CarouselMetadata
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.ui.components.CompactFileNameField
import com.clipsaver.app.ui.components.CrimsonGradientButton
import com.clipsaver.app.ui.components.formatAuthorHandle

@Composable
fun CarouselCard(
    carousel: CarouselMetadata,
    customFileName: String,
    isSaving: Boolean,
    isConvertingVideo: Boolean,
    saveProgress: Pair<Int, Int>?,
    failedIndices: Set<Int>,
    onCustomFileNameChanged: (String) -> Unit,
    onToggleSlide: (Int) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onPreviewSlide: (Int) -> Unit,
    onSaveSelected: () -> Unit,
    onCancelSave: () -> Unit,
    onRetryFailed: () -> Unit,
    onEditCarouselVideo: () -> Unit,
    onDownloadAudio: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val selectedCount = carousel.slides.count { it.selected }
    val totalCount = carousel.slides.size
    val allSelected = selectedCount == totalCount

    Card(
        colors = CardDefaults.cardColors(containerColor = ClipSaverPalette.CardDark),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, ClipSaverPalette.CardBorder),
        modifier = Modifier.animateContentSize(animationSpec = tween(220))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = ClipSaverPalette.Crimson.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, ClipSaverPalette.Crimson.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_image),
                                contentDescription = null,
                                tint = ClipSaverPalette.CrimsonGradStart,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Carrusel de fotos",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ClipSaverPalette.CrimsonSoftText
                            )
                        }
                    }
                    Text(
                        text = if (totalCount == 1) "1 foto" else "$totalCount fotos",
                        fontSize = 12.sp,
                        color = ClipSaverPalette.TextSecondary
                    )
                }

                Surface(
                    color = ClipSaverPalette.ChipUnselectedBg,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder),
                    modifier = Modifier
                        .size(28.dp)
                        .clickable { onDismiss() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cerrar carrusel",
                            tint = ClipSaverPalette.TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = carousel.title,
                    fontSize = 14.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ClipSaverPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (carousel.author.isNotBlank()) {
                    Text(
                        text = formatAuthorHandle(carousel.author),
                        fontSize = 12.sp,
                        color = ClipSaverPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$selectedCount de $totalCount seleccionadas · toca foto para zoom",
                    fontSize = 11.5.sp,
                    color = ClipSaverPalette.TextSecondary
                )
                Text(
                    text = if (allSelected) "Ninguna" else "Todas",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ClipSaverPalette.CrimsonGradStart,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectAll(!allSelected)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                carousel.slides.forEach { slide ->
                    val isFailed = slide.index in failedIndices
                    val borderColor = when {
                        isFailed -> Color(0xFFFF5A79)
                        slide.selected -> ClipSaverPalette.Crimson
                        else -> ClipSaverPalette.CardBorder
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 136.dp, height = 188.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ClipSaverPalette.FieldBg)
                            .border(if (slide.selected || isFailed) 2.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
                            .clickable { onPreviewSlide(slide.index) }
                    ) {
                        AsyncImage(
                            model = slide.imageUrl,
                            contentDescription = "Foto ${slide.index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                    )
                                )
                        )
                        if (!slide.selected) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.42f))
                            )
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "${slide.index + 1}/$totalCount",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        // Independent selection checkbox top-right
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !isSaving) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleSlide(slide.index)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (slide.selected) ClipSaverPalette.Crimson
                                        else Color.Black.copy(alpha = 0.58f)
                                    )
                                    .border(
                                        width = 1.5.dp,
                                        color = if (slide.selected) Color.White.copy(alpha = 0.9f)
                                        else Color.White.copy(alpha = 0.55f),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (slide.selected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Seleccionada",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            CompactFileNameField(
                value = customFileName,
                onValueChange = onCustomFileNameChanged,
                label = "Nombre base de las fotos"
            )

            if (isSaving && saveProgress != null) {
                val (done, total) = saveProgress
                val fraction = if (total > 0) done.toFloat() / total.toFloat() else 0f
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = ClipSaverPalette.CrimsonGradStart,
                        trackColor = ClipSaverPalette.TrackDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Guardando foto $done de $total...",
                            fontSize = 11.5.sp,
                            color = ClipSaverPalette.TextSecondary
                        )
                        Text(
                            text = "Cancelar",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = ClipSaverPalette.CrimsonGradStart,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onCancelSave() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            CrimsonGradientButton(
                text = when {
                    isSaving -> "Guardando fotos..."
                    selectedCount == 1 -> "Guardar 1 foto"
                    else -> "Guardar $selectedCount fotos"
                },
                iconRes = R.drawable.ic_image,
                enabled = selectedCount > 0 && !isSaving && !isConvertingVideo,
                onClick = onSaveSelected
            )

            if (failedIndices.isNotEmpty() && !isSaving) {
                Surface(
                    color = Color(0xFF3F121D),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFFF5A79).copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onRetryFailed() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = null,
                            tint = Color(0xFFFF8DA3),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Reintentar ${failedIndices.size} fallida(s)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFFD6E0)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = ClipSaverPalette.ChipUnselectedBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = selectedCount > 0 && !isSaving && !isConvertingVideo) {
                            onEditCarouselVideo()
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isConvertingVideo) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = ClipSaverPalette.CrimsonGradStart
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_video),
                                contentDescription = null,
                                tint = ClipSaverPalette.CrimsonGradStart,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isConvertingVideo) "Exportando..." else "Editar video",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = ClipSaverPalette.TextPrimary
                        )
                    }
                }

                if (carousel.audioUrl != null || carousel.canTryYtDlpAudio) {
                    Surface(
                        color = ClipSaverPalette.ChipUnselectedBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onDownloadAudio() }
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
                                text = "Solo audio",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = ClipSaverPalette.TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
