package com.clipsaver.app.data

import android.content.Context
import com.clipsaver.app.model.AppThemeMode
import com.clipsaver.app.model.DEFAULT_BACKEND_URL
import com.clipsaver.app.model.DownloadRecord
import com.clipsaver.app.model.DownloadRequestSpec
import com.clipsaver.app.model.EngineMode
import com.clipsaver.app.model.FileNameTemplate
import com.clipsaver.app.util.UrlUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        if (prefs.contains(KEY_ALLOW_INSECURE_REMOTE)) {
            prefs.edit().remove(KEY_ALLOW_INSECURE_REMOTE).apply()
        }
        // Migrate legacy plaintext API key to Keystore AES-GCM
        val existingKey = prefs.getString(KEY_API_KEY, "").orEmpty()
        if (existingKey.isNotEmpty() && !SecureKeyStore.isEncrypted(existingKey)) {
            prefs.edit().putString(KEY_API_KEY, SecureKeyStore.encrypt(existingKey)).apply()
        }
    }

    fun loadEngineMode(): EngineMode {
        val raw = prefs.getString(KEY_ENGINE_MODE, EngineMode.LOCAL_DEVICE.name).orEmpty()
        return runCatching { EngineMode.valueOf(raw) }.getOrDefault(EngineMode.LOCAL_DEVICE)
    }

    fun saveEngineMode(mode: EngineMode) {
        prefs.edit().putString(KEY_ENGINE_MODE, mode.name).apply()
    }

    fun loadThemeMode(): AppThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, AppThemeMode.DARK.name).orEmpty()
        return runCatching { AppThemeMode.valueOf(raw) }.getOrDefault(AppThemeMode.DARK)
    }

    fun saveThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun loadUseDynamicColor(): Boolean = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)

    fun saveUseDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
    }

    fun loadFileNameTemplate(): FileNameTemplate {
        val raw = prefs.getString(KEY_FILENAME_TEMPLATE, FileNameTemplate.TITLE_ONLY.name).orEmpty()
        return runCatching { FileNameTemplate.valueOf(raw) }.getOrDefault(FileNameTemplate.TITLE_ONLY)
    }

    fun saveFileNameTemplate(template: FileNameTemplate) {
        prefs.edit().putString(KEY_FILENAME_TEMPLATE, template.name).apply()
    }

    fun loadAppLockEnabled(): Boolean = prefs.getBoolean(KEY_APP_LOCK, false)

    fun saveAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK, enabled).apply()
    }

    fun loadCustomFolderUri(): String? =
        prefs.getString(KEY_CUSTOM_FOLDER_URI, null)?.takeIf { it.isNotBlank() }

    fun saveCustomFolderUri(uriString: String?) {
        prefs.edit().apply {
            if (uriString.isNullOrBlank()) remove(KEY_CUSTOM_FOLDER_URI)
            else putString(KEY_CUSTOM_FOLDER_URI, uriString.trim())
        }.apply()
    }

    fun loadBackendUrl(): String {
        val raw = prefs.getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL).orEmpty()
        return UrlUtils.normalizeBaseUrl(raw).ifBlank { DEFAULT_BACKEND_URL }
    }

    fun saveBackendUrl(url: String, markConfigured: Boolean = true) {
        prefs.edit()
            .putString(KEY_BACKEND_URL, UrlUtils.normalizeBaseUrl(url))
            .apply {
                if (markConfigured) putBoolean(KEY_HAS_CONFIGURED, true)
            }
            .apply()
    }

    fun hasConfiguredBackend(): Boolean = prefs.getBoolean(KEY_HAS_CONFIGURED, false)

    fun loadApiKey(): String {
        val stored = prefs.getString(KEY_API_KEY, "").orEmpty()
        return SecureKeyStore.decrypt(stored)
    }

    fun saveApiKey(apiKey: String) {
        prefs.edit().apply {
            val clean = apiKey.trim()
            if (clean.isEmpty()) remove(KEY_API_KEY)
            else putString(KEY_API_KEY, SecureKeyStore.encrypt(clean))
        }.apply()
    }

    fun clearApiKey() {
        prefs.edit().remove(KEY_API_KEY).apply()
    }

    // User-imported cookies.txt stored privately in internal filesDir
    fun getUserCookiesFile(): File {
        val dir = File(appContext.filesDir, "cookies").apply { mkdirs() }
        return File(dir, "user_cookies.txt")
    }

    fun hasUserCookies(): Boolean {
        val f = File(appContext.filesDir, "cookies/user_cookies.txt")
        return f.exists() && f.length() > 0L
    }

    fun importUserCookies(inputStream: InputStream): Boolean {
        return runCatching {
            val target = getUserCookiesFile()
            FileOutputStream(target).use { out -> inputStream.copyTo(out) }
            target.length() > 0L
        }.getOrDefault(false)
    }

    fun clearUserCookies() {
        runCatching {
            val f = File(appContext.filesDir, "cookies/user_cookies.txt")
            if (f.exists()) f.delete()
        }
    }

    fun loadHistory(): List<DownloadRecord> {
        val json = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val thumb = obj.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" }
                    val localThumb = obj.optString("localThumbPath").takeIf { it.isNotBlank() && it != "null" }
                    val slidesArray = obj.optJSONArray("slideUriStrings")
                    val slides = buildList {
                        if (slidesArray != null) {
                            for (j in 0 until slidesArray.length()) {
                                val u = slidesArray.optString(j)
                                if (u.isNotBlank()) add(u)
                            }
                        }
                    }
                    val src = obj.optString("sourceUrl")
                    add(
                        DownloadRecord(
                            id = obj.optString("id"),
                            title = obj.optString("title"),
                            resolution = obj.optString("resolution"),
                            fileName = obj.optString("fileName"),
                            uriString = obj.optString("uriString"),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            timestampMillis = obj.optLong("timestampMillis", 0L),
                            sourceUrl = src,
                            thumbnailUrl = thumb,
                            isAudio = obj.optBoolean("isAudio", false),
                            isPhoto = obj.optBoolean("isPhoto", false),
                            slideUriStrings = slides,
                            localThumbPath = localThumb,
                            platform = obj.optString("platform").ifBlank { UrlUtils.detectPlatform(src) },
                            fileExists = true,
                            author = obj.optString("author", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveHistory(records: List<DownloadRecord>) {
        val trimmed = records.take(MAX_HISTORY_ITEMS)
        val array = JSONArray()
        trimmed.forEach { record ->
            val slidesJson = JSONArray().apply {
                record.slideUriStrings.forEach { put(it) }
            }
            array.put(
                JSONObject().apply {
                    put("id", record.id)
                    put("title", record.title)
                    put("resolution", record.resolution)
                    put("fileName", record.fileName)
                    put("uriString", record.uriString)
                    put("sizeBytes", record.sizeBytes)
                    put("timestampMillis", record.timestampMillis)
                    put("sourceUrl", record.sourceUrl)
                    put("thumbnailUrl", record.thumbnailUrl ?: JSONObject.NULL)
                    put("isAudio", record.isAudio)
                    put("isPhoto", record.isPhoto)
                    put("slideUriStrings", slidesJson)
                    put("localThumbPath", record.localThumbPath ?: JSONObject.NULL)
                    put("platform", record.platform)
                    put("author", record.author)
                }
            )
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    fun appendHistory(record: DownloadRecord): List<DownloadRecord> {
        val updated = (listOf(record) + loadHistory()).take(MAX_HISTORY_ITEMS)
        saveHistory(updated)
        return updated
    }

    fun savePendingQueue(specs: List<DownloadRequestSpec>) {
        val array = JSONArray()
        specs.take(30).forEach { spec ->
            array.put(
                JSONObject().apply {
                    put("id", spec.id)
                    put("engineMode", spec.engineMode.name)
                    put("sourceUrl", spec.sourceUrl)
                    put("downloadUrl", spec.downloadUrl)
                    put("formatId", spec.formatId)
                    put("title", spec.title)
                    put("resolution", spec.resolution)
                    put("displayFileName", spec.displayFileName)
                    put("isAudio", spec.isAudio)
                    put("embedMetadata", spec.embedMetadata)
                    put("includeSubtitles", spec.includeSubtitles)
                    put("thumbnailUrl", spec.thumbnailUrl ?: JSONObject.NULL)
                    put("backendUrl", spec.backendUrl)
                    put("customFolderUri", spec.customFolderUri ?: JSONObject.NULL)
                    put("trimStart", spec.trimStart)
                    put("trimEnd", spec.trimEnd)
                    put("subtitleLang", spec.subtitleLang)
                    put("separateSrt", spec.separateSrt)
                }
            )
        }
        prefs.edit().putString(KEY_PENDING_QUEUE, array.toString()).apply()
    }

    fun loadPendingQueue(): List<DownloadRequestSpec> {
        val json = prefs.getString(KEY_PENDING_QUEUE, null) ?: return emptyList()
        val currentApiKey = loadApiKey()
        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val src = o.optString("sourceUrl")
                    if (id.isBlank() || src.isBlank()) continue
                    add(
                        DownloadRequestSpec(
                            id = id,
                            engineMode = runCatching { EngineMode.valueOf(o.optString("engineMode")) }
                                .getOrDefault(EngineMode.LOCAL_DEVICE),
                            sourceUrl = src,
                            downloadUrl = o.optString("downloadUrl"),
                            formatId = o.optString("formatId", "best"),
                            title = o.optString("title", "Video"),
                            resolution = o.optString("resolution", "Auto"),
                            displayFileName = o.optString("displayFileName", "video.mp4"),
                            isAudio = o.optBoolean("isAudio", false),
                            embedMetadata = o.optBoolean("embedMetadata", true),
                            includeSubtitles = o.optBoolean("includeSubtitles", false),
                            thumbnailUrl = o.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" },
                            apiKey = currentApiKey,
                            backendUrl = o.optString("backendUrl"),
                            customFolderUri = o.optString("customFolderUri").takeIf { it.isNotBlank() && it != "null" },
                            trimStart = o.optString("trimStart", ""),
                            trimEnd = o.optString("trimEnd", ""),
                            subtitleLang = o.optString("subtitleLang", "all,-live_chat"),
                            separateSrt = o.optBoolean("separateSrt", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val PREFS_NAME = "clipsaver_prefs"
        const val KEY_ENGINE_MODE = "engine_mode"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_FILENAME_TEMPLATE = "filename_template"
        const val KEY_APP_LOCK = "app_lock_enabled"
        const val KEY_CUSTOM_FOLDER_URI = "custom_folder_uri"
        const val KEY_BACKEND_URL = "backend_url"
        const val KEY_API_KEY = "backend_api_key"
        const val KEY_HAS_CONFIGURED = "backend_configured"
        const val KEY_ALLOW_INSECURE_REMOTE = "allow_insecure_remote_http"
        const val KEY_HISTORY = "download_history"
        const val KEY_PENDING_QUEUE = "pending_queue"
        const val MAX_HISTORY_ITEMS = 250
    }
}
