package com.example

import com.example.data.browser.BrowserDomInspectorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowserDomInspectorUtilsTest {

    @Test
    fun parseDomNodeJson_unwrapsEvaluateJsQuotedPayload() {
        val raw = """"{\"selector\":\"div#viewer > div.tile-grid\",\"tag\":\"div\",\"id\":\"\",\"cls\":\"tile-grid\",\"w\":700,\"h\":525,\"childCount\":12,\"imgCount\":12,\"bgCount\":0,\"parentTag\":\"div\",\"html\":\"<div class='tile-grid'></div>\",\"children\":[{\"idx\":0,\"tag\":\"img\",\"label\":\"img.tile\",\"w\":175,\"h\":175,\"imgs\":1}]}""""
        val node = BrowserDomInspectorUtils.parseDomNodeJson(raw)
        assertNotNull(node)
        node!!
        assertEquals("div.tile-grid", node.displayTitle)
        assertEquals(12, node.imageCount)
        assertEquals(1, node.children.size)
        assertEquals("div", node.parentTag)
    }

    @Test
    fun parseDomViewportRectJson_rejectsInvalidDimensions() {
        val valid = BrowserDomInspectorUtils.parseDomViewportRectJson(
            """"{\"l\":10,\"t\":20,\"w\":300,\"h\":200,\"vw\":400,\"vh\":800}"""",
        )
        assertNotNull(valid)
        assertEquals(300.0, valid!!.widthCss, 0.01)

        val invalid = BrowserDomInspectorUtils.parseDomViewportRectJson(
            """"{\"l\":0,\"t\":0,\"w\":0,\"h\":200,\"vw\":400,\"vh\":800}"""",
        )
        assertNull(invalid)
    }

    @Test
    fun parseDomCompositionJson_scalesCssGridToFullNativeResolution() {
        val json = """
            {
              "selector": "div.tile-layer",
              "label": "div_tile-layer",
              "cw": 350,
              "ch": 350,
              "tiles": [
                {"url": "https://cdn.example.com/a/1.jpeg", "x": 10, "y": 20, "w": 175, "h": 175, "nw": 700, "nh": 700, "tag": "img", "srcKind": "img"},
                {"url": "https://cdn.example.com/a/2.jpeg", "x": 185.6, "y": 20.4, "w": 175, "h": 175, "nw": 700, "nh": 700, "tag": "img", "srcKind": "img"},
                {"url": "https://cdn.example.com/a/3.jpeg", "x": 10.3, "y": 195.2, "w": 175, "h": 175, "nw": 700, "nh": 700, "tag": "img", "srcKind": "img"},
                {"url": "https://cdn.example.com/a/4.jpeg", "x": 185, "y": 195, "w": 175, "h": 175, "nw": 700, "nh": 700, "tag": "img", "srcKind": "img"},
                {"url": "https://cdn.example.com/a/1.jpeg", "x": 10, "y": 20, "w": 175, "h": 175, "nw": 700, "nh": 700, "tag": "div", "srcKind": "bg"}
              ]
            }
        """.trimIndent()
        val quoted = "\"" + json.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "") + "\""
        val comp = BrowserDomInspectorUtils.parseDomCompositionJson(quoted)
        assertNotNull(comp)
        comp!!
        // Duplicate at same (x, y) should be removed.
        assertEquals(4, comp.tiles.size)
        // Subpixel jitter (~0.6px) should still cluster into a clean 2x2 grid.
        assertEquals(2, comp.derivedGridCols)
        assertEquals(2, comp.derivedGridRows)
        assertTrue(comp.isCompleteGrid)
        // 175px CSS holding 700px native => 4.0x ratio => ~1402x1401 full resolution.
        assertEquals(4.0, comp.estimatedScaleToNative, 0.05)
        assertTrue(comp.estimatedFullWidthPx in 1395..1410)
        assertTrue(comp.estimatedFullHeightPx in 1395..1410)
        assertEquals(700, comp.nominalTileWidthPx)
        assertEquals(700, comp.nominalTileHeightPx)
    }

    @Test
    fun clusterCoordinateCount_groupsNearbyOffsets() {
        assertEquals(3, BrowserDomInspectorUtils.clusterCoordinateCount(listOf(0.0, 1.2, 175.0, 175.8, 350.0)))
        assertEquals(0, BrowserDomInspectorUtils.clusterCoordinateCount(emptyList()))
    }
}
