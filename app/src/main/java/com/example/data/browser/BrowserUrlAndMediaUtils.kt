package com.example.data.browser

import com.example.core.miniapp.ArtifactKind
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONArray

enum class BrowserMediaKind(val label: String) {
    IMAGE("Image"),
    VIDEO("Video"),
    AUDIO("Audio"),
    LINK("File"),
}

enum class BrowserMediaSource(val label: String) {
    DOM("DOM"),
    LIVE("Live"),
    BOTH("DOM + Live"),
}

data class BrowserMediaCandidate(
    val url: String,
    val label: String,
    val kind: BrowserMediaKind,
    val mimeHint: String = "",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val source: BrowserMediaSource = BrowserMediaSource.DOM,
    val isStreamSegment: Boolean = false,
    val contentLengthBytes: Long? = null,
    val httpStatusCode: Int? = null,
    val metadataChecked: Boolean = false,
    val discoveredAtMs: Long = 0L,
)

enum class BrowserMediaSort(val label: String) {
    DOM_ORDER("Page Order"),
    NEWEST_FIRST("Newest First"),
    LARGEST_FIRST("Largest Dimensions"),
    SMALLEST_FIRST("Smallest Dimensions"),
    FILE_SIZE_DESC("File Size"),
    NAME_ASC("Name A–Z"),
    NAME_DESC("Name Z–A"),
    TYPE("Type"),
    HOST("Domain"),
}

enum class BrowserMediaSizeFilter(val label: String) {
    ALL("All Sizes"),
    NO_TINY("No Tiny (≥100px)"),
    MEDIUM_PLUS("≥ 300px"),
    LARGE_PLUS("≥ 800px"),
}

sealed interface UrlValidationResult {
    data class Valid(val normalizedUrl: String, val isCleartextHttp: Boolean) : UrlValidationResult
    data class CleartextConfirmationRequired(val normalizedUrl: String) : UrlValidationResult
    data class Blocked(val reason: String) : UrlValidationResult
}

/**
 * Pure-Kotlin browser URL validation, download filename sanitization, MIME inference,
 * and one-shot DOM media-scan parsing so core security rules are JVM-testable without WebView.
 */
object BrowserUrlAndMediaUtils {
    const val DEFAULT_HOME_URL = "https://developer.android.com/docs"
    const val DOWNLOAD_FOLDER_NAME = "imports"
    const val DOWNLOAD_SUBFOLDER_NAME = "downloads"
    const val MAX_DOWNLOAD_BYTES = 250L * 1024L * 1024L // 250 MB safety cap
    const val MAX_TABS = 3
    const val MAX_MEDIA_CANDIDATES = 400

    private val NON_MEDIA_EXTENSIONS = setOf(
        "js", "mjs", "cjs", "css", "scss", "woff", "woff2", "ttf", "otf", "eot",
        "map", "ico", "html", "htm", "php", "asp", "aspx", "jsp",
    )

    private val STREAM_MANIFEST_EXTENSIONS = mapOf(
        "m3u8" to "application/vnd.apple.mpegurl",
        "mpd" to "application/dash+xml",
    )

    private val STREAM_SEGMENT_EXTENSIONS = setOf("ts", "m4s", "cmfv", "cmfa")

    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val BLOCKED_SCHEMES = setOf(
        "javascript",
        "data",
        "file",
        "content",
        "intent",
        "vbscript",
        "about",
        "jar",
    )

    private val MEDIA_EXTENSIONS_BY_KIND: Map<String, BrowserMediaKind> = mapOf(
        "png" to BrowserMediaKind.IMAGE,
        "jpg" to BrowserMediaKind.IMAGE,
        "jpeg" to BrowserMediaKind.IMAGE,
        "webp" to BrowserMediaKind.IMAGE,
        "gif" to BrowserMediaKind.IMAGE,
        "bmp" to BrowserMediaKind.IMAGE,
        "svg" to BrowserMediaKind.IMAGE,
        "avif" to BrowserMediaKind.IMAGE,
        "mp4" to BrowserMediaKind.VIDEO,
        "webm" to BrowserMediaKind.VIDEO,
        "mov" to BrowserMediaKind.VIDEO,
        "m4v" to BrowserMediaKind.VIDEO,
        "mkv" to BrowserMediaKind.VIDEO,
        "mp3" to BrowserMediaKind.AUDIO,
        "m4a" to BrowserMediaKind.AUDIO,
        "wav" to BrowserMediaKind.AUDIO,
        "ogg" to BrowserMediaKind.AUDIO,
        "flac" to BrowserMediaKind.AUDIO,
        "aac" to BrowserMediaKind.AUDIO,
        "pdf" to BrowserMediaKind.LINK,
        "zip" to BrowserMediaKind.LINK,
        "7z" to BrowserMediaKind.LINK,
        "csv" to BrowserMediaKind.LINK,
        "json" to BrowserMediaKind.LINK,
        "md" to BrowserMediaKind.LINK,
        "txt" to BrowserMediaKind.LINK,
    )

