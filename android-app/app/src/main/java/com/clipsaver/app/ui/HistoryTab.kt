package com.clipsaver.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.clipsaver.app.R
import com.clipsaver.app.model.DownloadRecord
import com.clipsaver.app.model.HistoryFilter
import com.clipsaver.app.model.PlatformFilter
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.util.UrlUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryTab(
    history: List<DownloadRecord>,
    searchQuery: String,
    filter: HistoryFilter,
    platformFilter: PlatformFilter,
    selectedIds: Set<String>,
    onSearchChanged: (String) -> Unit,
    onFilterChanged: (HistoryFilter) -> Unit,
    onPlatformFilterChanged: (PlatformFilter) -> Unit,
    onToggleSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelected: (Boolean) -> Unit,
    onPlayItem: (DownloadRecord) -> Unit,
    onEditPhotoVideo: (DownloadRecord) -> Unit = {},
    onDeleteItem: (String, Boolean) -> Unit,
    onClearAll: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val dateFormatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    var pendingDelete by remember { mutableStateOf<DownloadRecord?>(null) }
    var showMultiDeleteConfirm by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val inMultiSelect = selectedIds.isNotEmpty()

    val filteredHistory = remember(history, searchQuery, filter, platformFilter) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        history.filter { record ->
            val matchesType = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.VIDEO -> !record.isAudio && !record.isPhoto
                HistoryFilter.AUDIO -> record.isAudio
                HistoryFilter.PHOTO -> record.isPhoto
            }
            val matchesPlatform = when (platformFilter) {
                PlatformFilter.ALL -> true
                PlatformFilter.TIKTOK -> record.platform.equals("TikTok", ignoreCase = true)
                PlatformFilter.INSTAGRAM -> record.platform.equals("Instagram", ignoreCase = true)
                PlatformFilter.X -> record.platform.equals("X", ignoreCase = true)
                PlatformFilter.OTHER -> record.platform !in setOf("TikTok", "Instagram", "X")
            }
            val matchesQuery = q.isEmpty() ||
                record.title.lowercase(Locale.ROOT).contains(q) ||
                record.resolution.lowercase(Locale.ROOT).contains(q) ||
                record.author.lowercase(Locale.ROOT).contains(q)
            matchesType && matchesPlatform && matchesQuery
        }
    }

    if (history.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_video),
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Aún no hay descargas",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Tus videos, audios y carruseles aparecerán aquí con visor integrado.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (inMultiSelect) {
            Surface(
                color = ClipSaverPalette.Crimson.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClearSelection) {
                        Icon(Icons.Default.Close, contentDescription = "Cancelar selección")
                    }
                    Text(
                        text = "${selectedIds.size} seleccionado(s)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            val uris = history
                                .filter { it.id in selectedIds && it.fileExists }
                                .flatMap { if (it.slideUriStrings.isNotEmpty()) it.slideUriStrings else listOf(it.uriString) }
                                .map { Uri.parse(it) }
                            if (uris.isNotEmpty()) {
                                runCatching {
                                    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                        type = "*/*"
                                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Compartir archivos"))
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Compartir selección")
                    }
                    IconButton(onClick = { showMultiDeleteConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Borrar selección")
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChanged,
                    placeholder = { Text("Buscar en el historial...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChanged("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpiar")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = filter == HistoryFilter.ALL, onClick = { onFilterChanged(HistoryFilter.ALL) }, label = { Text("Todos") })
                        FilterChip(selected = filter == HistoryFilter.VIDEO, onClick = { onFilterChanged(HistoryFilter.VIDEO) }, label = { Text("Videos") })
                        FilterChip(selected = filter == HistoryFilter.AUDIO, onClick = { onFilterChanged(HistoryFilter.AUDIO) }, label = { Text("Audio") })
                        FilterChip(selected = filter == HistoryFilter.PHOTO, onClick = { onFilterChanged(HistoryFilter.PHOTO) }, label = { Text("Fotos") })
                    }
                    IconButton(onClick = { showClearConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Limpiar historial")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PlatformFilter.entries.forEach { pf ->
                        FilterChip(
                            selected = platformFilter == pf,
                            onClick = { onPlatformFilterChanged(pf) },
                            label = { Text(pf.label) }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(filteredHistory, key = { it.id }) { record ->
                val isSelected = record.id in selectedIds
                val thumbModel: Any? = record.localThumbPath?.takeIf { File(it).exists() }?.let { File(it) }
                    ?: record.thumbnailUrl

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            ClipSaverPalette.Crimson.copy(alpha = 0.14f)
                        } else MaterialTheme.colorScheme.surface
                    ),
                    border = if (isSelected) BorderStroke(1.5.dp, ClipSaverPalette.Crimson) else null,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.combinedClickable(
                        onClick = {
                            if (inMultiSelect) onToggleSelect(record.id)
                            else if (record.fileExists) onPlayItem(record)
                        },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleSelect(record.id)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 76.dp, height = 52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumbModel != null) {
                                    AsyncImage(
                                        model = thumbModel,
                                        contentDescription = record.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(
                                            when {
                                                record.isPhoto -> R.drawable.ic_image
                                                record.isAudio -> R.drawable.ic_audio
                                                else -> R.drawable.ic_video
                                            }
                                        ),
                                        contentDescription = null,
                                        tint = ClipSaverPalette.Crimson
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(ClipSaverPalette.Crimson.copy(alpha = 0.55f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White)
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = record.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = record.resolution,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    if (record.platform.isNotBlank()) {
                                        Text(
                                            text = record.platform,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ClipSaverPalette.CyanAccent
                                        )
                                    }
                                    Text(
                                        text = UrlUtils.formatBytes(record.sizeBytes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = dateFormatter.format(Date(record.timestampMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!record.fileExists) {
                            Text(
                                text = "Archivo movido o eliminado de la galería",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        if (!inMultiSelect) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { onPlayItem(record) }, enabled = record.fileExists) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (record.isPhoto) "Ver fotos" else "Reproducir")
                                }
                                if (record.isPhoto && record.fileExists) {
                                    TextButton(onClick = { onEditPhotoVideo(record) }) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_video),
                                            contentDescription = null,
                                            tint = ClipSaverPalette.CrimsonGradStart,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Video", color = ClipSaverPalette.CrimsonGradStart)
                                    }
                                }
                                TextButton(
                                    onClick = { shareMediaRecord(context, record) },
                                    enabled = record.fileExists
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Compartir")
                                }
                                IconButton(onClick = { pendingDelete = record }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Eliminar",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Eliminar elemento") },
            text = { Text("¿Deseas quitar \"${item.title}\" solo del historial o también borrarlo de la galería?") },
            dismissButton = {
                TextButton(onClick = { onDeleteItem(item.id, false); pendingDelete = null }) { Text("Solo historial") }
            },
            confirmButton = {
                Button(onClick = { onDeleteItem(item.id, true); pendingDelete = null }) { Text("Borrar archivo") }
            }
        )
    }

    if (showMultiDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showMultiDeleteConfirm = false },
            title = { Text("Eliminar ${selectedIds.size} elemento(s)") },
            text = { Text("¿Solo del historial o también borrar los archivos de la galería?") },
            dismissButton = {
                TextButton(onClick = { onDeleteSelected(false); showMultiDeleteConfirm = false }) { Text("Solo historial") }
            },
            confirmButton = {
                Button(onClick = { onDeleteSelected(true); showMultiDeleteConfirm = false }) { Text("Borrar archivos") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Limpiar historial") },
            text = { Text("Se borrará la lista del historial. Los archivos guardados en tu galería permanecerán intactos.") },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancelar") }
            },
            confirmButton = {
                Button(onClick = { onClearAll(); showClearConfirm = false }) { Text("Limpiar") }
            }
        )
    }
}

private fun shareMediaRecord(context: Context, record: DownloadRecord) {
    runCatching {
        if (record.isPhoto && record.slideUriStrings.size > 1) {
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(record.slideUriStrings.map { Uri.parse(it) }))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Compartir fotos"))
        } else {
            val mime = when {
                record.isPhoto -> "image/*"
                record.isAudio -> "audio/*"
                else -> "video/*"
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, Uri.parse(record.uriString))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Compartir archivo"))
        }
    }.onFailure {
        Toast.makeText(context, "No se pudo compartir el archivo.", Toast.LENGTH_SHORT).show()
    }
}
