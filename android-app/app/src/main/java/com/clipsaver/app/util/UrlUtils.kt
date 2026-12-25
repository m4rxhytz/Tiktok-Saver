package com.clipsaver.app.util

import com.clipsaver.app.model.FileNameTemplate
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class ConnectLinkData(
    val serverUrl: String,
    val apiKey: String?
)

object UrlUtils {
    private val URL_REGEX = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val SPEED_REGEX = Regex("""at\s+([0-9]+(?:\.[0-9]+)?\s*[KMG]i?B/s)""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', ')', ']', '}', '!', '?', '"', '\'')
    private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "webm", "mkv", "m4v")
    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "ogg", "wav", "opus")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

    fun extractFirstUrl(rawText: String): String? {
        val match = URL_REGEX.find(rawText) ?: return null
        var candidate = match.value.trim()
        while (candidate.isNotEmpty() && candidate.last() in TRAILING_PUNCTUATION) {
            candidate = candidate.dropLast(1)
        }
        return candidate.takeIf { isValidHttpUrl(it) }
    }

    fun isValidHttpUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return runCatching {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun normalizeBaseUrl(url: String): String {
        return url.trim().trimEnd('/')
    }

    fun normalizeUrlForComparison(url: String): String {
        return url.trim().trimEnd('/').lowercase(Locale.ROOT)
    }

    fun isDirectVideoUrl(url: String): Boolean {
        if (!isValidHttpUrl(url)) return false
        return runCatching {
            val path = URI(url.trim()).path.orEmpty()
            val lastSegment = path.substringAfterLast('/', "")
            val ext = lastSegment.substringAfterLast('.', "").lowercase(Locale.ROOT)
            ext in VIDEO_EXTENSIONS || ext in AUDIO_EXTENSIONS
        }.getOrDefault(false)
    }

    fun isAudioExtension(ext: String): Boolean {
        return ext.trim().lowercase(Locale.ROOT) in AUDIO_EXTENSIONS
    }

    fun isDirectImageUrl(url: String): Boolean {
        if (!isValidHttpUrl(url)) return false
        return runCatching {
            val path = URI(url.trim()).path.orEmpty()
            val lastSegment = path.substringAfterLast('/', "")
            val ext = lastSegment.substringAfterLast('.', "").lowercase(Locale.ROOT)
            ext in IMAGE_EXTENSIONS
        }.getOrDefault(false)
    }

    fun isPrivateOrLocalHost(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }.getOrNull()
            ?.trim('[', ']')
            ?: return false

        if (host == "localhost" || host == "::1" || host.endsWith(".local")) return true

        val parts = host.split('.')
        if (parts.size == 4) {
            val octets = parts.map { it.toIntOrNull() }
            if (octets.all { it != null && it in 0..255 }) {
                val a = octets[0]!!
                val b = octets[1]!!
                return when {
                    a == 127 -> true
                    a == 10 -> true
                    a == 192 && b == 168 -> true
                    a == 172 && b in 16..31 -> true
                    else -> false
                }
            }
        }
        return false
    }

    fun isLoopbackHost(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }.getOrNull()
            ?.trim('[', ']')
            ?: return false
        return host == "localhost" || host == "127.0.0.1" || host == "::1"
    }

    fun isSecureBackendUrl(url: String): Boolean {
        if (!isValidHttpUrl(url)) return false
        val scheme = runCatching { URI(url.trim()).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        return scheme == "https" || isLoopbackHost(url)
    }

    fun isSecureDirectDownloadUrl(url: String): Boolean {
        return isSecureBackendUrl(url)
    }

    fun isTikTokPhotoUrl(url: String): Boolean {
        return runCatching {
            val uri = URI(url.trim())
            val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
            val path = uri.path?.lowercase(Locale.ROOT).orEmpty()
            host.contains("tiktok.com") && path.contains("/photo/")
        }.getOrDefault(false)
    }

    fun convertTikTokPhotoToVideoUrl(url: String): String? {
        if (!isTikTokPhotoUrl(url)) return null
        return url.trim().replaceFirst(Regex("""/photo/""", RegexOption.IGNORE_CASE), "/video/")
    }

    fun parseConnectDeepLink(uriString: String): ConnectLinkData? {
        return runCatching {
            val uri = URI(uriString.trim())
            if (uri.scheme?.lowercase(Locale.ROOT) != "clipsaver") return null
            if (uri.host?.lowercase(Locale.ROOT) != "connect") return null

            val query = uri.rawQuery.orEmpty()
            if (query.isBlank()) return null

            val params = mutableMapOf<String, String>()
            query.split('&').forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
                    val value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
                    params[key] = value
                }
            }

            val serverUrl = normalizeBaseUrl(params["url"].orEmpty())
            if (!isValidHttpUrl(serverUrl)) return null
            val apiKey = params["key"]?.trim()?.takeIf { it.isNotEmpty() }
            ConnectLinkData(serverUrl = serverUrl, apiKey = apiKey)
        }.getOrNull()
    }

    fun parseSpeedFromYtDlpLine(line: String?): String? {
        if (line.isNullOrBlank()) return null
        val match = SPEED_REGEX.find(line) ?: return null
        return match.groupValues[1].replace(" ", "")
    }

    fun formatSpeed(bytesPerSec: Long?): String? {
        if (bytesPerSec == null || bytesPerSec <= 0L) return null
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytesPerSec >= mb -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / mb)
            bytesPerSec >= kb -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / kb)
            else -> "$bytesPerSec B/s"
        }
    }

    fun formatEta(seconds: Long?): String? {
        if (seconds == null || seconds <= 0L) return null
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, secs)
        }
    }

    fun sanitizeFileName(name: String, maxLength: Int = 60): String {
        val cleaned = name
            .replace(Regex("""[\\/:*?"<>|\r\n\t]+"""), " ")
            .replace(Regex("""[^\p{L}\p{N}\s._-]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')

        if (cleaned.isEmpty()) return "video"
        return if (cleaned.length > maxLength) {
            cleaned.take(maxLength).trim()
        } else {
            cleaned
        }
    }

    fun extractFileNameFromUrl(url: String): String {
        val path = runCatching { URI(url.trim()).path.orEmpty() }.getOrDefault("")
        val last = path.substringAfterLast('/', "")
        val withoutExt = last.substringBeforeLast('.', last)
        return sanitizeFileName(withoutExt.ifBlank { "video" })
    }

    fun applyFileNameTemplate(
        template: FileNameTemplate,
        title: String,
        author: String,
        dateString: String
    ): String {
        val safeTitle = sanitizeFileName(title, 48)
        val safeAuthor = sanitizeFileName(author.removePrefix("@"), 20).takeIf {
            it != "video" && !author.equals("Autor desconocido", ignoreCase = true)
        }.orEmpty()
        val combined = when (template) {
            FileNameTemplate.TITLE_ONLY -> safeTitle
            FileNameTemplate.AUTHOR_TITLE -> if (safeAuthor.isNotBlank()) "${safeAuthor}_$safeTitle" else safeTitle
            FileNameTemplate.AUTHOR_TITLE_DATE -> buildList {
                if (safeAuthor.isNotBlank()) add(safeAuthor)
                add(safeTitle)
                if (dateString.isNotBlank()) add(dateString)
            }.joinToString("_")
        }
        return sanitizeFileName(combined, 64)
    }

    fun detectPlatform(url: String): String {
        val host = runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
        return when {
            host.contains("tiktok") -> "TikTok"
            host.contains("instagram") -> "Instagram"
            host.contains("facebook") || host.contains("fb.watch") -> "Facebook"
            host == "x.com" || host.endsWith(".x.com") || host.contains("twitter.com") -> "X"
            host.contains("youtube") || host.contains("youtu.be") -> "YouTube"
            else -> "Otro"
        }
    }

    fun parseTrimTimestamp(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val match = Regex("""^(?:(\d{1,2}):)?(\d{1,2}):(\d{2})$|^(\d{1,5})$""").matches(trimmed)
        return if (match) trimmed else null
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatDuration(seconds: Int?): String {
        if (seconds == null || seconds <= 0) return "--:--"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, secs)
        }
    }
}
