package com.example.data.browser

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class MediaMetadataProbeResult(
    val url: String,
    val statusCode: Int?,
    val contentType: String?,
    val contentLengthBytes: Long?,
)

/**
 * Lightweight on-demand HTTP HEAD (with 1-byte Range GET fallback) metadata checker
 * used to reveal real Content-Type, Content-Length, and status for media URLs captured
 * via passive WebView request interception.
 */
object BrowserMediaMetadataProbe {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun probe(
        url: String,
        refererUrl: String,
        cookieHeader: String?,
        userAgent: String?,
    ): MediaMetadataProbeResult = withContext(Dispatchers.IO) {
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(url)) {
            return@withContext MediaMetadataProbeResult(url, null, null, null)
        }

        val headResult = runRequest(
            url = url,
            refererUrl = refererUrl,
            cookieHeader = cookieHeader,
            userAgent = userAgent,
            useRangeGetFallback = false,
        )
        if (headResult.statusCode == 405 || headResult.statusCode == 501 ||
            (headResult.statusCode in 200..299 && headResult.contentLengthBytes == null && headResult.contentType.isNullOrBlank())
        ) {
            return@withContext runRequest(
                url = url,
                refererUrl = refererUrl,
                cookieHeader = cookieHeader,
                userAgent = userAgent,
                useRangeGetFallback = true,
            )
        }
        headResult
    }

    private fun runRequest(
        url: String,
        refererUrl: String,
        cookieHeader: String?,
        userAgent: String?,
        useRangeGetFallback: Boolean,
    ): MediaMetadataProbeResult {
        val request = Request.Builder()
            .url(url)
            .apply {
                if (useRangeGetFallback) {
                    get()
                    header("Range", "bytes=0-0")
                } else {
                    head()
                }
                if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent)
                if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
                if (BrowserUrlAndMediaUtils.isSafeWebScheme(refererUrl)) {
                    header("Referer", refererUrl)
                }
            }
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                val contentType = response.header("Content-Type")
                val rangeTotal = parseContentRangeTotal(response.header("Content-Range"))
                val headerLength = response.header("Content-Length")?.toLongOrNull()?.takeIf { it >= 0L }
                MediaMetadataProbeResult(
                    url = url,
                    statusCode = response.code,
                    contentType = contentType,
                    contentLengthBytes = rangeTotal ?: headerLength,
                )
            }
        }.getOrElse {
            MediaMetadataProbeResult(url, null, null, null)
        }
    }

    internal fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val totalPart = header.substringAfter('/', "").trim()
        if (totalPart.isEmpty() || totalPart == "*") return null
        return totalPart.toLongOrNull()?.takeIf { it >= 0L }
    }
}
