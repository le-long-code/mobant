package com.example.data.browser

import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

data class DomNodeChildSummary(
    val index: Int,
    val tagName: String,
    val label: String,
    val widthPx: Int,
    val heightPx: Int,
    val imageCount: Int,
)

data class DomNodeSummary(
    val selector: String,
    val tagName: String,
    val id: String,
    val className: String,
    val widthPx: Int,
    val heightPx: Int,
    val childCount: Int,
    val imageCount: Int,
    val bgImageCount: Int,
    val parentTag: String?,
    val outerHtmlSnippet: String,
    val children: List<DomNodeChildSummary>,
) {
    val totalVisualCount: Int get() = imageCount + bgImageCount
    val displayTitle: String
        get() = buildString {
            append(tagName.lowercase())
            if (id.isNotBlank()) append("#$id")
            val firstClass = className.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
            if (firstClass.isNotBlank()) append(".$firstClass")
        }.take(60)
}

data class DomTileItem(
    val url: String,
    val relX: Double,
    val relY: Double,
    val width: Double,
    val height: Double,
    val naturalWidth: Int,
    val naturalHeight: Int,
    val tagName: String,
    val sourceKind: String, // "img" or "bg"
)

data class DomContainerComposition(
    val containerSelector: String,
    val containerLabel: String,
    val containerWidth: Double,
    val containerHeight: Double,
    val originX: Double,
    val originY: Double,
    val spanWidth: Double,
    val spanHeight: Double,
    val tiles: List<DomTileItem>,
    val derivedGridCols: Int,
    val derivedGridRows: Int,
    val estimatedScaleToNative: Double,
    val estimatedFullWidthPx: Int,
    val estimatedFullHeightPx: Int,
    val nominalTileWidthPx: Int,
    val nominalTileHeightPx: Int,
) {
    val expectedGridCount: Int get() = (derivedGridCols * derivedGridRows).coerceAtLeast(tiles.size)
    val isCompleteGrid: Boolean get() = tiles.isNotEmpty() && tiles.size >= expectedGridCount
    val representativeTileUrl: String get() = tiles.firstOrNull()?.url.orEmpty()
}

data class DomViewportRect(
    val leftCss: Double,
    val topCss: Double,
    val widthCss: Double,
    val heightCss: Double,
    val viewportWidthCss: Double,
    val viewportHeightCss: Double,
)

/**
 * Pure-Kotlin DOM inspection models, coordinate-clustering geometry math, and safe read-only
 * one-shot JavaScript snippets (no @JavascriptInterface bridge exposed to web content).
 */
object BrowserDomInspectorUtils {
    const val MAX_EXTRACTED_TILES = 1024
    private const val CLUSTER_TOLERANCE_PX = 3.0

    fun parseDomNodeJson(rawEvalResult: String): DomNodeSummary? {
        val unwrapped = BrowserUrlAndMediaUtils.unwrapEvaluateJsString(rawEvalResult) ?: return null
        if (unwrapped.isBlank() || unwrapped == "null") return null
        val obj = runCatching { JSONObject(unwrapped) }.getOrNull() ?: return null
        if (obj.optBoolean("empty", false)) return null

        val tag = obj.optString("tag").trim().ifBlank { return null }
        val childrenArr = obj.optJSONArray("children") ?: JSONArray()
        val children = mutableListOf<DomNodeChildSummary>()
        for (i in 0 until childrenArr.length()) {
            val childObj = childrenArr.optJSONObject(i) ?: continue
            children.add(
                DomNodeChildSummary(
                    index = childObj.optInt("idx", i),
                    tagName = childObj.optString("tag", "div"),
                    label = childObj.optString("label", ""),
                    widthPx = childObj.optInt("w", 0).coerceAtLeast(0),
                    heightPx = childObj.optInt("h", 0).coerceAtLeast(0),
                    imageCount = childObj.optInt("imgs", 0).coerceAtLeast(0),
                ),
            )
        }

        val parentRaw = obj.optString("parentTag").trim().ifBlank { null }
        return DomNodeSummary(
            selector = obj.optString("selector").trim().take(180),
            tagName = tag,
            id = obj.optString("id").trim().take(60),
            className = obj.optString("cls").trim().take(120),
            widthPx = obj.optInt("w", 0).coerceAtLeast(0),
            heightPx = obj.optInt("h", 0).coerceAtLeast(0),
            childCount = obj.optInt("childCount", 0).coerceAtLeast(0),
            imageCount = obj.optInt("imgCount", 0).coerceAtLeast(0),
            bgImageCount = obj.optInt("bgCount", 0).coerceAtLeast(0),
            parentTag = parentRaw,
            outerHtmlSnippet = obj.optString("html").trim().take(360),
            children = children,
        )
    }

