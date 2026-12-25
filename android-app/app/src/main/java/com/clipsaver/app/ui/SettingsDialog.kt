package com.clipsaver.app.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.clipsaver.app.R
import com.clipsaver.app.model.AppThemeMode
import com.clipsaver.app.model.BackendConnectionStatus
import com.clipsaver.app.model.EngineMode
import com.clipsaver.app.model.FileNameTemplate
import com.clipsaver.app.model.UiState
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.util.UrlUtils

@Composable
fun SettingsDialog(
    state: UiState,
    onDismiss: () -> Unit,
    onEngineModeChanged: (EngineMode) -> Unit,
    onUpdateYtDlp: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenAppUpdate: () -> Unit = {},
    onImportCookies: () -> Unit,
    onClearCookies: () -> Unit,
    onFileNameTemplateChanged: (FileNameTemplate) -> Unit,
    onAppLockChanged: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onThemeModeChanged: (AppThemeMode) -> Unit,
    onDynamicColorChanged: (Boolean) -> Unit,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onSaveBackend: (String, String) -> Unit,
    onTestBackend: (String, String) -> Unit,
    onClearApiKey: () -> Unit,
    onDiscoverLan: ((String) -> Unit) -> Unit
) {
    var draftUrl by remember(state.backendUrl) { mutableStateOf(state.backendUrl) }
    var draftApiKey by remember(state.apiKey) { mutableStateOf(state.apiKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajustes de Clip Saver") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Actualización de la app", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Versión instalada: v${state.appUpdate.installedVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        state.appUpdate.info?.takeIf { it.hasUpdate }?.let { upd ->
                            Text(
                                text = "¡Disponible v${upd.latestVersion}!",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ClipSaverPalette.SuccessGreen
                            )
                        }
                    }
                    OutlinedButton(onClick = onOpenAppUpdate) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.appUpdate.info?.hasUpdate == true) "Actualizar" else "Buscar")
                    }
                }

                HorizontalDivider(color = ClipSaverPalette.DividerSubtle)

                Text("Motor de descarga", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.engineMode == EngineMode.LOCAL_DEVICE,
                        onClick = { onEngineModeChanged(EngineMode.LOCAL_DEVICE) },
                        label = { Text("En el teléfono") }
                    )
                    FilterChip(
                        selected = state.engineMode == EngineMode.REMOTE_SERVER,
                        onClick = { onEngineModeChanged(EngineMode.REMOTE_SERVER) },
                        label = { Text("Servidor remoto") }
                    )
                }

                if (state.engineMode == EngineMode.LOCAL_DEVICE) {
                    Text(
                        text = "Motor yt-dlp + FFmpeg: ${state.ytDlpVersion ?: "listo al primer uso"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onUpdateYtDlp,
                            enabled = !state.isUpdatingYtDlp,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isUpdatingYtDlp) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Actualizar")
                            }
                        }
                        OutlinedButton(
                            onClick = onCheckUpdates,
                            enabled = !state.isCheckingUpdate,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (state.isCheckingUpdate) "Buscando..." else "Ver versión")
                        }
                    }
                    state.updateCheckMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.labelSmall, color = ClipSaverPalette.CyanAccent)
                    }

                    // Cookies import
                    Text("Sesión (cookies.txt opcional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (state.hasUserCookies) "Archivo cookies.txt activo" else "Sin cookies importadas",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onImportCookies, modifier = Modifier.weight(1f)) {
                            Text(if (state.hasUserCookies) "Reemplazar" else "Importar")
                        }
                        if (state.hasUserCookies) {
                            TextButton(onClick = onClearCookies) { Text("Quitar") }
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { onDiscoverLan { draftUrl = it } },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.isDiscoveringLan
                    ) {
                        if (state.isDiscoveringLan) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Buscando en Wi-Fi...")
                        } else {
                            Icon(painterResource(R.drawable.ic_wifi), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Buscar en Wi-Fi")
                        }
                    }
                    OutlinedTextField(
                        value = draftUrl,
                        onValueChange = { draftUrl = it },
                        label = { Text("URL del servidor") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftApiKey,
                        onValueChange = { draftApiKey = it },
                        label = { Text("API Key (cifrada con Keystore)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        trailingIcon = {
                            if (draftApiKey.isNotEmpty() || state.apiKey.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        draftApiKey = ""
                                        onClearApiKey()
                                    }
                                ) { Text("Borrar") }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Solo HTTPS permitido para servidores remotos (HTTP solo en localhost).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { onTestBackend(draftUrl, draftApiKey) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Probar conexión") }

                    when (val st = state.backendStatus) {
                        is BackendConnectionStatus.Connected -> Text(st.message, style = MaterialTheme.typography.bodySmall, color = ClipSaverPalette.SuccessGreen)
                        is BackendConnectionStatus.Error -> Text(st.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        else -> Unit
                    }
                }

                HorizontalDivider(color = ClipSaverPalette.DividerSubtle)

                // File naming template
                Text("Plantilla de nombre", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FileNameTemplate.entries.forEach { tmpl ->
                        FilterChip(
                            selected = state.fileNameTemplate == tmpl,
                            onClick = { onFileNameTemplateChanged(tmpl) },
                            label = { Text(tmpl.label) }
                        )
                    }
                }

                // Destination folder
                Text("Carpeta de destino", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (state.customFolderUri != null) "Carpeta personalizada activa" else "Galería (Movies / Music / Pictures)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickFolder, modifier = Modifier.weight(1f)) {
                        Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Elegir")
                    }
                    if (state.customFolderUri != null) {
                        TextButton(onClick = onResetFolder) { Text("Galería") }
                    }
                }

                // Privacy & cache
                HorizontalDivider(color = ClipSaverPalette.DividerSubtle)
                Text("Privacidad y almacenamiento", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bloquear app con huella / PIN", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = state.appLockEnabled, onCheckedChange = onAppLockChanged)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Caché temporal: ${UrlUtils.formatBytes(state.cacheSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onClearCache) { Text("Borrar") }
                }

                // Appearance
                HorizontalDivider(color = ClipSaverPalette.DividerSubtle)
                Text("Apariencia", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = state.themeMode == AppThemeMode.DARK,
                        onClick = { onThemeModeChanged(AppThemeMode.DARK) },
                        label = { Text("Oscuro") }
                    )
                    FilterChip(
                        selected = state.themeMode == AppThemeMode.SYSTEM,
                        onClick = { onThemeModeChanged(AppThemeMode.SYSTEM) },
                        label = { Text("Sistema") }
                    )
                    FilterChip(
                        selected = state.themeMode == AppThemeMode.LIGHT,
                        onClick = { onThemeModeChanged(AppThemeMode.LIGHT) },
                        label = { Text("Claro") }
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Colores Material You", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = state.useDynamicColor, onCheckedChange = onDynamicColorChanged)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (state.engineMode == EngineMode.REMOTE_SERVER) {
                        onSaveBackend(draftUrl, draftApiKey)
                    } else onDismiss()
                }
            ) { Text("Listo") }
        }
    )
}
