package com.example

import com.example.data.updater.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateManagerTest {

    @Test
    fun normalizeRepoSlug_handlesUrlsAndSlugs() {
        assertEquals("octocat/mobant", AppUpdateManager.normalizeRepoSlug("octocat/mobant"))
        assertEquals("octocat/mobant", AppUpdateManager.normalizeRepoSlug("https://github.com/octocat/mobant"))
        assertEquals("octocat/mobant", AppUpdateManager.normalizeRepoSlug("https://github.com/octocat/mobant/releases/latest"))
        assertEquals("octocat/mobant", AppUpdateManager.normalizeRepoSlug("git@github.com:octocat/mobant.git"))
        assertEquals("", AppUpdateManager.normalizeRepoSlug("not-a-repo"))
    }

    @Test
    fun parseReleasesJson_andVersionComparison_detectsNewerBuild() {
        val sampleJson = """
            [
              {
                "id": 2001,
                "tag_name": "build-18",
                "name": "MOBANT v1.0.18",
                "body": "Automated APK build",
                "published_at": "2026-12-18T10:00:00Z",
                "html_url": "https://github.com/octocat/mobant/releases/tag/build-18",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "mobant.apk",
                    "size": 19400000,
                    "browser_download_url": "https://github.com/octocat/mobant/releases/download/build-18/mobant.apk"
                  }
                ]
              },
              {
                "id": 2000,
                "tag_name": "build-17",
                "name": "MOBANT v1.0.17",
                "body": "Draft release",
                "draft": true,
                "assets": []
              }
            ]
        """.trimIndent()

        val parsed = AppUpdateManager.parseReleasesJson(sampleJson)
        assertEquals(1, parsed.size)
        val latest = parsed.first()
        assertEquals("build-18", latest.tagName)
        assertEquals(18L, latest.remoteVersionCode)
        assertEquals("1.0.18", latest.remoteVersionName)
        assertNotNull(latest.apkAsset)
        assertEquals("mobant.apk", latest.apkAsset?.name)

        assertTrue(AppUpdateManager.isRemoteNewer(latest, installedVersionCode = 14L, installedVersionName = "1.0.14"))
        assertFalse(AppUpdateManager.isRemoteNewer(latest, installedVersionCode = 18L, installedVersionName = "1.0.18"))
        assertFalse(AppUpdateManager.isRemoteNewer(latest, installedVersionCode = 19L, installedVersionName = "1.0.19"))
    }
}
