package com.example.browser

import com.example.core.miniapp.ArtifactKind
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaMetadataProbe
import com.example.data.browser.BrowserMediaSizeFilter
import com.example.data.browser.BrowserMediaSort
import com.example.data.browser.BrowserMediaSource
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

    @Test
    fun extractExtension_parsesUrlPathSafely() {
        assertEquals("png", BrowserUrlAndMediaUtils.extractExtension("https://cdn.example.com/a/hero.PNG?w=800#top"))
        assertEquals("mp4", BrowserUrlAndMediaUtils.extractExtension("https://media.example.org/clip.mp4"))
        assertEquals("", BrowserUrlAndMediaUtils.extractExtension("https://example.com/no-extension"))
        assertEquals("", BrowserUrlAndMediaUtils.extractExtension("https://example.com/file.verylongextension"))
    }

    @Test
    fun filterAndSortMediaCandidates_filtersByQuerySizeHostExtensionAndSelected() {
        val items = listOf(
            BrowserMediaCandidate("https://www.cdn.example.com/icon.png", "Tiny Icon", BrowserMediaKind.IMAGE, widthPx = 32, heightPx = 32),
            BrowserMediaCandidate("https://cdn.example.com/hero.jpg", "Hero Banner", BrowserMediaKind.IMAGE, widthPx = 1600, heightPx = 900),
            BrowserMediaCandidate("https://assets.other.dev/mid.png", "Mid Diagram", BrowserMediaKind.IMAGE, widthPx = 500, heightPx = 400),
            BrowserMediaCandidate("https://assets.other.dev/guide.pdf", "Guide PDF", BrowserMediaKind.LINK, mimeHint = "application/pdf"),
        )

        val noTiny = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            sizeFilter = BrowserMediaSizeFilter.NO_TINY,
        )
        assertEquals(3, noTiny.size)
        assertFalse(noTiny.any { it.label == "Tiny Icon" })

        val largePlus = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            sizeFilter = BrowserMediaSizeFilter.LARGE_PLUS,
        )
        assertEquals(listOf("Hero Banner"), largePlus.map { it.label })

        val byHost = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            hostFilter = "cdn.example.com",
        )
        assertEquals(2, byHost.size)

        val byExt = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            extensionFilter = "png",
        )
        assertEquals(2, byExt.size)

        val byQuery = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            query = "pdf",
        )
        assertEquals(listOf("Guide PDF"), byQuery.map { it.label })

        val selectedOnly = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            selectedOnly = true,
            selectedUrls = setOf("https://assets.other.dev/mid.png"),
        )
        assertEquals(listOf("Mid Diagram"), selectedOnly.map { it.label })

        val largestFirst = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            sort = BrowserMediaSort.LARGEST_FIRST,
        )
        assertEquals("Hero Banner", largestFirst.first().label)
        assertEquals("Mid Diagram", largestFirst[1].label)

        val nameAsc = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = items,
            sort = BrowserMediaSort.NAME_ASC,
        )
        assertEquals(listOf("Guide PDF", "Hero Banner", "Mid Diagram", "Tiny Icon"), nameAsc.map { it.label })
    }

    @Test
    fun distinctHostsExtensionsAndFormatUrlsForCopy_workAsExpected() {
        val items = listOf(
            BrowserMediaCandidate("https://www.alpha.com/a.png", "Alpha A", BrowserMediaKind.IMAGE),
            BrowserMediaCandidate("https://alpha.com/b.jpg", "Alpha B", BrowserMediaKind.IMAGE),
            BrowserMediaCandidate("https://beta.com/c.png", "Beta C", BrowserMediaKind.IMAGE),
        )
        assertEquals(listOf("alpha.com" to 2, "beta.com" to 1), BrowserUrlAndMediaUtils.distinctMediaHostsWithCounts(items))
        assertEquals(listOf("png" to 2, "jpg" to 1), BrowserUrlAndMediaUtils.distinctMediaExtensionsWithCounts(items))
        assertEquals(
            "https://www.alpha.com/a.png\nhttps://alpha.com/b.jpg\nhttps://beta.com/c.png",
            BrowserUrlAndMediaUtils.formatUrlsForCopy(items, includeLabels = false),
        )
        assertEquals(
            "Alpha A\nhttps://www.alpha.com/a.png\nAlpha B\nhttps://alpha.com/b.jpg\nBeta C\nhttps://beta.com/c.png",
            BrowserUrlAndMediaUtils.formatUrlsForCopy(items, includeLabels = true),
        )
    }

    @Test
    fun classifyLiveRequest_handlesMediaAcceptStreamsAndFiltersNoise() {
        val extlessImg = BrowserUrlAndMediaUtils.classifyLiveRequest(
            url = "https://cdn.example.com/asset?id=9482",
            method = "GET",
            acceptHeader = "image/avif,image/webp,*/*;q=0.8",
            nowMs = 100L,
        )
        assertEquals(BrowserMediaKind.IMAGE, extlessImg?.kind)
        assertEquals(BrowserMediaSource.LIVE, extlessImg?.source)
        assertFalse(extlessImg?.isStreamSegment == true)

        val hlsManifest = BrowserUrlAndMediaUtils.classifyLiveRequest(
            url = "https://stream.example.com/master.m3u8",
            method = "GET",
            acceptHeader = "*/*",
        )
        assertEquals(BrowserMediaKind.VIDEO, hlsManifest?.kind)
        assertEquals("application/vnd.apple.mpegurl", hlsManifest?.mimeHint)
        assertFalse(hlsManifest?.isStreamSegment == true)

        val hlsSegment = BrowserUrlAndMediaUtils.classifyLiveRequest(
            url = "https://stream.example.com/seg_001.ts",
            method = "GET",
            acceptHeader = "*/*",
        )
        assertEquals(BrowserMediaKind.VIDEO, hlsSegment?.kind)
        assertTrue(hlsSegment?.isStreamSegment == true)

        assertEquals(null, BrowserUrlAndMediaUtils.classifyLiveRequest("https://example.com/app.js", "GET", "*/*"))
        assertEquals(null, BrowserUrlAndMediaUtils.classifyLiveRequest("https://example.com/pic.png", "POST", "image/*"))
        assertEquals(null, BrowserUrlAndMediaUtils.classifyLiveRequest("data:image/png;base64,abc", "GET", "image/*"))
    }

    @Test
    fun mergeMediaCandidates_combinesDomAndLiveAndPreservesRichMetadata() {
        val liveItem = BrowserMediaCandidate(
            url = "https://cdn.example.com/photo",
            label = "photo",
            kind = BrowserMediaKind.IMAGE,
            source = BrowserMediaSource.LIVE,
            contentLengthBytes = 2048L,
            httpStatusCode = 200,
            metadataChecked = true,
            discoveredAtMs = 100L,
        )
        val domItem = BrowserMediaCandidate(
            url = "https://cdn.example.com/photo",
            label = "Mountain View",
            kind = BrowserMediaKind.IMAGE,
            widthPx = 1920,
            heightPx = 1080,
            source = BrowserMediaSource.DOM,
            discoveredAtMs = 200L,
        )
        val merged = BrowserUrlAndMediaUtils.mergeMediaCandidates(listOf(liveItem), listOf(domItem))
        assertEquals(1, merged.size)
        assertEquals(BrowserMediaSource.BOTH, merged[0].source)
        assertEquals("Mountain View", merged[0].label)
        assertEquals(1920, merged[0].widthPx)
        assertEquals(2048L, merged[0].contentLengthBytes)
        assertEquals(200, merged[0].httpStatusCode)
        assertEquals(100L, merged[0].discoveredAtMs)
    }

    @Test
    fun applyMetadataProbeAndSourceSegmentFilters_workAsExpected() {
        val raw = BrowserMediaCandidate(
            url = "https://cdn.example.com/item?id=1",
            label = "Item 1",
            kind = BrowserMediaKind.LINK,
            source = BrowserMediaSource.LIVE,
            discoveredAtMs = 500L,
        )
        val probed = BrowserUrlAndMediaUtils.applyMetadataProbe(
            candidate = raw,
            statusCode = 200,
            contentTypeHeader = "video/mp4; charset=utf-8",
            contentLengthBytes = 5_000_000L,
        )
        assertEquals(BrowserMediaKind.VIDEO, probed.kind)
        assertEquals("video/mp4", probed.mimeHint)
        assertEquals(5_000_000L, probed.contentLengthBytes)
        assertEquals(200, probed.httpStatusCode)
        assertTrue(probed.metadataChecked)

        val seg = BrowserMediaCandidate(
            url = "https://cdn.example.com/seg1.m4s",
            label = "seg1.m4s",
            kind = BrowserMediaKind.VIDEO,
            source = BrowserMediaSource.LIVE,
            isStreamSegment = true,
            discoveredAtMs = 600L,
        )
        val domOnly = BrowserMediaCandidate(
            url = "https://cdn.example.com/cover.jpg",
            label = "Cover",
            kind = BrowserMediaKind.IMAGE,
            source = BrowserMediaSource.DOM,
            contentLengthBytes = 100_000L,
            discoveredAtMs = 100L,
        )
        val list = listOf(domOnly, probed, seg)

        assertEquals(
            listOf("Item 1"),
            BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
                candidates = list,
                sourceFilter = BrowserMediaSource.LIVE,
                hideStreamSegments = true,
            ).map { it.label },
        )
        assertEquals(
            listOf("Item 1", "Cover", "seg1.m4s"),
            BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
                candidates = list,
                sort = BrowserMediaSort.FILE_SIZE_DESC,
            ).map { it.label },
        )
        assertEquals(
            listOf("seg1.m4s", "Item 1", "Cover"),
            BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
                candidates = list,
                sort = BrowserMediaSort.NEWEST_FIRST,
            ).map { it.label },
        )
        assertEquals(123456L, BrowserMediaMetadataProbe.parseContentRangeTotal("bytes 0-0/123456"))
        assertEquals(null, BrowserMediaMetadataProbe.parseContentRangeTotal("bytes 0-0/*"))
    }
}
