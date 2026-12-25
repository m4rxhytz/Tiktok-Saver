package com.clipsaver.app.data

import com.clipsaver.app.model.CarouselMetadata
import com.clipsaver.app.model.CarouselSlide
import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object CarouselExtractor {
    private val REHYDRATION_REGEX = Regex(
        """<script[^>]*id=["']__UNIVERSAL_DATA_FOR_REHYDRATION__["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val OG_IMAGE_REGEX = Regex(
        """<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val OG_TITLE_REGEX = Regex(
        """<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun resolveShortTikTokUrl(url: String): String = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (!UrlUtils.isValidHttpUrl(trimmed)) return@withContext trimmed
        runCatching {
            val headReq = Request.Builder().url(trimmed).head().build()
            client.newCall(headReq).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (resp.isSuccessful && finalUrl.isNotBlank()) return@runCatching finalUrl
            }
            val rangeReq = Request.Builder()
                .url(trimmed)
                .header("Range", "bytes=0-0")
                .get()
                .build()
            client.newCall(rangeReq).execute().use { resp ->
                resp.request.url.toString().ifBlank { trimmed }
            }
        }.getOrDefault(trimmed)
    }

    suspend fun extractCarousel(rawUrl: String): Result<CarouselMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawUrl.trim()
            if (!UrlUtils.isValidHttpUrl(trimmed)) {
                throw IllegalArgumentException("Ingresa un enlace válido (https://...).")
            }

            // Direct single-image URL
            if (UrlUtils.isDirectImageUrl(trimmed)) {
                if (!UrlUtils.isSecureDirectDownloadUrl(trimmed)) {
                    throw IllegalArgumentException("Por seguridad, solo se permiten imágenes por HTTPS.")
                }
                val title = UrlUtils.extractFileNameFromUrl(trimmed).ifBlank { "imagen" }
                return@runCatching CarouselMetadata(
                    sourceUrl = trimmed,
                    title = title,
                    author = "",
                    slides = listOf(CarouselSlide(index = 0, imageUrl = trimmed, selected = true)),
                    audioUrl = null,
                    canTryYtDlpAudio = false
                )
            }

            val finalUrl = if (trimmed.contains("vt.tiktok.com", ignoreCase = true) ||
                trimmed.contains("vm.tiktok.com", ignoreCase = true)
            ) {
                resolveShortTikTokUrl(trimmed)
            } else {
                trimmed
            }

            if (!UrlUtils.isSecureDirectDownloadUrl(finalUrl)) {
                throw IllegalArgumentException("Por seguridad, solo se admiten enlaces por HTTPS.")
            }

            val request = Request.Builder()
                .url(finalUrl)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
                .get()
                .build()

            val html = runCatching {
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("El sitio respondió con HTTP ${resp.code}.")
                    }
                    resp.body?.string().orEmpty()
                }
            }.getOrDefault("")

            // 1. Try public __UNIVERSAL_DATA_FOR_REHYDRATION__ JSON inside HTML
            val scriptMatch = REHYDRATION_REGEX.find(html)
            if (scriptMatch != null) {
                val parsed = parseTikTokRehydrationJson(finalUrl, scriptMatch.groupValues[1])
                if (parsed != null && parsed.slides.isNotEmpty()) {
                    return@runCatching parsed
                }
            }

            // 2. Fallback: official public TikTok oEmbed + OpenGraph cover
            val isTikTokPhoto = UrlUtils.isTikTokPhotoUrl(finalUrl)
            val oembedMeta = if (finalUrl.contains("tiktok.com", ignoreCase = true)) {
                fetchTikTokOEmbed(finalUrl)
            } else {
                null
            }

            val ogImage = OG_IMAGE_REGEX.find(html)?.groupValues?.get(1)
                ?.replace("&amp;", "&")
                ?.takeIf { UrlUtils.isSecureDirectDownloadUrl(it) }
            val ogTitle = OG_TITLE_REGEX.find(html)?.groupValues?.get(1)
                ?.replace("&amp;", "&")
                ?.trim()

            val fallbackImage = oembedMeta?.thumbnailUrl ?: ogImage
            if (fallbackImage != null && UrlUtils.isSecureDirectDownloadUrl(fallbackImage)) {
                return@runCatching CarouselMetadata(
                    sourceUrl = finalUrl,
                    title = oembedMeta?.title ?: ogTitle ?: "Carrusel de fotos",
                    author = oembedMeta?.author.orEmpty(),
                    slides = listOf(CarouselSlide(index = 0, imageUrl = fallbackImage, selected = true)),
                    audioUrl = null,
                    canTryYtDlpAudio = isTikTokPhoto
                )
            }

            throw IllegalStateException(
                "No se encontraron imágenes públicas en este carrusel. Si la plataforma requiere verificación o inicio de sesión, no es posible extraer las fotos automáticamente."
            )
        }
    }

    fun parseTikTokRehydrationJson(sourceUrl: String, jsonStr: String): CarouselMetadata? {
        return runCatching {
            val root = JSONObject(jsonStr.trim())
            val defaultScope = root.optJSONObject("__DEFAULT_SCOPE__") ?: return null
            val videoDetail = defaultScope.optJSONObject("webapp.video-detail") ?: return null
            val itemStruct = videoDetail.optJSONObject("itemInfo")?.optJSONObject("itemStruct") ?: return null

            val imagePost = itemStruct.optJSONObject("imagePost") ?: return null
            val imagesArray = imagePost.optJSONArray("images") ?: return null

            val seenUrls = mutableSetOf<String>()
            val slides = mutableListOf<CarouselSlide>()
            for (i in 0 until imagesArray.length()) {
                val imgObj = imagesArray.optJSONObject(i) ?: continue
                val urlList = imgObj.optJSONObject("imageURL")?.optJSONArray("urlList")
                    ?: imgObj.optJSONObject("displayImage")?.optJSONArray("urlList")
                    ?: continue

                val candidates = buildList {
                    for (j in 0 until urlList.length()) {
                        val candidate = urlList.optString(j).trim()
                        if (candidate.startsWith("https://", ignoreCase = true)) {
                            add(candidate)
                        }
                    }
                }
                val bestUrl = candidates.firstOrNull { !it.contains(".heic", ignoreCase = true) }
                    ?: candidates.firstOrNull()
                    ?: continue

                if (seenUrls.add(bestUrl)) {
                    slides += CarouselSlide(
                        index = slides.size,
                        imageUrl = bestUrl,
                        selected = true
                    )
                }
            }

            if (slides.isEmpty()) return null

            val title = itemStruct.optString("desc")
                .takeIf { it.isNotBlank() && it != "null" }
                ?: "Carrusel de TikTok"
            val authorObj = itemStruct.optJSONObject("author")
            val author = authorObj?.optString("uniqueId")?.takeIf { it.isNotBlank() && it != "null" }
                ?: authorObj?.optString("nickname")?.takeIf { it.isNotBlank() && it != "null" }
                ?: "Autor desconocido"
            val audioUrl = itemStruct.optJSONObject("music")
                ?.optString("playUrl")
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }

            CarouselMetadata(
                sourceUrl = sourceUrl,
                title = title,
                author = author,
                slides = slides,
                audioUrl = audioUrl,
                canTryYtDlpAudio = UrlUtils.isTikTokPhotoUrl(sourceUrl)
            )
        }.getOrNull()
    }

    private data class OEmbedInfo(
        val title: String?,
        val author: String?,
        val thumbnailUrl: String?
    )

    private fun fetchTikTokOEmbed(targetUrl: String): OEmbedInfo? {
        val oembedUrl = "https://www.tiktok.com/oembed".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("url", targetUrl)
            ?.build()
            ?: return null

        return runCatching {
            val req = Request.Builder().url(oembedUrl).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                OEmbedInfo(
                    title = json.optString("title").takeIf { it.isNotBlank() && it != "null" },
                    author = json.optString("author_name").takeIf { it.isNotBlank() && it != "null" },
                    thumbnailUrl = json.optString("thumbnail_url").takeIf {
                        it.startsWith("https://", ignoreCase = true)
                    }
                )
            }
        }.getOrNull()
    }
}
