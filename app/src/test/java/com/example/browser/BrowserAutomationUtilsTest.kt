package com.example.browser

import com.example.data.browser.AutoActionType
import com.example.data.browser.AutoConsoleLevel
import com.example.data.browser.AutoElementRef
import com.example.data.browser.AutoStep
import com.example.data.browser.AutoStepStatus
import com.example.data.browser.BrowserAutomationUtils
import com.example.data.browser.ConsoleLogEntry
import com.example.data.browser.NetworkLogEntry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserAutomationUtilsTest {

    @Test
    fun parseSnapshotJson_extractsRefsAndComputesPreferredLocators() {
        val inner = """
            {
              "url": "https://example.com/login",
              "title": "Login",
              "vw": 1080,
              "vh": 720,
              "sx": 0,
              "sy": 120,
              "dw": 1080,
              "dh": 1800,
              "xFrames": 1,
              "elements": [
                {
                  "ref": "e1",
                  "role": "textbox",
                  "name": "Email",
                  "tag": "input",
                  "type": "email",
                  "css": "#email",
                  "xpath": "//input[1]",
                  "testId": "email-input",
                  "ph": "you@example.com",
                  "href": "",
                  "val": "alice@test.dev",
                  "pwd": false,
                  "dis": false,
                  "checked": null,
                  "vis": true,
                  "l": 10, "t": 20, "w": 300, "h": 44,
                  "frame": ""
                },
                {
                  "ref": "e2",
                  "role": "textbox",
                  "name": "Password",
                  "tag": "input",
                  "type": "password",
                  "css": "#password",
                  "xpath": "//input[2]",
                  "testId": "",
                  "ph": "",
                  "href": "",
                  "val": "super-secret",
                  "pwd": true,
                  "dis": false,
                  "checked": null,
                  "vis": true,
                  "l": 10, "t": 80, "w": 300, "h": 44,
                  "frame": ""
                },
                {
                  "ref": "e3",
                  "role": "button",
                  "name": "Checkout now",
                  "tag": "button",
                  "type": "submit",
                  "css": "button.pay",
                  "xpath": "//button[1]",
                  "testId": "",
                  "ph": "",
                  "href": "",
                  "val": "",
                  "pwd": false,
                  "dis": false,
                  "checked": null,
                  "vis": false,
                  "l": 10, "t": 900, "w": 180, "h": 48,
                  "frame": "shadow"
                }
              ]
            }
        """.trimIndent()
        val quoted = JSONObject.quote(inner)

        val snapshot = BrowserAutomationUtils.parseSnapshotJson(quoted)
        assertNotNull(snapshot)
        snapshot!!
        assertEquals(3, snapshot.elements.size)
        assertEquals(2, snapshot.visibleCount)
        assertEquals(1, snapshot.skippedCrossOriginFrames)

        assertEquals("[data-testid=\"email-input\"]", snapshot.elements[0].preferredLocator)
        assertEquals("••••", snapshot.elements[1].valuePreview)
        assertTrue(snapshot.elements[1].isSensitiveTarget)
        assertEquals("getByRole('button', { name: 'Checkout now' })", snapshot.elements[2].preferredLocator)
        assertTrue(snapshot.elements[2].isSensitiveTarget)
        assertFalse(snapshot.elements[0].isSensitiveTarget)
    }

    @Test
    fun parseAuditJson_countsTotalIssuesAccurately() {
        val inner = """
            {
              "brokenImgs": 2,
              "brokenSamples": ["a.png", "b.png"],
              "missingAlt": 1,
              "unlabeledInputs": 1,
              "emptyInteractive": 0,
              "overflowX": 24,
              "headings": 3,
              "links": 10,
              "fields": 4,
              "jsErrors": 1
            }
        """.trimIndent()
        val audit = BrowserAutomationUtils.parseAuditJson(JSONObject.quote(inner))
        assertNotNull(audit)
        assertEquals(6, audit!!.totalIssues)
        assertEquals(2, audit.brokenImageSamples.size)
    }

    @Test
    fun buildTraceBundleJson_redactsPasswordValues() {
        val stepPwd = AutoStep(
            id = "s1",
            action = AutoActionType.FILL,
            targetRef = "e2",
            targetLabel = "Password",
            value = "TopSecret123!",
            isPasswordValue = true,
            status = AutoStepStatus.PASS,
        )
        val json = BrowserAutomationUtils.buildTraceBundleJson(
            pageUrl = "https://example.com",
            pageTitle = "Example",
            snapshot = null,
            audit = null,
            ocrReport = null,
            diffReport = null,
            steps = listOf(stepPwd),
            consoleLogs = listOf(
                ConsoleLogEntry(1L, AutoConsoleLevel.ERROR, "Boom", "app.js", 12, 1000L),
            ),
            networkLogs = listOf(
                NetworkLogEntry(2L, "https://example.com/api/items", "example.com", "GET", "API", 1005L),
            ),
        )
        assertFalse(json.contains("TopSecret123!"))
        assertTrue(json.contains("[REDACTED]"))
        assertTrue(json.contains("\"schema\": \"mobant.browser.trace.v1\""))
    }

    @Test
    fun inferNetworkCategory_classifiesCommonAssets() {
        assertEquals("JS", BrowserAutomationUtils.inferNetworkCategory("https://cdn.test/app.bundle.js?v=2", null))
        assertEquals("API", BrowserAutomationUtils.inferNetworkCategory("https://api.test/v1/graphql", "application/json"))
        assertEquals("IMG", BrowserAutomationUtils.inferNetworkCategory("https://cdn.test/pic.webp", "image/webp"))
        assertEquals("MEDIA", BrowserAutomationUtils.inferNetworkCategory("https://cdn.test/stream.m3u8", null))
    }

    @Test
    fun diffSnapshots_reportsAddedAndRemovedElements() {
        val e1 = AutoElementRef("e1", "button", "Save", "button", "", "#save", "//button[1]", "", "", "", "", false, false, null, true, 0.0, 0.0, 100.0, 40.0)
        val e2 = AutoElementRef("e2", "link", "Docs", "a", "", "#docs", "//a[1]", "", "", "", "", false, false, null, true, 0.0, 50.0, 100.0, 40.0)
        val e3 = AutoElementRef("e3", "button", "Delete", "button", "", "#del", "//button[2]", "", "", "", "", false, false, null, true, 0.0, 100.0, 100.0, 40.0)

        val prev = BrowserAutomationUtils.parseSnapshotJson(
            JSONObject.quote("""{"url":"https://a.test","title":"A","vw":100,"vh":100,"elements":[]}"""),
        )!!.copy(elements = listOf(e1, e2))
        val curr = prev.copy(elements = listOf(e1, e3))

        val diff = BrowserAutomationUtils.diffSnapshots(prev, curr)
        assertEquals(1, diff.addedRefs.size)
        assertEquals(1, diff.removedRefs.size)
        assertEquals(1, diff.unchangedCount)
    }
}