    private val MIME_TO_EXTENSION: Map<String, String> = mapOf(
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/gif" to "gif",
        "image/svg+xml" to "svg",
        "image/bmp" to "bmp",
        "image/avif" to "avif",
        "video/mp4" to "mp4",
        "video/webm" to "webm",
        "video/quicktime" to "mov",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "audio/wav" to "wav",
        "audio/ogg" to "ogg",
        "audio/flac" to "flac",
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/json" to "json",
        "text/plain" to "txt",
        "text/markdown" to "md",
        "text/csv" to "csv",
    )

    /**
     * Read-only one-shot DOM scanner executed only when the user taps "Find Media".
     * Avoids exposing any permanent @JavascriptInterface bridge to untrusted web pages.
     */
    const val MEDIA_SCAN_JAVASCRIPT = """
(function() {
  var results = [];
  var seen = {};
  function add(url, label, kind, mime, w, h) {
    if (!url || typeof url !== 'string') return;
    var trimmed = url.trim();
    if (!/^https?:\/\//i.test(trimmed)) return;
    if (seen[trimmed]) return;
    seen[trimmed] = true;
    results.push({
      url: trimmed,
      label: (label || '').trim().slice(0, 120),
      kind: kind,
      mime: (mime || '').trim().slice(0, 64),
      w: w || 0,
      h: h || 0
    });
  }
  document.querySelectorAll('img').forEach(function(el) {
    var src = el.currentSrc || el.getAttribute('src') || el.getAttribute('data-src');
    add(src, el.alt || el.title || '', 'IMAGE', '', el.naturalWidth || 0, el.naturalHeight || 0);
  });
  document.querySelectorAll('video').forEach(function(el) {
    var src = el.currentSrc || el.getAttribute('src');
    add(src, el.title || el.getAttribute('aria-label') || 'Video', 'VIDEO', el.getAttribute('type') || 'video/mp4', el.videoWidth || 0, el.videoHeight || 0);
    el.querySelectorAll('source').forEach(function(s) {
      add(s.src || s.getAttribute('src'), el.title || 'Video source', 'VIDEO', s.type || '', el.videoWidth || 0, el.videoHeight || 0);
    });
  });
  document.querySelectorAll('audio').forEach(function(el) {
    var src = el.currentSrc || el.getAttribute('src');
    add(src, el.title || el.getAttribute('aria-label') || 'Audio', 'AUDIO', el.getAttribute('type') || 'audio/mpeg', 0, 0);
    el.querySelectorAll('source').forEach(function(s) {
      add(s.src || s.getAttribute('src'), el.title || 'Audio source', 'AUDIO', s.type || '', 0, 0);
    });
  });
  var fileRe = /\.(png|jpe?g|webp|gif|svg|avif|mp4|webm|mov|m4v|mp3|m4a|wav|ogg|flac|pdf|zip|7z|csv|json|md|txt)(\?|#|$)/i;
  document.querySelectorAll('a[href]').forEach(function(a) {
    var href = a.href || a.getAttribute('href');
    if (href && fileRe.test(href)) {
      add(href, a.textContent || a.title || '', 'LINK', '', 0, 0);
    }
  });
  return JSON.stringify(results.slice(0, 120));
})();
"""

    fun isSafeWebScheme(url: String): Boolean {
        val trimmed = url.trim()
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return false
        val scheme = trimmed.substring(0, colonIdx).lowercase(Locale.ROOT)
        return scheme == "https" || scheme == "http"
    }

    fun isBlockedScheme(raw: String): Boolean {
        val trimmed = raw.trim()
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return false
        val scheme = trimmed.substring(0, colonIdx).lowercase(Locale.ROOT)
        return scheme in BLOCKED_SCHEMES
    }

