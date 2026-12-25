package com.clipsaver.app.data

import com.clipsaver.app.model.ApkAssetCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun compareSemver_handlesPrefixesAndOrdering() {
        assertTrue(AppUpdater.compareSemver("3.2.0", "3.1.0") > 0)
        assertTrue(AppUpdater.compareSemver("v3.10.0", "3.2.9") > 0)
        assertEquals(0, AppUpdater.compareSemver("v3.2.0", "3.2.0"))
        assertTrue(AppUpdater.compareSemver("3.1.9", "3.2.0") < 0)
        assertEquals(0, AppUpdater.compareSemver("3.2.0-beta.1", "3.2.0"))
    }

    @Test
    fun isAllowedUpdateUrl_enforcesHttpsAndAllowlistedHosts() {
        assertTrue(
            AppUpdater.isAllowedUpdateUrl(
                "https://github.com/m4rxhytz/Tiktok-Saver/releases/download/v3.2.0/Tiktok-Saver-v3.2.0-arm64-v8a.apk"
            )
        )
        assertTrue(
            AppUpdater.isAllowedUpdateUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/12345"
            )
        )
        assertTrue(
            AppUpdater.isAllowedUpdateUrl(
                "https://release-assets.githubusercontent.com/abc/file.apk"
            )
        )

        // Rejected
        assertFalse(
            AppUpdater.isAllowedUpdateUrl(
                "http://github.com/m4rxhytz/Tiktok-Saver/releases/download/v3.2.0/app.apk"
            )
        )
        assertFalse(
            AppUpdater.isAllowedUpdateUrl(
                "https://github.com/otheruser/otherrepo/releases/download/v1.0/app.apk"
            )
        )
        assertFalse(
            AppUpdater.isAllowedUpdateUrl("https://evil.example.com/update.apk")
        )
        assertFalse(AppUpdater.isAllowedUpdateUrl(""))
    }

    @Test
    fun selectBestApkAsset_prefersMatchingAbiThenUniversal() {
        val assets = listOf(
            ApkAssetCandidate(
                name = "Tiktok-Saver-v3.2.0-universal.apk",
                downloadUrl = "https://github.com/m4rxhytz/Tiktok-Saver/releases/download/v3.2.0/Tiktok-Saver-v3.2.0-universal.apk",
                sizeBytes = 200_000_000L
            ),
            ApkAssetCandidate(
                name = "Tiktok-Saver-v3.2.0-armeabi-v7a.apk",
                downloadUrl = "https://github.com/m4rxhytz/Tiktok-Saver/releases/download/v3.2.0/Tiktok-Saver-v3.2.0-armeabi-v7a.apk",
                sizeBytes = 50_000_000L
            ),
            ApkAssetCandidate(
                name = "Tiktok-Saver-v3.2.0-arm64-v8a.apk",
                downloadUrl = "https://github.com/m4rxhytz/Tiktok-Saver/releases/download/v3.2.0/Tiktok-Saver-v3.2.0-arm64-v8a.apk",
                sizeBytes = 57_000_000L
            )
        )

        assertEquals(
            "Tiktok-Saver-v3.2.0-arm64-v8a.apk",
            AppUpdater.selectBestApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))?.name
        )
        assertEquals(
            "Tiktok-Saver-v3.2.0-armeabi-v7a.apk",
            AppUpdater.selectBestApkAsset(assets, listOf("armeabi-v7a"))?.name
        )
        assertEquals(
            "Tiktok-Saver-v3.2.0-universal.apk",
            AppUpdater.selectBestApkAsset(assets, listOf("x86_64"))?.name
        )
        assertNull(AppUpdater.selectBestApkAsset(emptyList(), listOf("arm64-v8a")))
    }

    @Test
    fun parseReleaseHighlights_stripsMarkdownAndSkipsApkList() {
        val body = """
            ## Tiktok Saver v3.2.0
            - **Actualización automática en 1 clic**: descarga e instala desde GitHub.
            - `Tiktok-Saver-v3.2.0-arm64-v8a.apk` — Recomendado
            - Selector inteligente de arquitectura (`arm64-v8a` / `armeabi-v7a`).
            * Enlace [GitHub](https://github.com/m4rxhytz/Tiktok-Saver)
        """.trimIndent()

        val highlights = AppUpdater.parseReleaseHighlights(body)
        assertNotNull(highlights)
        assertEquals(3, highlights.size)
        assertTrue(highlights[0].contains("Actualización automática en 1 clic"))
        assertFalse(highlights[0].contains("**"))
        assertTrue(highlights[1].contains("Selector inteligente"))
        assertEquals("Enlace GitHub", highlights[2])
    }

    @Test
    fun sanitizeApkFileName_cleansInvalidCharsAndEnsuresExtension() {
        assertEquals("Tiktok-Saver-v3.2.0.apk", AppUpdater.sanitizeApkFileName("Tiktok-Saver-v3.2.0"))
        assertEquals("my_app_update.apk", AppUpdater.sanitizeApkFileName("my/app:update.apk"))
        assertEquals("Tiktok-Saver-update.apk", AppUpdater.sanitizeApkFileName("   "))
    }
}