    fun parseDomViewportRectJson(rawEvalResult: String): DomViewportRect? {
        val unwrapped = BrowserUrlAndMediaUtils.unwrapEvaluateJsString(rawEvalResult) ?: return null
        if (unwrapped.isBlank() || unwrapped == "null") return null
        val obj = runCatching { JSONObject(unwrapped) }.getOrNull() ?: return null
        val width = obj.optDouble("w", 0.0)
        val height = obj.optDouble("h", 0.0)
        val vw = obj.optDouble("vw", 0.0)
        val vh = obj.optDouble("vh", 0.0)
        if (width <= 1.0 || height <= 1.0 || vw <= 1.0 || vh <= 1.0) return null
        return DomViewportRect(
            leftCss = obj.optDouble("l", 0.0),
            topCss = obj.optDouble("t", 0.0),
            widthCss = width,
            heightCss = height,
            viewportWidthCss = vw,
            viewportHeightCss = vh,
        )
    }

    fun parseDomCompositionJson(rawEvalResult: String): DomContainerComposition? {
        val unwrapped = BrowserUrlAndMediaUtils.unwrapEvaluateJsString(rawEvalResult) ?: return null
        if (unwrapped.isBlank() || unwrapped == "null") return null
        val obj = runCatching { JSONObject(unwrapped) }.getOrNull() ?: return null
        val arr = obj.optJSONArray("tiles") ?: return null

        val rawTiles = mutableListOf<DomTileItem>()
        val seenKeys = HashSet<String>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val url = item.optString("url").trim()
            if (!BrowserUrlAndMediaUtils.isSafeWebScheme(url)) continue
            val relX = item.optDouble("x", 0.0)
            val relY = item.optDouble("y", 0.0)
            val width = item.optDouble("w", 0.0)
            val height = item.optDouble("h", 0.0)
            if (!relX.isFinite() || !relY.isFinite() || width <= 0.5 || height <= 0.5) continue

            // Deduplicate identical URL placed at the exact same spot (e.g., wrapper + inner img).
            val dedupeKey = "$url|${relX.roundToInt()}|${relY.roundToInt()}"
            if (!seenKeys.add(dedupeKey)) continue

            rawTiles.add(
                DomTileItem(
                    url = url,
                    relX = relX,
                    relY = relY,
                    width = width,
                    height = height,
                    naturalWidth = item.optInt("nw", 0).coerceAtLeast(0),
                    naturalHeight = item.optInt("nh", 0).coerceAtLeast(0),
                    tagName = item.optString("tag", "img"),
                    sourceKind = item.optString("srcKind", "img"),
                ),
            )
            if (rawTiles.size >= MAX_EXTRACTED_TILES) break
        }

        if (rawTiles.isEmpty()) return null

