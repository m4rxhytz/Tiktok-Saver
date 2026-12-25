package com.clipsaver.app.data

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import com.clipsaver.app.model.ApkAssetCandidate
import com.clipsaver.app.model.AppUpdateInfo
import com.clipsaver.app.service.UpdateInstallReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import kotlin.coroutines.coroutineContext

object AppUpdater {
    const val GITHUB_REPO = "m4rxhytz/Tiktok-Saver"
    const val RELEASES_LATEST_API = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
    const val CACHE_SUBDIR = "apk_updates"

    private const val MAX_APK_BYTES = 260L * 1024L * 1024L
    private const val MIN_APK_BYTES = 100_000L
    private const val MAX_REDIRECTS = 6

    // --- Pure JVM helpers (unit tested) ---

    fun compareSemver(a: String, b: String): Int {
        val pa = parseSemverParts(a)
        val pb = parseSemverParts(b)
        for (i in 0..2) {
            if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        }
        return 0
    }

    private fun parseSemverParts(raw: String): IntArray {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        val parts = cleaned.split('.')
        return IntArray(3) { idx ->
            parts.getOrNull(idx)?.toIntOrNull()?.takeIf { it >= 0 } ?: 0
        }
    }

    fun isAllowedUpdateUrl(urlString: String): Boolean {
        val trimmed = urlString.trim()
        if (trimmed.isEmpty()) return false
        return runCatching {
            val uri = URI(trimmed)
            if (!uri.scheme.equals("https", ignoreCase = true)) return@runCatching false
            val host = uri.host?.lowercase(Locale.US) ?: return@runCatching false
            val path = uri.path.orEmpty()
            when {
                host == "github.com" -> path.startsWith("/$GITHUB_REPO/releases/")
                host == "objects.githubusercontent.com" -> true
                host == "release-assets.githubusercontent.com" -> true
                host.endsWith(".githubusercontent.com") -> true
                else -> false
            }
        }.getOrDefault(false)
    }

    fun selectBestApkAsset(
        assets: List<ApkAssetCandidate>,
        supportedAbis: List<String>
    ): ApkAssetCandidate? {
        val apkAssets = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.startsWith("https://", ignoreCase = true)
        }
        if (apkAssets.isEmpty()) return null