    fun isCleartextHttp(url: String): Boolean =
        url.trim().lowercase(Locale.ROOT).startsWith("http://")

    fun normalizeAndValidateUrl(
        rawInput: String,
        allowCleartextHttp: Boolean = false,
    ): UrlValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult.Blocked("Enter a web address or search query.")
        }

        val colonIdx = trimmed.indexOf(':')
        val hasScheme = colonIdx > 0 && trimmed.substring(0, colonIdx).all {
            it.isLetterOrDigit() || it == '+' || it == '-' || it == '.'
        } && (trimmed.length > colonIdx + 1)

        if (hasScheme) {
            val scheme = trimmed.substring(0, colonIdx).lowercase(Locale.ROOT)
            if (scheme in BLOCKED_SCHEMES) {
                return UrlValidationResult.Blocked("Blocked unsafe link scheme: $scheme:")
            }
            if (scheme != "https" && scheme != "http") {
                return UrlValidationResult.Blocked("Only http:// and https:// links can open here.")
            }
            val parsed = runCatching { URI(trimmed) }.getOrNull()
            if (parsed == null || parsed.host.isNullOrBlank()) {
                return UrlValidationResult.Blocked("Invalid web address.")
            }
            return if (scheme == "http" && !allowCleartextHttp) {
                UrlValidationResult.CleartextConfirmationRequired(parsed.toString())
            } else {
                UrlValidationResult.Valid(parsed.toString(), isCleartextHttp = scheme == "http")
            }
        }

        val looksLikeHost = !trimmed.contains(' ') &&
            (trimmed.contains('.') || trimmed.equals("localhost", ignoreCase = true))

        val candidate = if (looksLikeHost) {
            "https://$trimmed"
        } else {
            val encoded = URLEncoder.encode(trimmed, Charsets.UTF_8.name())
            "https://duckduckgo.com/?q=$encoded"
        }
        val parsed = runCatching { URI(candidate) }.getOrNull()
            ?: return UrlValidationResult.Blocked("Could not parse address.")
        return UrlValidationResult.Valid(parsed.toString(), isCleartextHttp = false)
    }

    fun isDownloadableBlobOrData(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.ROOT)
        return lower.startsWith("blob:") || lower.startsWith("data:")
    }

    fun sanitizeDownloadFileName(
        rawName: String?,
        contentDisposition: String? = null,
        url: String = "",
        mimeType: String? = null,
    ): String {
        val fromDisposition = extractFileNameFromContentDisposition(contentDisposition)
        val fromUrl = runCatching {
            val path = URI(url).path.orEmpty()
            val last = path.substringAfterLast('/', "")
            if (last.isNotBlank()) URLDecoder.decode(last, Charsets.UTF_8.name()) else ""
        }.getOrDefault("")

        var baseName = listOf(rawName, fromDisposition, fromUrl)
            .firstOrNull { !it.isNullOrBlank() }
            .orEmpty()
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace(Regex("[\\r\\n\\t\\x00-\\x1F\\x7F]"), "")
            .replace(Regex("[/:*?\"<>|]"), "_")
            .replace("..", "_")
            .trim()
            .trimStart('.')

        if (baseName.isBlank()) {
            baseName = "download_${System.currentTimeMillis()}"
        }

        if (baseName.length > 100) {
            val ext = baseName.substringAfterLast('.', "")
            val stem = baseName.substringBeforeLast('.', baseName)
            baseName = if (ext.isNotEmpty() && ext.length <= 8 && stem != baseName) {
                "${stem.take(90)}.$ext"
            } else {
                baseName.take(100)
            }
        }

        val currentExt = baseName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val hasReasonableExt = currentExt.isNotEmpty() && currentExt != baseName.lowercase(Locale.ROOT) && currentExt.length <= 8
        if (!hasReasonableExt) {
            val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val inferredExt = MIME_TO_EXTENSION[normalizedMime]
            if (!inferredExt.isNullOrBlank()) {
                baseName = "$baseName.$inferredExt"
            }
        }
        return baseName
    }

    private fun extractFileNameFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("filename\\*\\s*=\\s*UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
            .find(header)
        if (utf8Match != null) {
            val decoded = runCatching {
                URLDecoder.decode(utf8Match.groupValues[1].trim().trim('"'), Charsets.UTF_8.name())
            }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }
        val plainMatch = Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
            .find(header)
        return plainMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    fun inferArtifactKindAndMime(
        fileName: String,
        headerMime: String?,
    ): Pair<ArtifactKind, String> {
        val cleanHeader = headerMime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)

        val resolvedMime = cleanHeader ?: when (ext) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "bmp" -> "image/bmp"
            "avif" -> "image/avif"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "m4v" -> "video/x-m4v"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "flac" -> "audio/flac"
            "aac" -> "audio/aac"
            "pdf" -> "application/pdf"
            "json" -> "application/json"
            "md", "markdown" -> "text/markdown"
            "csv" -> "text/csv"
            "txt" -> "text/plain"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }

        val kind = when {
            resolvedMime.startsWith("image/") -> ArtifactKind.PHOTO
            resolvedMime.startsWith("video/") -> ArtifactKind.VIDEO
            resolvedMime == "application/pdf" ||
                resolvedMime.startsWith("text/") ||
                resolvedMime == "application/json" -> ArtifactKind.DOCUMENT
            else -> ArtifactKind.OTHER
        }
        return kind to resolvedMime
    }

    fun parseMediaCandidatesJson(rawEvalResult: String): List<BrowserMediaCandidate> {
        val unwrapped = unwrapEvaluateJsString(rawEvalResult) ?: return emptyList()
        val array = runCatching { JSONArray(unwrapped) }.getOrNull() ?: return emptyList()
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<BrowserMediaCandidate>()

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val url = obj.optString("url").trim()
            if (!isSafeWebScheme(url) || !seen.add(url)) continue
            val rawKind = obj.optString("kind").uppercase(Locale.ROOT)
            val ext = url.substringBefore('#').substringBefore('?')
                .substringAfterLast('/', "")
                .substringAfterLast('.', "")
                .lowercase(Locale.ROOT)

            val kind = when (rawKind) {
                "IMAGE" -> BrowserMediaKind.IMAGE
                "VIDEO" -> BrowserMediaKind.VIDEO
                "AUDIO" -> BrowserMediaKind.AUDIO
                else -> MEDIA_EXTENSIONS_BY_KIND[ext] ?: BrowserMediaKind.LINK
            }
            val fallbackName = sanitizeDownloadFileName(rawName = null, url = url)
            val label = obj.optString("label").trim().ifEmpty { fallbackName }
            items.add(
                BrowserMediaCandidate(
                    url = url,
                    label = label.take(80),
                    kind = kind,
                    mimeHint = obj.optString("mime").trim(),
                    widthPx = obj.optInt("w", 0).coerceAtLeast(0),
                    heightPx = obj.optInt("h", 0).coerceAtLeast(0),
                    source = BrowserMediaSource.DOM,
                    isStreamSegment = ext in STREAM_SEGMENT_EXTENSIONS,
                    discoveredAtMs = System.currentTimeMillis(),
                ),
            )
        }
        return items
    }

    /**
     * Classifies a passive WebView subresource request into a media candidate without
     * proxying or altering the network request.
     */
    fun classifyLiveRequest(
        url: String,
        method: String?,
        acceptHeader: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): BrowserMediaCandidate? {
        val trimmedUrl = url.trim()
        if (!isSafeWebScheme(trimmedUrl)) return null
        val normalizedMethod = method?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (normalizedMethod.isNotEmpty() && normalizedMethod != "GET") return null

        val ext = extractExtension(trimmedUrl)
        val accept = acceptHeader?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val acceptMimeKind = when {
            accept.contains("image/") && !accept.contains("text/html") -> BrowserMediaKind.IMAGE
            accept.contains("video/") -> BrowserMediaKind.VIDEO
            accept.contains("audio/") -> BrowserMediaKind.AUDIO
            else -> null
        }

        val manifestMime = STREAM_MANIFEST_EXTENSIONS[ext]
        val isSegment = ext in STREAM_SEGMENT_EXTENSIONS

        if (ext in NON_MEDIA_EXTENSIONS && acceptMimeKind == null) return null

        val kind = when {
            manifestMime != null -> BrowserMediaKind.VIDEO
            isSegment -> BrowserMediaKind.VIDEO
            ext in MEDIA_EXTENSIONS_BY_KIND -> MEDIA_EXTENSIONS_BY_KIND.getValue(ext)
            acceptMimeKind != null -> acceptMimeKind
            else -> return null
        }

        val mimeHint = when {
            manifestMime != null -> manifestMime
            isSegment && ext == "ts" -> "video/mp2t"
            isSegment -> "video/iso.segment"
            acceptMimeKind == BrowserMediaKind.IMAGE && accept.startsWith("image/") -> accept.substringBefore(',').substringBefore(';').trim()
            acceptMimeKind == BrowserMediaKind.VIDEO && accept.startsWith("video/") -> accept.substringBefore(',').substringBefore(';').trim()
            acceptMimeKind == BrowserMediaKind.AUDIO && accept.startsWith("audio/") -> accept.substringBefore(',').substringBefore(';').trim()
            else -> ""
        }

        val fallbackName = sanitizeDownloadFileName(rawName = null, url = trimmedUrl)
        return BrowserMediaCandidate(
            url = trimmedUrl,
            label = fallbackName.take(80),
            kind = kind,
            mimeHint = mimeHint,
            source = BrowserMediaSource.LIVE,
            isStreamSegment = isSegment,
            discoveredAtMs = nowMs,
        )
    }

    /**
     * Merges DOM-scanned and live-intercepted candidates by URL, preserving the richest
     * available label, dimensions, source badge, and probed HTTP metadata.
     */
    fun mergeMediaCandidates(
        existing: List<BrowserMediaCandidate>,
        incoming: List<BrowserMediaCandidate>,
        maxItems: Int = MAX_MEDIA_CANDIDATES,
    ): List<BrowserMediaCandidate> {
        if (incoming.isEmpty()) return existing
        if (existing.isEmpty()) return incoming.distinctBy { it.url }.take(maxItems)

        val map = LinkedHashMap<String, BrowserMediaCandidate>(existing.size + incoming.size)
        existing.forEach { map[it.url] = it }

        for (next in incoming) {
            val prev = map[next.url]
            if (prev == null) {
                if (map.size < maxItems) {
                    map[next.url] = next
                }
                continue
            }

            val mergedSource = when {
                prev.source == BrowserMediaSource.BOTH || next.source == BrowserMediaSource.BOTH -> BrowserMediaSource.BOTH
                prev.source != next.source -> BrowserMediaSource.BOTH
                else -> prev.source
            }
            val preferNextLabel = prev.source == BrowserMediaSource.LIVE &&
                next.source != BrowserMediaSource.LIVE &&
                next.label.isNotBlank()
            val mergedMime = when {
                next.metadataChecked && next.mimeHint.isNotBlank() -> next.mimeHint
                prev.metadataChecked && prev.mimeHint.isNotBlank() -> prev.mimeHint
                prev.mimeHint.isNotBlank() -> prev.mimeHint
                else -> next.mimeHint
            }
            val mergedKind = when {
                next.metadataChecked -> next.kind
                prev.metadataChecked -> prev.kind
                prev.kind != BrowserMediaKind.LINK -> prev.kind
                else -> next.kind
            }
            val discoveredAt = listOf(prev.discoveredAtMs, next.discoveredAtMs)
                .filter { it > 0L }
                .minOrNull() ?: 0L

            map[next.url] = prev.copy(
                label = if (preferNextLabel) next.label else prev.label.ifBlank { next.label },
                kind = mergedKind,
                mimeHint = mergedMime,
                widthPx = maxOf(prev.widthPx, next.widthPx),
                heightPx = maxOf(prev.heightPx, next.heightPx),
                source = mergedSource,
                isStreamSegment = prev.isStreamSegment || next.isStreamSegment,
                contentLengthBytes = next.contentLengthBytes ?: prev.contentLengthBytes,
                httpStatusCode = next.httpStatusCode ?: prev.httpStatusCode,
                metadataChecked = prev.metadataChecked || next.metadataChecked,
                discoveredAtMs = discoveredAt,
            )
        }
        return map.values.toList()
    }

    fun applyMetadataProbe(
        candidate: BrowserMediaCandidate,
        statusCode: Int?,
        contentTypeHeader: String?,
        contentLengthBytes: Long?,
    ): BrowserMediaCandidate {
        val cleanMime = contentTypeHeader?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        val resolvedKind = when {
            cleanMime == null -> candidate.kind
            cleanMime.startsWith("image/") -> BrowserMediaKind.IMAGE
            cleanMime.startsWith("video/") -> BrowserMediaKind.VIDEO
            cleanMime.startsWith("audio/") -> BrowserMediaKind.AUDIO
            cleanMime == "application/vnd.apple.mpegurl" || cleanMime == "application/dash+xml" -> BrowserMediaKind.VIDEO
            cleanMime == "application/pdf" -> BrowserMediaKind.LINK
            else -> candidate.kind
        }
        val validLength = contentLengthBytes?.takeIf { it >= 0L }
        return candidate.copy(
            kind = resolvedKind,
            mimeHint = cleanMime ?: candidate.mimeHint,
            contentLengthBytes = validLength ?: candidate.contentLengthBytes,
            httpStatusCode = statusCode ?: candidate.httpStatusCode,
            metadataChecked = true,
        )
    }

    /**
     * WebView.evaluateJavascript() returns a JSON-encoded string literal (e.g. "\"[{...}]\"").
     * Safely unwraps one level of JSON string quoting without external dependencies.
     */
    internal fun unwrapEvaluateJsString(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) return trimmed
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return runCatching {
                JSONArray("[$trimmed]").getString(0)
            }.getOrNull()
        }
        return null
    }

    fun formatSourceAttribution(pageTitle: String, pageUrl: String): String {
        val cleanTitle = pageTitle.trim().take(120)
        val cleanUrl = pageUrl.trim().take(320)
        return when {
            cleanTitle.isNotEmpty() && cleanUrl.isNotEmpty() -> "Source: $cleanTitle ($cleanUrl)"
            cleanUrl.isNotEmpty() -> "Source: $cleanUrl"
            cleanTitle.isNotEmpty() -> "Source: $cleanTitle"
            else -> ""
        }
    }

    fun displayHostFor(url: String): String {
        val parsed = runCatching { URI(url) }.getOrNull() ?: return url
        return parsed.host?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: url
    }

    fun extractExtension(url: String): String {
        val cleanPath = runCatching { URI(url).path.orEmpty() }
            .getOrElse { url.substringBefore('#').substringBefore('?') }
        val fileName = cleanPath.substringAfterLast('/', "")
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == fileName.lastIndex) return ""
        val ext = fileName.substring(dotIdx + 1).lowercase(Locale.ROOT)
        return if (ext.length in 1..6 && ext.all { it.isLetterOrDigit() }) ext else ""
    }

    fun distinctMediaHostsWithCounts(candidates: List<BrowserMediaCandidate>): List<Pair<String, Int>> {
        if (candidates.isEmpty()) return emptyList()
        val counts = LinkedHashMap<String, Int>()
        candidates.forEach { candidate ->
            val host = displayHostFor(candidate.url).trim()
            if (host.isNotEmpty()) {
                counts[host] = (counts[host] ?: 0) + 1
            }
        }
        return counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase(Locale.ROOT) })
            .map { it.key to it.value }
    }

    fun distinctMediaExtensionsWithCounts(candidates: List<BrowserMediaCandidate>): List<Pair<String, Int>> {
        if (candidates.isEmpty()) return emptyList()
        val counts = LinkedHashMap<String, Int>()
        candidates.forEach { candidate ->
            val ext = extractExtension(candidate.url)
            if (ext.isNotEmpty()) {
                counts[ext] = (counts[ext] ?: 0) + 1
            }
        }
        return counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
    }

    fun filterAndSortMediaCandidates(
        candidates: List<BrowserMediaCandidate>,
        kindFilter: BrowserMediaKind? = null,
        query: String = "",
        sizeFilter: BrowserMediaSizeFilter = BrowserMediaSizeFilter.ALL,
        hostFilter: String? = null,
        extensionFilter: String? = null,
        sourceFilter: BrowserMediaSource? = null,
        hideStreamSegments: Boolean = false,
        selectedOnly: Boolean = false,
        selectedUrls: Set<String> = emptySet(),
        sort: BrowserMediaSort = BrowserMediaSort.DOM_ORDER,
    ): List<BrowserMediaCandidate> {
        val normalizedQuery = query.trim().lowercase(Locale.ROOT)
        val normalizedHost = hostFilter?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)
        val normalizedExt = extensionFilter?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)

        val filtered = candidates.filter { item ->
            if (kindFilter != null && item.kind != kindFilter) return@filter false
            if (hideStreamSegments && item.isStreamSegment) return@filter false
            if (selectedOnly && item.url !in selectedUrls) return@filter false

            when (sourceFilter) {
                null -> Unit
                BrowserMediaSource.DOM -> if (item.source == BrowserMediaSource.LIVE) return@filter false
                BrowserMediaSource.LIVE -> if (item.source == BrowserMediaSource.DOM) return@filter false
                BrowserMediaSource.BOTH -> if (item.source != BrowserMediaSource.BOTH) return@filter false
            }

            val maxDim = maxOf(item.widthPx, item.heightPx)
            when (sizeFilter) {
                BrowserMediaSizeFilter.ALL -> Unit
                BrowserMediaSizeFilter.NO_TINY -> {
                    if (maxDim in 1 until 100) return@filter false
                }
                BrowserMediaSizeFilter.MEDIUM_PLUS -> {
                    if (maxDim < 300) return@filter false
                }
                BrowserMediaSizeFilter.LARGE_PLUS -> {
                    if (maxDim < 800) return@filter false
                }
            }

            if (normalizedHost != null) {
                val itemHost = displayHostFor(item.url).lowercase(Locale.ROOT)
                if (itemHost != normalizedHost) return@filter false
            }

            if (normalizedExt != null) {
                if (extractExtension(item.url) != normalizedExt) return@filter false
            }

            if (normalizedQuery.isNotEmpty()) {
                val matchesLabel = item.label.lowercase(Locale.ROOT).contains(normalizedQuery)
                val matchesUrl = item.url.lowercase(Locale.ROOT).contains(normalizedQuery)
                val matchesMime = item.mimeHint.lowercase(Locale.ROOT).contains(normalizedQuery)
                val matchesHost = displayHostFor(item.url).lowercase(Locale.ROOT).contains(normalizedQuery)
                if (!matchesLabel && !matchesUrl && !matchesMime && !matchesHost) return@filter false
            }

            true
        }

        return when (sort) {
            BrowserMediaSort.DOM_ORDER -> filtered
            BrowserMediaSort.NEWEST_FIRST -> filtered.sortedByDescending { it.discoveredAtMs }
            BrowserMediaSort.LARGEST_FIRST -> filtered.sortedWith(
                compareByDescending<BrowserMediaCandidate> { it.widthPx.toLong() * it.heightPx.toLong() }
                    .thenBy { it.label.lowercase(Locale.ROOT) },
            )
            BrowserMediaSort.SMALLEST_FIRST -> filtered.sortedWith(
                compareBy<BrowserMediaCandidate> {
                    val area = it.widthPx.toLong() * it.heightPx.toLong()
                    if (area > 0L) 0 else 1
                }.thenBy { it.widthPx.toLong() * it.heightPx.toLong() }
                    .thenBy { it.label.lowercase(Locale.ROOT) },
            )
            BrowserMediaSort.FILE_SIZE_DESC -> filtered.sortedWith(
                compareByDescending<BrowserMediaCandidate> { it.contentLengthBytes ?: -1L }
                    .thenBy { it.label.lowercase(Locale.ROOT) },
            )
            BrowserMediaSort.NAME_ASC -> filtered.sortedBy { it.label.lowercase(Locale.ROOT) }
            BrowserMediaSort.NAME_DESC -> filtered.sortedByDescending { it.label.lowercase(Locale.ROOT) }
            BrowserMediaSort.TYPE -> filtered.sortedWith(
                compareBy<BrowserMediaCandidate> { it.kind.ordinal }
                    .thenBy { it.label.lowercase(Locale.ROOT) },
            )
            BrowserMediaSort.HOST -> filtered.sortedWith(
                compareBy<BrowserMediaCandidate> { displayHostFor(it.url).lowercase(Locale.ROOT) }
                    .thenBy { it.label.lowercase(Locale.ROOT) },
            )
        }
    }

    fun formatUrlsForCopy(
        candidates: List<BrowserMediaCandidate>,
        includeLabels: Boolean = false,
    ): String {
        if (candidates.isEmpty()) return ""
        return if (includeLabels) {
            candidates.joinToString("\n") { "${it.label}\n${it.url}" }
        } else {
            candidates.joinToString("\n") { it.url }
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
