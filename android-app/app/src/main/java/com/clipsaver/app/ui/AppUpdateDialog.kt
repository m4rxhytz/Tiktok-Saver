package com.clipsaver.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.clipsaver.app.R
import com.clipsaver.app.data.AppUpdater
import com.clipsaver.app.model.AppUpdateInstallPhase
import com.clipsaver.app.model.AppUpdateState
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.ui.components.CrimsonGradientButton
import com.clipsaver.app.util.UrlUtils

@Composable
fun AppUpdateDialog(
    updateState: AppUpdateState,
    onDismiss: () -> Unit,
    onCheckAgain: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onInstallCached: () -> Unit,
    onSaveToDownloads: () -> Unit
) {
    val context = LocalContext.current
    val info = updateState.info
    val highlights = remember(info?.releaseNotes) {
        AppUpdater.parseReleaseHighlights(info?.releaseNotes.orEmpty())
    }
    val hasUpdate = info?.hasUpdate == true

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = ClipSaverPalette.CardDark,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, ClipSaverPalette.CardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = null,
                        tint = ClipSaverPalette.CrimsonGradStart,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Actualización de la app",
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = ClipSaverPalette.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = if (hasUpdate) ClipSaverPalette.Crimson.copy(alpha = 0.18f) else ClipSaverPalette.ChipUnselectedBg,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (hasUpdate) ClipSaverPalette.Crimson.copy(alpha = 0.45f) else ClipSaverPalette.ChipUnselectedBorder)
                    ) {
                        Text(
                            text = "v${updateState.installedVersion}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasUpdate) ClipSaverPalette.CrimsonSoftText else ClipSaverPalette.TextSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cerrar",
                            tint = ClipSaverPalette.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Version comparison card
                Surface(
                    color = ClipSaverPalette.FieldBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ClipSaverPalette.DividerSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Instalada", fontSize = 11.sp, color = ClipSaverPalette.TextSecondary)
                                Text("v${updateState.installedVersion}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ClipSaverPalette.TextPrimary)
                            }
                            if (info != null) {
                                Text("→", fontSize = 16.sp, color = ClipSaverPalette.TextSecondary)
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("Última en GitHub", fontSize = 11.sp, color = ClipSaverPalette.TextSecondary)
                                    Text(
                                        text = "v${info.latestVersion}",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (hasUpdate) ClipSaverPalette.SuccessGreen else ClipSaverPalette.TextPrimary
                                    )
                                }
                            }
                        }
                        if (info != null && hasUpdate && info.apkSizeBytes > 0L) {
                            HorizontalDivider(thickness = 1.dp, color = ClipSaverPalette.DividerSubtle)
                            Text(
                                text = "${info.apkName} · ${UrlUtils.formatBytes(info.apkSizeBytes)}",
                                fontSize = 11.5.sp,
                                color = ClipSaverPalette.TextSecondary
                            )
                        }
                    }
                }

                // Release highlights
                if (highlights.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .clip(RoundedCornerShape(12.dp))
                            .background(ClipSaverPalette.FieldBg)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (hasUpdate) "Novedades en v${info?.latestVersion}" else "Notas de la versión actual",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ClipSaverPalette.TextPrimary
                        )
                        highlights.forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("•", fontSize = 12.sp, color = ClipSaverPalette.CrimsonGradStart)
                                Text(line, fontSize = 11.5.sp, lineHeight = 16.sp, color = ClipSaverPalette.TextSecondary)
                            }
                        }
                    }
                }

                // Checking / Downloading progress
                when (updateState.phase) {
                    AppUpdateInstallPhase.CHECKING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = ClipSaverPalette.CrimsonGradStart
                            )
                            Text("Comprobando la última versión en GitHub...", fontSize = 12.5.sp, color = ClipSaverPalette.TextSecondary)
                        }
                    }

                    AppUpdateInstallPhase.DOWNLOADING -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val pct = updateState.downloadPercent
                            if (pct != null && pct in 0..100) {
                                LinearProgressIndicator(
                                    progress = { pct / 100f },
                                    color = ClipSaverPalette.CrimsonGradStart,
                                    trackColor = ClipSaverPalette.TrackDark,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            } else {
                                LinearProgressIndicator(
                                    color = ClipSaverPalette.CrimsonGradStart,
                                    trackColor = ClipSaverPalette.TrackDark,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val sizeInfo = if (updateState.totalBytes > 0L) {
                                    "${UrlUtils.formatBytes(updateState.downloadedBytes)} / ${UrlUtils.formatBytes(updateState.totalBytes)}"
                                } else {
                                    UrlUtils.formatBytes(updateState.downloadedBytes)
                                }
                                Text(
                                    text = "${pct?.let { "$it% · " }.orEmpty()}$sizeInfo",
                                    fontSize = 11.5.sp,
                                    color = ClipSaverPalette.TextSecondary
                                )
                                Text(
                                    text = "Cancelar",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ClipSaverPalette.CrimsonGradStart,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onCancelDownload() }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    else -> Unit
                }

                // Status / error banners
                updateState.statusMessage?.let { msg ->
                    if (updateState.phase != AppUpdateInstallPhase.CHECKING && updateState.phase != AppUpdateInstallPhase.DOWNLOADING) {
                        val isWarning = updateState.phase == AppUpdateInstallPhase.NEEDS_PERMISSION
                        val accent = if (isWarning) Color(0xFFF59E0B) else ClipSaverPalette.SuccessGreen
                        Surface(
                            color = accent.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isWarning) Icons.Default.Warning else Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(msg, fontSize = 12.sp, color = ClipSaverPalette.TextPrimary)
                            }
                        }
                    }
                }

                updateState.errorMessage?.let { err ->
                    Surface(
                        color = Color(0xFF3F121D),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFFFF5A79).copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = err,
                            fontSize = 12.sp,
                            color = Color(0xFFFFD6E0),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp)
                        )
                    }
                }

                // Primary action button
                when {
                    updateState.phase == AppUpdateInstallPhase.DOWNLOADING -> Unit

                    updateState.phase == AppUpdateInstallPhase.NEEDS_PERMISSION -> {
                        CrimsonGradientButton(
                            text = "Permitir instalar apps",
                            iconRes = R.drawable.ic_download,
                            onClick = onOpenPermissionSettings
                        )
                        Surface(
                            color = ClipSaverPalette.ChipUnselectedBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ClipSaverPalette.ChipUnselectedBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onInstallCached() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Ya lo permití, instalar ahora",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ClipSaverPalette.TextPrimary
                                )
                            }
                        }
                    }

                    hasUpdate && updateState.cachedApkFileName != null -> {
                        CrimsonGradientButton(
                            text = "Instalar actualización ahora",
                            iconRes = R.drawable.ic_download,
                            enabled = updateState.phase != AppUpdateInstallPhase.INSTALLING,
                            onClick = onInstallCached
                        )
                    }

                    hasUpdate -> {
                        CrimsonGradientButton(
                            text = "Descargar e instalar ahora",
                            iconRes = R.drawable.ic_download,
                            enabled = updateState.phase != AppUpdateInstallPhase.CHECKING &&
                                updateState.phase != AppUpdateInstallPhase.INSTALLING,
                            onClick = onDownloadAndInstall
                        )
                    }

                    else -> {
                        CrimsonGradientButton(
                            text = if (updateState.phase == AppUpdateInstallPhase.CHECKING) "Buscando..." else "Buscar actualizaciones",
                            iconRes = R.drawable.ic_refresh,
                            enabled = updateState.phase != AppUpdateInstallPhase.CHECKING,
                            onClick = onCheckAgain
                        )
                    }
                }

                // Secondary actions: save cached APK to Downloads & open GitHub
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (updateState.cachedApkFileName != null) {
                        TextButton(onClick = onSaveToDownloads) {
                            Icon(
                                painter = painterResource(R.drawable.ic_folder),
                                contentDescription = null,
                                tint = ClipSaverPalette.CyanAccent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Guardar en Descargas", fontSize = 12.sp, color = ClipSaverPalette.CyanAccent)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    val releaseUrl = info?.releaseUrl ?: "https://github.com/${AppUpdater.GITHUB_REPO}/releases/latest"
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)))
                            }
                        }
                    ) {
                        Text("Abrir en GitHub", fontSize = 12.sp, color = ClipSaverPalette.TextSecondary)
                    }
                }
            }
        }
    }
}