        val abisLower = supportedAbis.map { it.lowercase(Locale.US) }
        if (abisLower.any { it.contains("arm64-v8a") }) {
            apkAssets.firstOrNull { it.name.contains("arm64-v8a", ignoreCase = true) }?.let { return it }
        }
        if (abisLower.any { it.contains("armeabi-v7a") }) {
            apkAssets.firstOrNull { it.name.contains("armeabi-v7a", ignoreCase = true) }?.let { return it }
        }
        apkAssets.firstOrNull { it.name.contains("universal", ignoreCase = true) }?.let { return it }
        return apkAssets.first()
    }

    fun parseReleaseHighlights(rawBody: String): List<String> {
        if (rawBody.isBlank()) return emptyList()
        val results = mutableListOf<String>()
        rawBody.replace("\r\n", "\n").lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("#")) return@forEach
            val cleaned = line
                .removePrefix("- ")
                .removePrefix("* ")
                .removePrefix("• ")
                .let { stripInlineMarkdown(it) }
                .trim()
            if (cleaned.isNotEmpty() &&
                !cleaned.contains("arm64-v8a.apk", ignoreCase = true) &&
                !cleaned.contains("armeabi-v7a.apk", ignoreCase = true) &&
                !cleaned.contains("universal.apk", ignoreCase = true)
            ) {
                results += cleaned
            }
        }
        return results.take(12)
    }

    private fun stripInlineMarkdown(s: String): String {
        return s
            .replace(Regex("""\*\*([^*]+)\*\*"""), "$1")
            .replace(Regex("""\*([^*]+)\*"""), "$1")
            .replace(Regex("""`([^`]+)`"""), "$1")
            .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            .trim()
    }

    fun sanitizeApkFileName(raw: String): String {
        var base = raw.trim().ifEmpty { "Tiktok-Saver-update.apk" }
        base = base.replace(Regex("""[\\/:*?"<>|\r\n\t]"""), "_")
        if (!base.lowercase(Locale.US).endsWith(".apk")) {
            base += ".apk"
        }
        return base
    }

    // --- Android runtime functions ---

    fun getInstalledVersionName(context: Context): String {
        return runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName?.takeIf { it.isNotBlank() } ?: "3.2.0"
        }.getOrDefault("3.2.0")
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context): Result<Unit> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun getCacheDir(context: Context): File = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }

    suspend fun checkForAppUpdate(context: Context): Result<AppUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val currentVersion = getInstalledVersionName(context).removePrefix("v").removePrefix("V")
            val conn = (URL(RELEASES_LATEST_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 12_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TiktokSaver-Updater/$currentVersion")
            }
            val body = try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("No se pudo consultar GitHub Releases (HTTP $code).")
                }
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }

            val json = JSONObject(body)
            val tagName = json.optString("tag_name").trim()
            if (tagName.isBlank()) {
                throw IllegalStateException("El release más reciente no tiene etiqueta de versión.")
            }
            val latestVersion = tagName.removePrefix("v").removePrefix("V")
            val releaseTitle = json.optString("name").trim().ifBlank { "Tiktok Saver v$latestVersion" }
            val releaseNotes = json.optString("body").trim()
            val publishedAt = json.optString("published_at").trim()
            val releaseUrl = json.optString("html_url").trim()
                .ifBlank { "https://github.com/$GITHUB_REPO/releases/latest" }

            val assetsJson = json.optJSONArray("assets")
            val candidates = mutableListOf<ApkAssetCandidate>()
            if (assetsJson != null) {
                for (i in 0 until assetsJson.length()) {
                    val item = assetsJson.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    val url = item.optString("browser_download_url").trim()
                    val size = item.optLong("size", 0L)
                    if (name.isNotBlank() && url.isNotBlank()) {
                        candidates += ApkAssetCandidate(name = name, downloadUrl = url, sizeBytes = size)
                    }
                }
            }

            val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
            val bestAsset = selectBestApkAsset(candidates, supportedAbis)
            val apkUrl = bestAsset?.downloadUrl.orEmpty()
            val apkName = bestAsset?.name ?: "Tiktok-Saver-v$latestVersion.apk"
            val apkSize = bestAsset?.sizeBytes ?: 0L
            val hasUpdate = apkUrl.isNotBlank() &&
                isAllowedUpdateUrl(apkUrl) &&
                compareSemver(latestVersion, currentVersion) > 0

            AppUpdateInfo(
                currentVersion = currentVersion,
                latestVersion = latestVersion,
                hasUpdate = hasUpdate,
                releaseTitle = releaseTitle,
                releaseNotes = releaseNotes,
                publishedAt = publishedAt,
                apkUrl = apkUrl,
                apkName = apkName,
                apkSizeBytes = apkSize,
                releaseUrl = releaseUrl
            )
        }
    }

    suspend fun downloadUpdateApk(
        context: Context,
        url: String,
        fileName: String,
        onProgress: (percent: Int?, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val safeName = sanitizeApkFileName(fileName)
        val dir = getCacheDir(context)
        val outFile = File(dir, safeName)
        runCatching {
            if (!isAllowedUpdateUrl(url)) {
                throw SecurityException("Dominio de actualización no autorizado.")
            }

            // Delete stale cached APKs before downloading the new one
            dir.listFiles()?.forEach { existing ->
                if (existing.isFile && existing.name.endsWith(".apk", ignoreCase = true) && existing != outFile) {
                    runCatching { existing.delete() }
                }
            }
            if (outFile.exists()) outFile.delete()

            var currentUrl = url
            var redirects = 0
            var conn: HttpURLConnection? = null
            try {
                while (true) {
                    coroutineContext.ensureActive()
                    val parsed = URL(currentUrl)
                    if (!isAllowedUpdateUrl(currentUrl)) {
                        throw SecurityException("Redirección a un dominio no autorizado.")
                    }
                    conn = (parsed.openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        setRequestProperty("User-Agent", "TiktokSaver-Updater")
                        setRequestProperty("Accept", "application/octet-stream, */*")
                    }
                    conn.connect()

                    val code = conn.responseCode
                    if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                        code == HttpURLConnection.HTTP_MOVED_TEMP ||
                        code == HttpURLConnection.HTTP_SEE_OTHER ||
                        code == 307 || code == 308
                    ) {
                        if (++redirects > MAX_REDIRECTS) {
                            throw IllegalStateException("Demasiadas redirecciones al descargar el APK.")
                        }
                        val location = conn.getHeaderField("Location")
                            ?: throw IllegalStateException("Redirección sin destino.")
                        val nextUrl = URL(parsed, location).toString()
                        if (!isAllowedUpdateUrl(nextUrl)) {
                            throw SecurityException("Redirección a dominio no autorizado.")
                        }
                        currentUrl = nextUrl
                        conn.disconnect()
                        conn = null
                        continue
                    }

                    if (code !in 200..299) {
                        throw IllegalStateException("Error HTTP $code al descargar la actualización.")
                    }
                    break
                }

                val activeConn = conn ?: throw IllegalStateException("No se pudo abrir la conexión de descarga.")
                val totalBytes = activeConn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1
                var lastUnknownReport = 0L

                BufferedInputStream(activeConn.inputStream).use { input ->
                    FileOutputStream(outFile).use { fos ->
                        val buffer = ByteArray(16_384)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            downloaded += read
                            if (downloaded > MAX_APK_BYTES) {
                                throw SecurityException("El APK descargado excede el tamaño máximo permitido.")
                            }
                            fos.write(buffer, 0, read)
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100.0) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct == 100 || pct >= lastPct + 2) {
                                    lastPct = pct
                                    onProgress(pct, downloaded, totalBytes)
                                }
                            } else if (downloaded - lastUnknownReport >= 65_536L) {
                                lastUnknownReport = downloaded
                                onProgress(null, downloaded, -1L)
                            }
                        }
                        fos.flush()
                        runCatching { fos.fd.sync() }
                    }
                }

                if (!outFile.exists() || outFile.length() < MIN_APK_BYTES) {
                    throw IllegalStateException("El archivo APK descargado está incompleto.")
                }
                onProgress(100, outFile.length(), outFile.length())
                outFile
            } finally {
                conn?.disconnect()
            }
        }.onFailure {
            runCatching { if (outFile.exists()) outFile.delete() }
        }
    }

    fun installApk(context: Context, apkFile: File): Result<Unit> = runCatching {
        if (!apkFile.exists() || apkFile.length() < MIN_APK_BYTES) {
            throw IllegalStateException("No hay ningún APK válido listo para instalar.")
        }
        val primary = runCatching { installWithPackageInstallerSession(context, apkFile) }
        if (primary.isFailure) {
            launchInstallerActionView(context, apkFile)
        }
    }

    private fun installWithPackageInstallerSession(context: Context, apkFile: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(apkFile.length())
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            BufferedInputStream(FileInputStream(apkFile)).use { input ->
                session.openWrite("tiktok-saver-update.apk", 0, apkFile.length()).use { out ->
                    val buffer = ByteArray(32_768)
                    while (true) {
                        val len = input.read(buffer)
                        if (len == -1) break
                        out.write(buffer, 0, len)
                    }
                    session.fsync(out)
                }
            }
            val callbackIntent = Intent(context, UpdateInstallReceiver::class.java).apply {
                action = UpdateInstallReceiver.ACTION_INSTALL_RESULT
            }
            val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, piFlags)
            session.commit(pendingIntent.intentSender)
        }
    }

    private fun launchInstallerActionView(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            throw IllegalStateException("No se encontró un instalador de paquetes en el dispositivo.")
        }
        context.startActivity(intent)
    }

    suspend fun saveCachedApkToDownloads(context: Context, fileName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeApkFileName(fileName)
            val apkFile = File(getCacheDir(context), safeName)
            if (!apkFile.exists() || apkFile.length() < MIN_APK_BYTES) {
                throw IllegalStateException("Primero descarga la actualización.")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ClipSaver")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("No se pudo crear el archivo en Descargas.")
                BufferedInputStream(FileInputStream(apkFile)).use { input ->
                    resolver.openOutputStream(uri)?.use { out ->
                        input.copyTo(out, 16_384)
                        out.flush()
                    } ?: throw IllegalStateException("No se pudo escribir en Descargas.")
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "ClipSaver"
                ).apply { mkdirs() }
                val dest = File(dir, safeName)
                BufferedInputStream(FileInputStream(apkFile)).use { input ->
                    FileOutputStream(dest).use { out ->
                        input.copyTo(out, 16_384)
                        out.flush()
                    }
                }
            }
            "Descargas/ClipSaver/$safeName"
        }
    }
}