        return buildCompositionFromTiles(
            containerSelector = obj.optString("selector").trim().take(180),
            containerLabel = obj.optString("label").trim().ifBlank { "container" }.take(80),
            containerWidth = obj.optDouble("cw", 0.0).coerceAtLeast(0.0),
            containerHeight = obj.optDouble("ch", 0.0).coerceAtLeast(0.0),
            rawTiles = rawTiles,
        )
    }

    fun buildCompositionFromTiles(
        containerSelector: String,
        containerLabel: String,
        containerWidth: Double,
        containerHeight: Double,
        rawTiles: List<DomTileItem>,
    ): DomContainerComposition {
        val sortedTiles = rawTiles.sortedWith(compareBy<DomTileItem> { (it.relY / 2.0).roundToInt() }.thenBy { it.relX })
        val originX = sortedTiles.minOf { it.relX }
        val originY = sortedTiles.minOf { it.relY }
        val maxRight = sortedTiles.maxOf { it.relX + it.width }
        val maxBottom = sortedTiles.maxOf { it.relY + it.height }
        val spanW = (maxRight - originX).coerceAtLeast(1.0)
        val spanH = (maxBottom - originY).coerceAtLeast(1.0)

        val gridCols = clusterCoordinateCount(sortedTiles.map { it.relX })
        val gridRows = clusterCoordinateCount(sortedTiles.map { it.relY })

        // Estimate native-to-DOM scale factor from tiles whose natural dimensions are already loaded.
        val ratios = sortedTiles.mapNotNull { tile ->
            when {
                tile.naturalWidth > 0 && tile.width > 1.0 -> tile.naturalWidth.toDouble() / tile.width
                tile.naturalHeight > 0 && tile.height > 1.0 -> tile.naturalHeight.toDouble() / tile.height
                else -> null
            }
        }.filter { it.isFinite() && it > 0.05 && it < 20.0 }

        val medianScale = computeMedian(ratios) ?: 1.0
        val estFullW = (spanW * medianScale).roundToInt().coerceAtLeast(1)
        val estFullH = (spanH * medianScale).roundToInt().coerceAtLeast(1)

        val nominalW = computeMedian(
            sortedTiles.mapNotNull { it.naturalWidth.takeIf { w -> w > 0 }?.toDouble() },
        )?.roundToInt()
            ?: computeMedian(sortedTiles.map { it.width * medianScale })?.roundToInt()
            ?: BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX
        val nominalH = computeMedian(
            sortedTiles.mapNotNull { it.naturalHeight.takeIf { h -> h > 0 }?.toDouble() },
        )?.roundToInt()
            ?: computeMedian(sortedTiles.map { it.height * medianScale })?.roundToInt()
            ?: BrowserTiledImageUtils.DEFAULT_TILE_SIZE_PX

        return DomContainerComposition(
            containerSelector = containerSelector,
            containerLabel = containerLabel,
            containerWidth = containerWidth,
            containerHeight = containerHeight,
            originX = originX,
            originY = originY,
            spanWidth = spanW,
            spanHeight = spanH,
            tiles = sortedTiles,
            derivedGridCols = gridCols,
            derivedGridRows = gridRows,
            estimatedScaleToNative = medianScale,
            estimatedFullWidthPx = estFullW,
            estimatedFullHeightPx = estFullH,
            nominalTileWidthPx = nominalW.coerceAtLeast(1),
            nominalTileHeightPx = nominalH.coerceAtLeast(1),
        )
    }

    fun clusterCoordinateCount(values: List<Double>, tolerance: Double = CLUSTER_TOLERANCE_PX): Int {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        var clusters = 1
        var anchor = sorted.first()
        for (i in 1 until sorted.size) {
            val v = sorted[i]
            if (abs(v - anchor) > tolerance) {
                clusters++
                anchor = v
            }
        }
        return clusters
    }

    fun computeMedian(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    fun buildOutputFileName(composition: DomContainerComposition, widthPx: Int, heightPx: Int): String {
        val stem = composition.containerLabel
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .trim('_', '.')
            .ifBlank { "dom_tiles" }
            .take(40)
        return "${stem}_${composition.derivedGridCols}x${composition.derivedGridRows}_${widthPx}x${heightPx}.jpg"
    }

    fun formatCompositionUrlsForCopy(composition: DomContainerComposition): String =
        composition.tiles.joinToString("\n") { it.url }

    fun formatCompositionJsonForCopy(composition: DomContainerComposition): String {
        val root = JSONObject()
        root.put("container", composition.containerSelector)
        root.put("gridCols", composition.derivedGridCols)
        root.put("gridRows", composition.derivedGridRows)
        root.put("spanWidth", composition.spanWidth)
        root.put("spanHeight", composition.spanHeight)
        root.put("estimatedNativeScale", composition.estimatedScaleToNative)
        val arr = JSONArray()
        composition.tiles.forEach { t ->
            val obj = JSONObject()
            obj.put("url", t.url)
            obj.put("x", t.relX - composition.originX)
            obj.put("y", t.relY - composition.originY)
            obj.put("w", t.width)
            obj.put("h", t.height)
            obj.put("nw", t.naturalWidth)
            obj.put("nh", t.naturalHeight)
            obj.put("srcKind", t.sourceKind)
            arr.put(obj)
        }
        root.put("tiles", arr)
        return root.toString(2)
    }

    // --- Safe one-shot JavaScript DOM inspection & extraction helpers ---

    private const val SHARED_HELPER_JS = """
  function mobantCssSelector(el) {
    if (!el || !el.tagName) return '';
    if (el.id) return el.tagName.toLowerCase() + '#' + el.id;
    var parts = [];
    var cur = el;
    for (var depth = 0; depth < 4 && cur && cur.nodeType === 1; depth++) {
      var seg = cur.tagName.toLowerCase();
      if (cur.id) { seg += '#' + cur.id; parts.unshift(seg); break; }
      var cls = (typeof cur.className === 'string' ? cur.className.trim() : '');
      if (cls) {
        var tokens = cls.split(/\s+/).filter(Boolean).slice(0, 2);
        if (tokens.length) seg += '.' + tokens.join('.');
      }
      parts.unshift(seg);
      cur = cur.parentElement;
    }
    return parts.join(' > ');
  }
  function mobantCountVisuals(el) {
    var imgs = el.querySelectorAll ? el.querySelectorAll('img').length : 0;
    var bgs = 0;
    if (el.querySelectorAll) {
      var bgNodes = el.querySelectorAll('[style*="background"], [style*="url("]');
      for (var i = 0; i < bgNodes.length && i < 600; i++) {
        var st = bgNodes[i].style && bgNodes[i].style.backgroundImage;
        if (st && st !== 'none' && st.indexOf('url(') !== -1) bgs++;
      }
    }
    if (el.tagName && el.tagName.toLowerCase() !== 'img') {
      try {
        var selfBg = window.getComputedStyle(el).backgroundImage;
        if (selfBg && selfBg !== 'none' && selfBg.indexOf('url(') !== -1) bgs++;
      } catch (e) {}
    }
    return { imgs: imgs, bgs: bgs };
  }
  function mobantDrawOverlay(el) {
    var id = '__mobant_dom_overlay__';
    var box = document.getElementById(id);
    if (!el || !el.getBoundingClientRect) {
      if (box) box.remove();
      return;
    }
    var r = el.getBoundingClientRect();
    if (!box) {
      box = document.createElement('div');
      box.id = id;
      box.style.position = 'fixed';
      box.style.pointerEvents = 'none';
      box.style.zIndex = '2147483647';
      box.style.border = '2.5px solid #2563EB';
      box.style.background = 'rgba(37, 99, 235, 0.14)';
      box.style.boxSizing = 'border-box';
      box.style.borderRadius = '2px';
      document.documentElement.appendChild(box);
    }
    box.style.left = Math.max(0, r.left) + 'px';
    box.style.top = Math.max(0, r.top) + 'px';
    box.style.width = Math.max(2, r.width) + 'px';
    box.style.height = Math.max(2, r.height) + 'px';
  }
  function mobantSerializeNode(el) {
    if (!el || !el.getBoundingClientRect) return JSON.stringify({ empty: true });
    mobantDrawOverlay(el);
    var r = el.getBoundingClientRect();
    var counts = mobantCountVisuals(el);
    var children = [];
    var kids = el.children || [];
    for (var i = 0; i < kids.length && i < 16; i++) {
      var k = kids[i];
      var kr = k.getBoundingClientRect();
      var kCls = (typeof k.className === 'string' ? k.className.trim().split(/\s+/)[0] : '') || '';
      var kLabel = k.tagName.toLowerCase() + (k.id ? '#' + k.id : '') + (kCls ? '.' + kCls : '');
      var kImgs = k.tagName.toLowerCase() === 'img' ? 1 : (k.querySelectorAll ? k.querySelectorAll('img').length : 0);
      children.push({
        idx: i,
        tag: k.tagName.toLowerCase(),
        label: kLabel.slice(0, 48),
        w: Math.round(kr.width),
        h: Math.round(kr.height),
        imgs: kImgs
      });
    }
    var html = '';
    try { html = (el.outerHTML || '').slice(0, 360); } catch (e) {}
    return JSON.stringify({
      selector: mobantCssSelector(el),
      tag: el.tagName.toLowerCase(),
      id: el.id || '',
      cls: (typeof el.className === 'string' ? el.className : '').slice(0, 120),
      w: Math.round(r.width),
      h: Math.round(r.height),
      childCount: kids.length,
      imgCount: counts.imgs,
      bgCount: counts.bgs,
      parentTag: (el.parentElement && el.parentElement.tagName && el.parentElement.tagName.toLowerCase() !== 'html')
        ? el.parentElement.tagName.toLowerCase() : '',
      html: html,
      children: children
    });
  }
"""

    const val INSPECT_ENABLE_PICK_JS = """
(function() {
  window.__mobantPickDone = false;
  window.__mobantPickActive = true;
  if (window.__mobantClickHandler) {
    document.removeEventListener('click', window.__mobantClickHandler, true);
  }
  if (window.__mobantTouchHandler) {
    document.removeEventListener('touchend', window.__mobantTouchHandler, true);
  }
  window.__mobantClickHandler = function(ev) {
    if (!window.__mobantPickActive) return;
    ev.preventDefault();
    ev.stopPropagation();
    ev.stopImmediatePropagation();
    var target = ev.target;
    if (target && target.id === '__mobant_dom_overlay__') return;
    window.__mobantInspectedNode = target;
    window.__mobantPickDone = true;
    window.__mobantPickActive = false;
    document.removeEventListener('click', window.__mobantClickHandler, true);
  };
  document.addEventListener('click', window.__mobantClickHandler, true);
  return 'PICK_ENABLED';
})();
"""

    const val INSPECT_POLL_PICKED_JS = """
(function() {
  $SHARED_HELPER_JS
  if (!window.__mobantPickDone || !window.__mobantInspectedNode) return 'WAITING';
  window.__mobantPickDone = false;
  return mobantSerializeNode(window.__mobantInspectedNode);
})();
"""

    const val INSPECT_SELECT_PARENT_JS = """
(function() {
  $SHARED_HELPER_JS
  var cur = window.__mobantInspectedNode;
  if (!cur || !cur.parentElement || cur.parentElement.tagName.toLowerCase() === 'html') {
    return mobantSerializeNode(cur);
  }
  window.__mobantInspectedNode = cur.parentElement;
  return mobantSerializeNode(window.__mobantInspectedNode);
})();
"""

    fun inspectSelectChildJs(index: Int): String = """
(function() {
  $SHARED_HELPER_JS
  var cur = window.__mobantInspectedNode;
  if (!cur || !cur.children || !cur.children[$index]) {
    return mobantSerializeNode(cur);
  }
  window.__mobantInspectedNode = cur.children[$index];
  return mobantSerializeNode(window.__mobantInspectedNode);
})();
"""

    /**
     * Walks up from the currently selected node (or scans the whole document) to find the tightest
     * container element holding multiple positioned `<img>` or CSS `background-image` tiles.
     */
    const val INSPECT_AUTO_FIND_TILE_CONTAINER_JS = """
(function() {
  $SHARED_HELPER_JS
  var candidates = [];
  var nodes = document.querySelectorAll('div, section, figure, main, article, ul, ol, picture');
  var limit = Math.min(nodes.length, 1500);
  var bestEl = null;
  var bestScore = -1;
  var cur = window.__mobantInspectedNode;

  function scoreEl(el) {
    if (!el || !el.getBoundingClientRect) return -1;
    var r = el.getBoundingClientRect();
    if (r.width < 60 || r.height < 60) return -1;
    var directImgs = 0;
    var totalImgs = el.querySelectorAll ? el.querySelectorAll('img').length : 0;
    var kids = el.children || [];
    for (var i = 0; i < kids.length && i < 200; i++) {
      var k = kids[i];
      if (k.tagName.toLowerCase() === 'img') {
        directImgs++;
      } else if (k.style && k.style.backgroundImage && k.style.backgroundImage.indexOf('url(') !== -1) {
        directImgs++;
      } else if (k.children && k.children.length === 1 && k.children[0].tagName.toLowerCase() === 'img') {
        directImgs++;
      }
    }
    var bgCount = 0;
    if (el.querySelectorAll) {
      var bgNodes = el.querySelectorAll('[style*="tile_"], [style*="background-image"]');
      bgCount = bgNodes.length;
    }
    var totalTiles = Math.max(totalImgs, bgCount);
    if (totalTiles < 2) return -1;
    // Prefer containers where most children are tiles and avoid wrapping the entire document body.
    var ratioBonus = kids.length > 0 ? (directImgs / kids.length) * 40 : 0;
    var depthPenalty = el.tagName.toLowerCase() === 'body' ? 500 : 0;
    var sizeBonus = Math.min(totalTiles, 400);
    return (directImgs * 3) + sizeBonus + ratioBonus - (totalTiles > 1200 ? 100 : 0) - depthPenalty;
  }

  // First check ancestors of the currently picked element if one exists.
  if (cur && cur.nodeType === 1) {
    var anc = cur;
    for (var d = 0; d < 8 && anc && anc.nodeType === 1 && anc.tagName.toLowerCase() !== 'html'; d++) {
      var sc = scoreEl(anc);
      if (sc > bestScore) { bestScore = sc; bestEl = anc; }
      anc = anc.parentElement;
    }
  }

  // Fallback: scan whole document for the strongest tile container.
  if (!bestEl || bestScore < 4) {
    for (var i = 0; i < limit; i++) {
      var sc2 = scoreEl(nodes[i]);
      if (sc2 > bestScore) {
        bestScore = sc2;
        bestEl = nodes[i];
      }
    }
  }

  if (!bestEl) {
    if (cur) return mobantSerializeNode(cur);
    return JSON.stringify({ empty: true });
  }
  window.__mobantInspectedNode = bestEl;
  return mobantSerializeNode(bestEl);
})();
"""

    /**
     * Extracts every image and CSS background-image tile inside `window.__mobantInspectedNode`
     * with exact relative DOM coordinates so native-resolution stitching can recompose the grid.
     */
    const val INSPECT_EXTRACT_TILES_JS = """
(function() {
  $SHARED_HELPER_JS
  var root = window.__mobantInspectedNode;
  if (!root || !root.getBoundingClientRect) return 'null';
  var rootRect = root.getBoundingClientRect();
  var tiles = [];
  var maxTiles = 1024;

  function resolveUrl(raw) {
    if (!raw || typeof raw !== 'string') return '';
    try {
      var abs = new URL(raw.trim(), window.location.href).href;
      return /^https?:\/\//i.test(abs) ? abs : '';
    } catch (e) { return ''; }
  }
  function pushTile(el, url, nw, nh, srcKind) {
    if (!url || tiles.length >= maxTiles) return;
    var r = el.getBoundingClientRect();
    if (r.width <= 1 || r.height <= 1) return;
    tiles.push({
      url: url,
      x: r.left - rootRect.left,
      y: r.top - rootRect.top,
      w: r.width,
      h: r.height,
      nw: nw || 0,
      nh: nh || 0,
      tag: el.tagName ? el.tagName.toLowerCase() : 'img',
      srcKind: srcKind
    });
  }

  var imgs = root.tagName.toLowerCase() === 'img' ? [root] : root.querySelectorAll('img');
  for (var i = 0; i < imgs.length && tiles.length < maxTiles; i++) {
    var img = imgs[i];
    var src = resolveUrl(img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || img.getAttribute('data-original'));
    if (src) pushTile(img, src, img.naturalWidth || 0, img.naturalHeight || 0, 'img');
  }

  var allEls = [root];
  if (root.querySelectorAll) {
    var descendants = root.querySelectorAll('div, span, figure, section, a, li, picture');
    for (var j = 0; j < descendants.length && j < 1500; j++) allEls.push(descendants[j]);
  }
  var urlRe = /url\((['"]?)(.*?)\1\)/gi;
  for (var k = 0; k < allEls.length && tiles.length < maxTiles; k++) {
    var el = allEls[k];
    var bg = el.style && el.style.backgroundImage;
    if (!bg || bg === 'none') {
      if (imgs.length === 0 && k < 400) {
        try { bg = window.getComputedStyle(el).backgroundImage; } catch (e) { bg = ''; }
      }
    }
    if (!bg || bg === 'none' || bg.indexOf('url(') === -1) continue;
    urlRe.lastIndex = 0;
    var m;
    while ((m = urlRe.exec(bg)) !== null) {
      var u = resolveUrl(m[2]);
      if (u) pushTile(el, u, 0, 0, 'bg');
    }
  }

  var cls = (typeof root.className === 'string' ? root.className.trim().split(/\s+/)[0] : '') || '';
  var label = root.tagName.toLowerCase() + (root.id ? '_' + root.id : '') + (cls ? '_' + cls : '');
  return JSON.stringify({
    selector: mobantCssSelector(root),
    label: label.slice(0, 64),
    cw: rootRect.width,
    ch: rootRect.height,
    tiles: tiles
  });
})();
"""

    const val INSPECT_GET_NODE_RECT_JS = """
(function() {
  var el = window.__mobantInspectedNode;
  if (!el || !el.getBoundingClientRect) return 'null';
  var overlay = document.getElementById('__mobant_dom_overlay__');
  if (overlay) overlay.style.visibility = 'hidden';
  var r = el.getBoundingClientRect();
  return JSON.stringify({
    l: r.left,
    t: r.top,
    w: r.width,
    h: r.height,
    vw: window.innerWidth || document.documentElement.clientWidth || 1,
    vh: window.innerHeight || document.documentElement.clientHeight || 1
  });
})();
"""

    const val INSPECT_RESTORE_OVERLAY_JS = """
(function() {
  var overlay = document.getElementById('__mobant_dom_overlay__');
  if (overlay) overlay.style.visibility = 'visible';
  return 'OK';
})();
"""

    const val INSPECT_CLEAR_OVERLAY_JS = """
(function() {
  window.__mobantPickActive = false;
  window.__mobantPickDone = false;
  if (window.__mobantClickHandler) {
    document.removeEventListener('click', window.__mobantClickHandler, true);
    window.__mobantClickHandler = null;
  }
  var overlay = document.getElementById('__mobant_dom_overlay__');
  if (overlay) overlay.remove();
  return 'CLEARED';
})();
"""
}
