package com.clipsaver.app.util

import com.clipsaver.app.model.FileNameTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun extractFirstUrl_fromSharedText() {
        val text = "Mira este video https://vm.tiktok.com/ZM12345/ #fyp"
        assertEquals("https://vm.tiktok.com/ZM12345/", UrlUtils.extractFirstUrl(text))
    }

    @Test
    fun extractFirstUrl_stripsTrailingPunctuation() {
        val text = "Enlace: (https://example.com/clip.mp4)."
        assertEquals("https://example.com/clip.mp4", UrlUtils.extractFirstUrl(text))
    }

    @Test
    fun extractFirstUrl_plainUrl() {
        val url = "https://cdn.example.com/videos/sample.mp4?token=abc"
        assertEquals(url, UrlUtils.extractFirstUrl(url))
    }

    @Test
    fun extractFirstUrl_noUrlReturnsNull() {
        assertNull(UrlUtils.extractFirstUrl("Texto sin ningun enlace valido"))
    }

    @Test
    fun isDirectVideoUrl_handlesVideoAudioAndQueries() {
        assertTrue(UrlUtils.isDirectVideoUrl("https://example.com/video.mp4"))
        assertTrue(UrlUtils.isDirectVideoUrl("https://example.com/video.MP4?token=xyz&exp=123"))
        assertTrue(UrlUtils.isDirectVideoUrl("http://example.com/clip.webm"))
        assertTrue(UrlUtils.isDirectVideoUrl("https://example.com/song.mp3"))
        assertTrue(UrlUtils.isDirectImageUrl("https://example.com/photo.jpg"))
        assertTrue(UrlUtils.isDirectImageUrl("https://example.com/slide.WEBP?size=large"))
        assertFalse(UrlUtils.isDirectImageUrl("https://example.com/video.mp4"))
        assertTrue(UrlUtils.isAudioExtension("m4a"))
        assertFalse(UrlUtils.isAudioExtension("mp4"))
        assertFalse(UrlUtils.isDirectVideoUrl("https://www.tiktok.com/@user/video/1234567890"))
        assertFalse(UrlUtils.isDirectVideoUrl("ftp://example.com/video.mp4"))
    }

    @Test
    fun isPrivateOrLocalHost_andSecureBackendCheck() {
        assertTrue(UrlUtils.isPrivateOrLocalHost("http://192.168.1.45:8000"))
        assertTrue(UrlUtils.isPrivateOrLocalHost("http://10.0.0.5:8000"))
        assertTrue(UrlUtils.isPrivateOrLocalHost("http://172.16.2.1:8000"))
        assertTrue(UrlUtils.isPrivateOrLocalHost("http://localhost:8000"))
        assertTrue(UrlUtils.isPrivateOrLocalHost("http://mi-pc.local:8000"))
        assertFalse(UrlUtils.isPrivateOrLocalHost("http://172.32.0.1:8000"))
        assertFalse(UrlUtils.isPrivateOrLocalHost("http://api.miservidor.com"))

        assertTrue(UrlUtils.isSecureBackendUrl("https://api.miservidor.com"))
        assertTrue(UrlUtils.isSecureBackendUrl("http://localhost:8000"))
        assertTrue(UrlUtils.isSecureBackendUrl("http://127.0.0.1:8000"))
        assertFalse(UrlUtils.isSecureBackendUrl("http://192.168.1.10:8000"))
        assertFalse(UrlUtils.isSecureBackendUrl("http://api.miservidor.com"))

        assertTrue(UrlUtils.isSecureDirectDownloadUrl("https://cdn.example.com/video.mp4"))
        assertFalse(UrlUtils.isSecureDirectDownloadUrl("http://cdn.example.com/video.mp4"))

        val photoUrl = "https://www.tiktok.com/@saturnus_6767/photo/7708895582886071585?_r=1"
        assertTrue(UrlUtils.isTikTokPhotoUrl(photoUrl))
        assertFalse(UrlUtils.isTikTokPhotoUrl("https://www.tiktok.com/@user/video/12345"))
        assertEquals(
            "https://www.tiktok.com/@saturnus_6767/video/7708895582886071585?_r=1",
            UrlUtils.convertTikTokPhotoToVideoUrl(photoUrl)
        )
    }

    @Test
    fun parseConnectDeepLink_validAndInvalid() {
        val parsed = UrlUtils.parseConnectDeepLink(
            "clipsaver://connect?url=http%3A%2F%2F192.168.1.45%3A8000&key=mi_clave"
        )
        assertNotNull(parsed)
        assertEquals("http://192.168.1.45:8000", parsed?.serverUrl)
        assertEquals("mi_clave", parsed?.apiKey)

        val noKey = UrlUtils.parseConnectDeepLink("clipsaver://connect?url=http%3A%2F%2F192.168.1.45%3A8000")
        assertNotNull(noKey)
        assertNull(noKey?.apiKey)

        assertNull(UrlUtils.parseConnectDeepLink("https://example.com/connect?url=http://192.168.1.1:8000"))
        assertNull(UrlUtils.parseConnectDeepLink("clipsaver://connect?url=invalid"))
    }

    @Test
    fun speedEtaAndComparisonHelpers() {
        assertEquals("4.25MiB/s", UrlUtils.parseSpeedFromYtDlpLine("[download]  42.3% of 10.00MiB at 4.25MiB/s ETA 00:01"))
        assertEquals("850.0KiB/s", UrlUtils.parseSpeedFromYtDlpLine("[download] 10% at  850.0KiB/s ETA 00:09"))
        assertNull(UrlUtils.parseSpeedFromYtDlpLine("[Merger] Merging formats"))

        assertEquals("2.0 MB/s", UrlUtils.formatSpeed(2L * 1024L * 1024L))
        assertEquals("500 KB/s", UrlUtils.formatSpeed(500L * 1024L))
        assertNull(UrlUtils.formatSpeed(0L))

        assertEquals("0:14", UrlUtils.formatEta(14L))
        assertEquals("1:05", UrlUtils.formatEta(65L))
        assertEquals("1:00:05", UrlUtils.formatEta(3605L))
        assertNull(UrlUtils.formatEta(-1L))

        assertEquals(
            UrlUtils.normalizeUrlForComparison("HTTPS://Example.com/video/"),
            UrlUtils.normalizeUrlForComparison("https://example.com/video")
        )
    }

    @Test
    fun templatePlatformAndTrimHelpers() {
        assertEquals(
            "mi_video",
            UrlUtils.applyFileNameTemplate(FileNameTemplate.TITLE_ONLY, "mi_video", "@user", "20261225")
        )
        assertEquals(
            "user_mi_video",
            UrlUtils.applyFileNameTemplate(FileNameTemplate.AUTHOR_TITLE, "mi_video", "@user", "20261225")
        )
        assertEquals(
            "user_mi_video_20261225",
            UrlUtils.applyFileNameTemplate(FileNameTemplate.AUTHOR_TITLE_DATE, "mi_video", "@user", "20261225")
        )

        assertEquals("TikTok", UrlUtils.detectPlatform("https://vt.tiktok.com/ZM123/"))
        assertEquals("Instagram", UrlUtils.detectPlatform("https://www.instagram.com/reel/abc"))
        assertEquals("X", UrlUtils.detectPlatform("https://x.com/user/status/123"))
        assertEquals("Facebook", UrlUtils.detectPlatform("https://fb.watch/abc"))
        assertEquals("Otro", UrlUtils.detectPlatform("https://cdn.example.com/clip.mp4"))

        assertEquals("00:05", UrlUtils.parseTrimTimestamp("00:05"))
        assertEquals("1:02:03", UrlUtils.parseTrimTimestamp(" 1:02:03 "))
        assertEquals("45", UrlUtils.parseTrimTimestamp("45"))
        assertNull(UrlUtils.parseTrimTimestamp("abc"))
        assertNull(UrlUtils.parseTrimTimestamp(""))
    }

    @Test
    fun sanitizeFileName_cleansSpecialCharsAndLimitsLength() {
        assertEquals("mi video cool", UrlUtils.sanitizeFileName("mi/video:*?\"<>|cool"))
        assertEquals("video", UrlUtils.sanitizeFileName("///...???"))
        val longName = "a".repeat(100)
        assertEquals(60, UrlUtils.sanitizeFileName(longName, 60).length)
    }

    @Test
    fun formatBytes_formatsUnits() {
        assertEquals("0 B", UrlUtils.formatBytes(0L))
        assertEquals("512 B", UrlUtils.formatBytes(512L))
        assertEquals("2 KB", UrlUtils.formatBytes(2048L))
        assertEquals("1.5 MB", UrlUtils.formatBytes(1_572_864L))
        assertEquals("1.00 GB", UrlUtils.formatBytes(1_073_741_824L))
    }

    @Test
    fun formatDuration_formatsMinutesAndHours() {
        assertEquals("--:--", UrlUtils.formatDuration(null))
        assertEquals("--:--", UrlUtils.formatDuration(0))
        assertEquals("0:45", UrlUtils.formatDuration(45))
        assertEquals("2:05", UrlUtils.formatDuration(125))
        assertEquals("1:01:05", UrlUtils.formatDuration(3665))
    }
}
