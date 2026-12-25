package com.clipsaver.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object UpdateChecker {
    private const val YT_DLP_RELEASES_API = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkLatestYtDlp(currentVersion: String?): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(YT_DLP_RELEASES_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ClipSaver-Android")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("No se pudo consultar GitHub (HTTP ${resp.code}).")
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val latest = json.optString("tag_name").trim()
                if (latest.isBlank()) {
                    throw IllegalStateException("Respuesta sin versión válida.")
                }
                val cur = currentVersion?.trim().orEmpty()
                when {
                    cur.isEmpty() -> "Última versión de yt-dlp: $latest (pulsa Actualizar motor)."
                    cur.contains(latest) -> "yt-dlp está al día ($cur)."
                    else -> "Hay nueva versión de yt-dlp: $latest (tienes $cur). Pulsa Actualizar motor."
                }
            }
        }
    }
}
