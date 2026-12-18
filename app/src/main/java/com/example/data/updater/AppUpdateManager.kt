package com.example.data.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.BuildConfig
import com.example.ui.updater.GitHubApkAsset
import com.example.ui.updater.GitHubReleaseItem
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class InstalledBuildInfo(
    val versionCode: Long,
    val versionName: String,
    val applicationId: String,
)

sealed interface ReleaseFetchResult {
    data class Success(val releases: List<GitHubReleaseItem>) : ReleaseFetchResult
    data class Failure(
        val message: String,
        val isNotFoundOrPrivate: Boolean = false,
    ) : ReleaseFetchResult
}

object AppUpdateManager {

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val USER_AGENT = "MOBANT-Android-Updater/1.0"

    fun readInstalledBuildInfo(context: Context): InstalledBuildInfo {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            InstalledBuildInfo(
                versionCode = code,
                versionName = info.versionName ?: BuildConfig.VERSION_NAME,
                applicationId = context.packageName,
            )
        } catch (_: Exception) {
            InstalledBuildInfo(
                versionCode = BuildConfig.VERSION_CODE.toLong(),
                versionName = BuildConfig.VERSION_NAME,
                applicationId = BuildConfig.APPLICATION_ID,
            )
        }
    }

    fun normalizeRepoSlug(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""

        val cleaned = when {
            trimmed.startsWith("git@github.com:", ignoreCase = true) ->
                trimmed.substringAfter("git@github.com:")
            trimmed.contains("github.com/", ignoreCase = true) ->
                trimmed.substringAfter("github.com/")
            else -> trimmed
        }
            .removeSuffix(".git")
            .trim('/')

        val parts = cleaned.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return ""
        val owner = parts[0]
        val repo = parts[1]
        val validSegment = Regex("^[A-Za-z0-9_.-]+$")
        return if (validSegment.matches(owner) && validSegment.matches(repo)) {
            "$owner/$repo"
        } else {
            ""
        }
    }

    fun parseBuildNumber(tagName: String, title: String): Long? {
        Regex("""^build-(\d+)$""", RegexOption.IGNORE_CASE).find(tagName.trim())?.let { match ->
            return match.groupValues[1].toLongOrNull()
        }
        Regex("""\b1\.0\.(\d+)\b""").find(title)?.let { match ->
            return match.groupValues[1].toLongOrNull()
        }
        Regex("""^v?1\.0\.(\d+)$""", RegexOption.IGNORE_CASE).find(tagName.trim())?.let { match ->
            return match.groupValues[1].toLongOrNull()
        }
        return null
    }

    fun extractVersionName(tagName: String, title: String): String {
        Regex("""v?(\d+\.\d+\.\d+)""").find(title)?.let { match ->
            return match.groupValues[1]
        }
        Regex("""v?(\d+\.\d+\.\d+)""").find(tagName)?.let { match ->
            return match.groupValues[1]
        }
        return tagName.ifBlank { title.ifBlank { "unknown" } }
    }

    fun parseSemVerParts(version: String): List<Int>? {
        val match = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""").find(version) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: 0
        return listOf(major, minor, patch)
    }

    fun isRemoteNewer(
        remote: GitHubReleaseItem,
        installedVersionCode: Long,
        installedVersionName: String,
    ): Boolean {
        val remoteCode = remote.remoteVersionCode
        if (remoteCode != null) {
            return remoteCode > installedVersionCode
        }
        val remoteParts = parseSemVerParts(remote.remoteVersionName)
        val installedParts = parseSemVerParts(installedVersionName)
        if (remoteParts != null && installedParts != null) {
            for (i in 0 until 3) {
                if (remoteParts[i] != installedParts[i]) {
                    return remoteParts[i] > installedParts[i]
                }
            }
            return false
        }
        return remote.tagName.isNotBlank() &&
            remote.tagName != "build-$installedVersionCode" &&
            remote.tagName != installedVersionName
    }

    fun parseReleasesJson(jsonBody: String): List<GitHubReleaseItem> {
        val array = JSONArray(jsonBody)
        val results = mutableListOf<GitHubReleaseItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft", false)) continue

            val tagName = obj.optString("tag_name", "").trim()
            val title = obj.optString("name", "").trim().ifBlank { tagName }
            val body = obj.optString("body", "").trim()
            val publishedAt = obj.optString("published_at", "").trim()
            val htmlUrl = obj.optString("html_url", "").trim()
            val isPrerelease = obj.optBoolean("prerelease", false)
            val assetsArray = obj.optJSONArray("assets")
            val apkAsset = pickBestApkAsset(assetsArray)

            results.add(
                GitHubReleaseItem(
                    id = obj.optLong("id", i.toLong()),
                    tagName = tagName,
                    title = title,
                    body = body,
                    publishedAt = publishedAt,
                    htmlUrl = htmlUrl,
                    isPrerelease = isPrerelease,
                    remoteVersionCode = parseBuildNumber(tagName, title),
                    remoteVersionName = extractVersionName(tagName, title),
                    apkAsset = apkAsset,
                ),
            )
        }
        return results
    }

    private fun pickBestApkAsset(assetsArray: JSONArray?): GitHubApkAsset? {
        if (assetsArray == null) return null
        val apkAssets = mutableListOf<GitHubApkAsset>()
        for (j in 0 until assetsArray.length()) {
            val assetObj = assetsArray.optJSONObject(j) ?: continue
            val name = assetObj.optString("name", "").trim()
            val url = assetObj.optString("browser_download_url", "").trim()
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                apkAssets.add(
                    GitHubApkAsset(
                        name = name,
                        downloadUrl = url,
                        sizeBytes = assetObj.optLong("size", 0L),
                    ),
                )
            }
        }
        return apkAssets.firstOrNull { it.name.equals("mobant.apk", ignoreCase = true) }
            ?: apkAssets.firstOrNull()
    }

    suspend fun fetchReleases(repoSlug: String): ReleaseFetchResult = withContext(Dispatchers.IO) {
        val normalized = normalizeRepoSlug(repoSlug)
        if (normalized.isEmpty()) {
            return@withContext ReleaseFetchResult.Failure("Enter a valid GitHub repository (owner/repo).")
        }

        val apiUrl = "https://api.github.com/repos/$normalized/releases?per_page=12"
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = connection.responseCode
            if (code in 200..299) {
                val payload = connection.inputStream.bufferedReader().use { it.readText() }
                val releases = parseReleasesJson(payload)
                ReleaseFetchResult.Success(releases)
            } else if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                ReleaseFetchResult.Failure(
                    message = "No public releases found for $normalized. If the repo is private or has no releases yet, use 'Open Releases in Browser'.",
                    isNotFoundOrPrivate = true,
                )
            } else if (code == 403 || code == 429) {
                ReleaseFetchResult.Failure(
                    message = "GitHub API rate limit reached (HTTP $code). Try again shortly or open Releases in your browser.",
                )
            } else {
                ReleaseFetchResult.Failure(
                    message = "GitHub returned HTTP $code while checking $normalized.",
                )
            }
        } catch (err: IOException) {
            ReleaseFetchResult.Failure(
                message = "Network error while checking updates: ${err.message ?: "check connection"}",
            )
        } catch (err: Exception) {
            ReleaseFetchResult.Failure(
                message = "Could not parse GitHub releases: ${err.message ?: "unexpected error"}",
            )
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadApkToFile(
        downloadUrl: String,
        targetFile: File,
        onProgress: (Float?) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        var currentUrl = downloadUrl
        var redirects = 0
        var connection: HttpURLConnection? = null
        try {
            while (redirects < 5) {
                connection?.disconnect()
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream")
                }
                connection = conn
                val status = conn.responseCode
                if (status in 300..399) {
                    val nextLocation = conn.getHeaderField("Location") ?: return@withContext false
                    currentUrl = URL(URL(currentUrl), nextLocation).toString()
                    redirects++
                    continue
                }
                if (status !in 200..299) {
                    return@withContext false
                }

                val totalBytes = conn.contentLengthLong
                targetFile.parentFile?.mkdirs()
                conn.inputStream.use { input ->
                    targetFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastReported = -1f
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val fraction = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                if (fraction - lastReported >= 0.02f || fraction >= 1f) {
                                    lastReported = fraction
                                    onProgress(fraction)
                                }
                            } else if (lastReported < 0f) {
                                lastReported = 0f
                                onProgress(null)
                            }
                        }
                    }
                }
                return@withContext targetFile.exists() && targetFile.length() > 0L
            }
            false
        } catch (_: Exception) {
            targetFile.delete()
            false
        } finally {
            connection?.disconnect()
        }
    }

    fun openExternalUrl(context: Context, url: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
    }

    fun releasesPageUrl(repoSlug: String): String {
        val normalized = normalizeRepoSlug(repoSlug)
        return if (normalized.isNotEmpty()) {
            "https://github.com/$normalized/releases"
        } else {
            "https://github.com"
        }
    }

    fun directLatestApkUrl(repoSlug: String): String? {
        val normalized = normalizeRepoSlug(repoSlug)
        return if (normalized.isNotEmpty()) {
            "https://github.com/$normalized/releases/latest/download/mobant.apk"
        } else {
            null
        }
    }
}
