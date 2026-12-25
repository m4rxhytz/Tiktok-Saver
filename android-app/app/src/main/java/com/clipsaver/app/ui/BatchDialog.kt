package com.clipsaver.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.clipsaver.app.R
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.util.UrlUtils

@Composable
fun BatchDownloadDialog(
    onDismiss: () -> Unit,
    onEnqueueBatch: (String, Boolean, Int) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var audioOnly by remember { mutableStateOf(false) }
    var maxItems by remember { mutableIntStateOf(20) }

    val detectedCount = remember(text) {
        text.lineSequence()
            .mapNotNull { UrlUtils.extractFirstUrl(it) }
            .distinctBy { UrlUtils.normalizeUrlForComparison(it) }
            .count()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Descarga por lotes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pega varios enlaces (uno por línea). Se agregarán a la cola persistente.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("https://vt.tiktok.com/...\nhttps://www.instagram.com/...") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$detectedCount enlace(s) detectado(s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (detectedCount > 0) ClipSaverPalette.CyanAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            val pasted = clipboard.getText()?.text.orEmpty()
                            if (pasted.isNotBlank()) {
                                text = if (text.isBlank()) pasted else "$text\n$pasted"
                            }
                        }
                    ) {
                        Icon(painterResource(R.drawable.ic_paste), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pegar")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !audioOnly,
                        onClick = { audioOnly = false },
                        label = { Text("Video Full HD") }
                    )
                    FilterChip(
                        selected = audioOnly,
                        onClick = { audioOnly = true },
                        label = { Text("Solo audio MP3") }
                    )
                }
                Text("Límite por lote", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5 to "5", 10 to "10", 20 to "20", 0 to "Todos").forEach { (value, label) ->
                        FilterChip(
                            selected = maxItems == value,
                            onClick = { maxItems = value },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
        confirmButton = {
            Button(
                onClick = { onEnqueueBatch(text, audioOnly, maxItems) },
                enabled = detectedCount > 0,
                colors = ButtonDefaults.buttonColors(containerColor = ClipSaverPalette.Crimson, contentColor = Color.White)
            ) {
                Text("Descargar lote")
            }
        }
    )
}
