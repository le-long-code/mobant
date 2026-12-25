package com.example.browser

import com.example.core.miniapp.ArtifactKind
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.UrlValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserUrlAndMediaUtilsTest {

    @Test
    fun normalizeUrl_upgradesBareDomainToHttps() {
        val result = BrowserUrlAndMediaUtils.normalizeAndValidateUrl("developer.android.com/compose")
        assertTrue(result is UrlValidationResult.Valid)
        val valid = result as UrlValidationResult.Valid
        assertEquals("https://developer.android.com/compose", valid.normalizedUrl)
        assertFalse(valid.isCleartextHttp)
    }

    @Test
    fun normalizeUrl_searchQueryRoutesToDuckDuckGoHttps() {
        val result = BrowserUrlAndMediaUtils.normalizeAndValidateUrl("jetpack compose webview")
        assertTrue(result is UrlValidationResult.Valid)
        val valid = result as UrlValidationResult.Valid
        assertTrue(valid.normalizedUrl.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun normalizeUrl_blocksDangerousSchemes() {
        val blocked = listOf(
            "javascript:alert(1)",
            "data:text/html,<h1>hi</h1>",
            "file:///etc/passwd",
            "content://com.example/secret",
            "intent://scan/#Intent;end",
        )
        for (url in blocked) {
            val result = BrowserUrlAndMediaUtils.normalizeAndValidateUrl(url)
            assertTrue("Expected blocked for $url", result is UrlValidationResult.Blocked)
        }
    }

    @Test
    fun normalizeUrl_requiresConfirmationForCleartextHttp() {
        val pending = BrowserUrlAndMediaUtils.normalizeAndValidateUrl("http://example.local/docs", allowCleartextHttp = false)
        assertTrue(pending is UrlValidationResult.CleartextConfirmationRequired)

        val allowed = BrowserUrlAndMediaUtils.normalizeAndValidateUrl("http://example.local/docs", allowCleartextHttp = true)
        assertTrue(allowed is UrlValidationResult.Valid)
        assertTrue((allowed as UrlValidationResult.Valid).isCleartextHttp)
    }

    @Test
    fun sanitizeDownloadFileName_stripsTraversalAndAppendsMimeExt() {
        val sanitized = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
            rawName = "../../evil/..\\slide_image",
            contentDisposition = null,
            url = "https://example.com/asset?id=1",
            mimeType = "image/png",
        )
        assertFalse(sanitized.contains(".."))
        assertFalse(sanitized.contains("/"))
        assertFalse(sanitized.contains("\\"))
        assertEquals("slide_image.png", sanitized)
    }

    @Test
    fun sanitizeDownloadFileName_parsesContentDispositionUtf8() {
        val sanitized = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
            rawName = null,
            contentDisposition = "attachment; filename*=UTF-8''demo%20guide.pdf",
            url = "https://example.com/download",
            mimeType = "application/pdf",
        )
        assertEquals("demo guide.pdf", sanitized)
    }

    @Test
    fun inferArtifactKindAndMime_classifiesMediaCorrectly() {
        assertEquals(ArtifactKind.PHOTO to "image/webp", BrowserUrlAndMediaUtils.inferArtifactKindAndMime("pic.webp", null))
        assertEquals(ArtifactKind.VIDEO to "video/mp4", BrowserUrlAndMediaUtils.inferArtifactKindAndMime("clip.mp4", "application/octet-stream"))
        assertEquals(ArtifactKind.DOCUMENT to "application/pdf", BrowserUrlAndMediaUtils.inferArtifactKindAndMime("doc", "application/pdf; charset=utf-8"))
    }

    @Test
    fun parseMediaCandidatesJson_unwrapsJsStringAndFiltersUnsafeAndDuplicates() {
        val raw = "\"[{\\\"url\\\":\\\"https://example.com/a.png\\\",\\\"label\\\":\\\"Hero\\\",\\\"kind\\\":\\\"IMAGE\\\",\\\"w\\\":1200,\\\"h\\\":600}," +
            "{\\\"url\\\":\\\"https://example.com/a.png\\\",\\\"label\\\":\\\"Dup\\\",\\\"kind\\\":\\\"IMAGE\\\"}," +
            "{\\\"url\\\":\\\"javascript:alert(1)\\\",\\\"label\\\":\\\"Bad\\\",\\\"kind\\\":\\\"LINK\\\"}," +
            "{\\\"url\\\":\\\"https://example.com/video.mp4\\\",\\\"label\\\":\\\"Demo\\\",\\\"kind\\\":\\\"VIDEO\\\"}]\""
        val parsed = BrowserUrlAndMediaUtils.parseMediaCandidatesJson(raw)
        assertEquals(2, parsed.size)
        assertEquals(BrowserMediaKind.IMAGE, parsed[0].kind)
        assertEquals(1200, parsed[0].widthPx)
        assertEquals(BrowserMediaKind.VIDEO, parsed[1].kind)
    }

    @Test
    fun formatSourceAttribution_formatsTitleAndUrl() {
        assertEquals(
            "Source: Android Docs (https://developer.android.com)",
            BrowserUrlAndMediaUtils.formatSourceAttribution("Android Docs", "https://developer.android.com"),
        )
    }
}
