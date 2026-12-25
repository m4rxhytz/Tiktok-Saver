package com.clipsaver.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clipsaver.app.R
import com.clipsaver.app.model.AppTab
import com.clipsaver.app.model.EngineMode
import com.clipsaver.app.ui.components.ClipSaverPalette
import com.clipsaver.app.ui.components.CrimsonGradientButton
import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.launch

private val NavBarBg = Color(0xFF141416)
private val HairlineColor = Color(0xFF232428)

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestBiometricUnlock: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Lock screen when optional biometric / PIN protection is enabled
    if (state.appLockEnabled && !state.isAppUnlocked) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ClipSaverPalette.BgObsidian)
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Clip Saver", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = ClipSaverPalette.TextPrimary)
                Text("La app está bloqueada para proteger tu historial.", fontSize = 13.5.sp, color = ClipSaverPalette.TextSecondary)
                CrimsonGradientButton(
                    text = "Desbloquear con huella / PIN",
                    iconRes = R.drawable.ic_download,
                    onClick = onRequestBiometricUnlock
                )
            }
        }
        return
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkClipboardText(clipboard.getText()?.text)
                viewModel.onAppResumedForUpdate()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingDownloadAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        pendingDownloadAction?.invoke()
        pendingDownloadAction = null
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "Sin permiso de almacenamiento, se guardará en la carpeta de la app.", Toast.LENGTH_SHORT).show()
        }
        pendingDownloadAction?.invoke()
        pendingDownloadAction = null
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.setCustomFolderUri(uri.toString())
        }
    }

    val cookiesPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCookiesFromUri(uri)
        }
    }

    fun runWithPermissions(action: () -> Unit) {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED -> {
                pendingDownloadAction = action
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED -> {
                pendingDownloadAction = action
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }

            else -> action()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Clip Saver", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        if (state.engineMode == EngineMode.LOCAL_DEVICE) "v3.2.0 · Motor local sin PC" else "v3.2.0 · Servidor remoto",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(color = HairlineColor)
                Spacer(Modifier.height(8.dp))

                NavigationDrawerItem(
                    label = { Text("Inicio") },
                    selected = state.selectedTab == AppTab.DOWNLOAD,
                    onClick = { viewModel.selectTab(AppTab.DOWNLOAD); scope.launch { drawerState.close() } },
                    icon = { Icon(painterResource(R.drawable.ic_home), contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Descarga por lotes") },
                    selected = false,
                    onClick = { viewModel.openBatchDialog(); scope.launch { drawerState.close() } },
                    icon = { Icon(painterResource(R.drawable.ic_queue), contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text(if (state.history.isEmpty()) "Historial" else "Historial (${state.history.size})") },
                    selected = state.selectedTab == AppTab.HISTORY,
                    onClick = { viewModel.selectTab(AppTab.HISTORY); scope.launch { drawerState.close() } },
                    icon = { Icon(painterResource(R.drawable.ic_history_circle), contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = HairlineColor)
                NavigationDrawerItem(
                    label = { Text(if (state.isUpdatingYtDlp) "Actualizando yt-dlp..." else "Actualizar motor yt-dlp") },
                    selected = false,
                    onClick = { viewModel.updateLocalYtDlp(); scope.launch { drawerState.close() } },
                    icon = {
                        if (state.isUpdatingYtDlp) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(painterResource(R.drawable.ic_refresh), contentDescription = null)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = {
                        Text(
                            if (state.appUpdate.info?.hasUpdate == true) {
                                "Actualizar app (v${state.appUpdate.info?.latestVersion})"
                            } else {
                                "Actualizaciones de la app"
                            }
                        )
                    },
                    selected = false,
                    onClick = { viewModel.openAppUpdateDialog(); scope.launch { drawerState.close() } },
                    icon = {
                        Box {
                            Icon(painterResource(R.drawable.ic_download), contentDescription = null)
                            if (state.appUpdate.info?.hasUpdate == true) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .align(Alignment.TopEnd)
                                        .offset(x = 2.dp, y = (-1).dp)
                                        .clip(CircleShape)
                                        .background(ClipSaverPalette.Crimson)
                                )
                            }
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Carpeta de destino") },
                    selected = false,
                    onClick = { folderPickerLauncher.launch(null); scope.launch { drawerState.close() } },
                    icon = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Ajustes") },
                    selected = false,
                    onClick = { viewModel.openSettings(); scope.launch { drawerState.close() } },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                ClipSaverTopBar(
                    engineMode = state.engineMode,
                    hasAppUpdate = state.appUpdate.info?.hasUpdate == true,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onEngineClick = viewModel::openSettings
                )
            },
            bottomBar = {
                ClipSaverBottomBar(
                    selectedTab = state.selectedTab,
                    hasUnseenHistory = state.hasUnseenHistory,
                    onSelectTab = viewModel::selectTab
                )
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (state.selectedTab) {
                    AppTab.DOWNLOAD -> HomeTab(
                        state = state,
                        onUrlChanged = viewModel::onUrlChanged,
                        onClearUrl = viewModel::clearUrl,
                        onAcceptClipboard = viewModel::acceptClipboardSuggestion,
                        onDismissClipboard = viewModel::dismissClipboardSuggestion,
                        onDownloadClick = {
                            if (UrlUtils.isDirectVideoUrl(state.urlInput)) {
                                runWithPermissions { viewModel.analyzeOrDownload() }
                            } else viewModel.analyzeOrDownload()
                        },
                        onOpenBatch = viewModel::openBatchDialog,
                        onOpenAppUpdate = viewModel::openAppUpdateDialog,
                        onSelectFormat = viewModel::selectFormat,
                        onCustomFileNameChanged = viewModel::onCustomFileNameChanged,
                        onEmbedMetadataChanged = viewModel::onEmbedMetadataChanged,
                        onIncludeSubtitlesChanged = viewModel::onIncludeSubtitlesChanged,
                        onSubtitleLanguageChanged = viewModel::onSubtitleLanguageChanged,
                        onSeparateSrtChanged = viewModel::onSeparateSrtChanged,
                        onTrimStartChanged = viewModel::onTrimStartChanged,
                        onTrimEndChanged = viewModel::onTrimEndChanged,
                        onSaveThumbnail = { runWithPermissions { viewModel.saveThumbnail() } },
                        onEnqueueDownload = { runWithPermissions { viewModel.enqueueSelectedDownload() } },
                        onToggleCarouselSlide = viewModel::toggleCarouselSlide,
                        onSelectAllCarouselSlides = viewModel::selectAllCarouselSlides,
                        onPreviewCarouselSlide = viewModel::openPhotoViewer,
                        onSaveCarousel = { runWithPermissions { viewModel.saveSelectedCarouselImages() } },
                        onCancelCarouselSave = viewModel::cancelCarouselSave,
                        onRetryFailedCarousel = { runWithPermissions { viewModel.retryFailedCarouselSlides() } },
                        onEditCarouselVideo = viewModel::openSlideshowEditorFromCarousel,
                        onDownloadCarouselAudio = { runWithPermissions { viewModel.downloadCarouselAudio() } },
                        onRetryQueueItem = { id -> runWithPermissions { viewModel.retryQueueItem(id) } },
                        onCancelQueueItem = viewModel::cancelQueueItem,
                        onRemoveQueueItem = viewModel::removeQueueItem,
                        onClearFinishedQueue = viewModel::clearFinishedQueue,
                        onPlayHistoryItem = viewModel::openPlayer,
                        onGoToHistory = { viewModel.selectTab(AppTab.HISTORY) }
                    )

                    AppTab.HISTORY -> HistoryTab(
                        history = state.history,
                        searchQuery = state.historySearchQuery,
                        filter = state.historyFilter,
                        platformFilter = state.historyPlatformFilter,
                        selectedIds = state.selectedHistoryIds,
                        onSearchChanged = viewModel::onHistorySearchChanged,
                        onFilterChanged = viewModel::onHistoryFilterChanged,
                        onPlatformFilterChanged = viewModel::onHistoryPlatformFilterChanged,
                        onToggleSelect = viewModel::toggleHistorySelection,
                        onClearSelection = viewModel::clearHistorySelection,
                        onDeleteSelected = viewModel::deleteSelectedHistory,
                        onPlayItem = viewModel::openPlayer,
                        onEditPhotoVideo = viewModel::openSlideshowEditorFromHistory,
                        onDeleteItem = viewModel::deleteHistoryItem,
                        onClearAll = viewModel::clearHistory
                    )
                }
            }
        }
    }

    state.playingRecord?.let { record ->
        MediaPlayerDialog(record = record, onDismiss = viewModel::closePlayer)
    }

    state.viewingPhotoUris?.let { uris ->
        PhotoViewerDialog(
            uris = uris,
            initialIndex = state.viewingPhotoInitialIndex,
            title = state.viewingPhotoTitle,
            onDismiss = viewModel::closePhotoViewer
        )
    }

    state.slideshowEditor?.let { editor ->
        CarouselEditorDialog(
            editor = editor,
            isExporting = state.isConvertingCarouselVideo,
            errorMessage = state.errorMessage,
            onDismiss = viewModel::closeSlideshowEditor,
            onUpdateEditor = viewModel::updateSlideshowEditor,
            onUpdateSlideDuration = viewModel::updateSlideDuration,
            onMoveSlide = viewModel::moveSlide,
            onRemoveSlide = viewModel::removeSlide,
            onSetTargetTotal = viewModel::setTargetTotalDuration,
            onExport = { runWithPermissions { viewModel.exportEditedSlideshow() } }
        )
    }

    if (state.showBatchDialog) {
        BatchDownloadDialog(
            onDismiss = viewModel::closeBatchDialog,
            onEnqueueBatch = { text, audioOnly, maxItems ->
                runWithPermissions { viewModel.enqueueBatchUrls(text, audioOnly, maxItems) }
            }
        )
    }

    if (state.appUpdate.showDialog) {
        AppUpdateDialog(
            updateState = state.appUpdate,
            onDismiss = viewModel::closeAppUpdateDialog,
            onCheckAgain = { viewModel.checkForAppUpdate(silent = false) },
            onDownloadAndInstall = viewModel::startAppUpdateDownloadAndInstall,
            onCancelDownload = viewModel::cancelAppUpdateDownload,
            onOpenPermissionSettings = viewModel::openInstallPermissionSettings,
            onInstallCached = viewModel::installCachedAppUpdate,
            onSaveToDownloads = viewModel::saveCachedAppUpdateToDownloads
        )
    }

    if (state.showSettingsDialog) {
        SettingsDialog(
            state = state,
            onDismiss = viewModel::closeSettings,
            onEngineModeChanged = viewModel::setEngineMode,
            onUpdateYtDlp = viewModel::updateLocalYtDlp,
            onCheckUpdates = viewModel::checkForUpdates,
            onOpenAppUpdate = {
                viewModel.closeSettings()
                viewModel.openAppUpdateDialog()
            },
            onImportCookies = { cookiesPickerLauncher.launch(arrayOf("text/plain", "*/*")) },
            onClearCookies = viewModel::clearUserCookies,
            onFileNameTemplateChanged = viewModel::setFileNameTemplate,
            onAppLockChanged = viewModel::setAppLockEnabled,
            onClearCache = viewModel::clearTempCache,
            onThemeModeChanged = viewModel::setThemeMode,
            onDynamicColorChanged = viewModel::setUseDynamicColor,
            onPickFolder = { folderPickerLauncher.launch(null) },
            onResetFolder = { viewModel.setCustomFolderUri(null) },
            onSaveBackend = viewModel::saveBackendSettings,
            onTestBackend = viewModel::testBackendConnection,
            onClearApiKey = viewModel::clearApiKey,
            onDiscoverLan = viewModel::discoverServerOnLan
        )
    }
}

@Composable
private fun ClipSaverTopBar(
    engineMode: EngineMode,
    hasAppUpdate: Boolean = false,
    onMenuClick: () -> Unit,
    onEngineClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(modifier = Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMenuClick) {
                Box {
                    Icon(painterResource(R.drawable.ic_menu), contentDescription = "Menú", tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(24.dp))
                    if (hasAppUpdate) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-2).dp)
                                .clip(CircleShape)
                                .background(ClipSaverPalette.Crimson)
                        )
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            Text("Clip Saver", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                modifier = Modifier.padding(end = 8.dp).clickable { onEngineClick() }
            ) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(if (engineMode == EngineMode.LOCAL_DEVICE) ClipSaverPalette.SuccessGreen else ClipSaverPalette.CyanAccent))
                    Text(if (engineMode == EngineMode.LOCAL_DEVICE) "Local" else "Servidor", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = HairlineColor.copy(alpha = 0.8f))
    }
}

@Composable
private fun ClipSaverBottomBar(selectedTab: AppTab, hasUnseenHistory: Boolean, onSelectTab: (AppTab) -> Unit) {
    val isDark = MaterialTheme.colorScheme.background == ClipSaverPalette.BgObsidian
    Column(modifier = Modifier.fillMaxWidth().background(if (isDark) NavBarBg else MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
        HorizontalDivider(thickness = 1.dp, color = HairlineColor.copy(alpha = 0.9f))
        Row(modifier = Modifier.fillMaxWidth().height(62.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            BottomNavTabItem("Inicio", R.drawable.ic_home, selectedTab == AppTab.DOWNLOAD, false, { onSelectTab(AppTab.DOWNLOAD) }, Modifier.weight(1f))
            BottomNavTabItem("Historial", R.drawable.ic_history_circle, selectedTab == AppTab.HISTORY, hasUnseenHistory, { onSelectTab(AppTab.HISTORY) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BottomNavTabItem(label: String, iconRes: Int, selected: Boolean, showBadge: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tint = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier = modifier.fillMaxSize().clickable { onClick() }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box {
            Icon(painterResource(iconRes), contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
            if (showBadge) {
                Box(modifier = Modifier.size(8.dp).align(Alignment.TopEnd).offset(x = 2.dp, y = (-1).dp).clip(CircleShape).background(ClipSaverPalette.Crimson))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = tint)
    }
}
