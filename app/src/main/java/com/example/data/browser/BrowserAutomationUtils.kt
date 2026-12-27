package com.example.data.browser

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

enum class AutoActionType(val label: String, val requiresRef: Boolean, val requiresValue: Boolean) {
    CLICK("Click", requiresRef = true, requiresValue = false),
    FILL("Fill", requiresRef = true, requiresValue = true),
    TOGGLE("Toggle", requiresRef = true, requiresValue = false),
    SCROLL_TO("Scroll To", requiresRef = true, requiresValue = false),
    WAIT_TEXT("Wait Text", requiresRef = false, requiresValue = true),
    NAVIGATE("Go To URL", requiresRef = false, requiresValue = true),
    BACK("Back", requiresRef = false, requiresValue = false),
    FORWARD("Forward", requiresRef = false, requiresValue = false),
    RELOAD("Reload", requiresRef = false, requiresValue = false),
}

enum class AutoStepStatus(val label: String) {
    PENDING("Pending"),
    RUNNING("Running"),
    PAUSED("Confirm"),
    PASS("Pass"),
    FAIL("Fail"),
}

enum class AutoConsoleLevel(val label: String) {
    LOG("LOG"),
    WARN("WARN"),
    ERROR("ERR"),
}

data class AutoElementRef(
    val refId: String,
    val role: String,
    val name: String,
    val tagName: String,
    val inputType: String,
    val cssSelector: String,
    val xpath: String,
    val testId: String,
    val placeholder: String,
    val href: String,
    val valuePreview: String,
    val isPassword: Boolean,
    val isDisabled: Boolean,
    val isChecked: Boolean?,
    val isInViewport: Boolean,
    val leftCss: Double,
    val topCss: Double,
    val widthCss: Double,
    val heightCss: Double,
    val frameLabel: String = "",
) {
    val preferredLocator: String
        get() = BrowserAutomationUtils.buildPreferredLocator(this)

    val isSensitiveTarget: Boolean
        get() = BrowserAutomationUtils.isSensitiveElement(this)

    val summaryLine: String
        get() = buildString {
            append("[$refId] $role")
            if (name.isNotBlank()) append(" \"$name\"")
            else if (placeholder.isNotBlank()) append(" <$placeholder>")
            if (isDisabled) append(" [disabled]")
            if (isChecked != null) append(if (isChecked) " [checked]" else " [unchecked]")
            if (isPassword) append(" [password]")
            if (frameLabel.isNotBlank()) append(" ($frameLabel)")
        }
}

data class AutoDomSnapshot(
    val pageUrl: String,
    val pageTitle: String,
    val viewportWidthCss: Double,
    val viewportHeightCss: Double,
    val scrollX: Double,
    val scrollY: Double,
    val docWidthCss: Double,
    val docHeightCss: Double,
    val elements: List<AutoElementRef>,
    val skippedCrossOriginFrames: Int = 0,
    val capturedAtEpochMs: Long = System.currentTimeMillis(),
) {
    val visibleCount: Int get() = elements.count { it.isInViewport }

    fun findByRef(refId: String): AutoElementRef? = elements.firstOrNull { it.refId == refId }
}

data class PageHealthAudit(
    val brokenImageCount: Int,
    val brokenImageSamples: List<String>,
    val missingAltCount: Int,
    val unlabeledInputCount: Int,
    val emptyInteractiveCount: Int,
    val horizontalOverflowPx: Int,
    val headingCount: Int,
    val linkCount: Int,
    val formFieldCount: Int,
    val pageErrorCount: Int,
    val auditedAtEpochMs: Long = System.currentTimeMillis(),
) {
    val totalIssues: Int
        get() = brokenImageCount +
            missingAltCount +
            unlabeledInputCount +
            emptyInteractiveCount +
            (if (horizontalOverflowPx > 2) 1 else 0) +
            pageErrorCount
}

data class AutoStep(
    val id: String,
    val action: AutoActionType,
    val targetRef: String = "",
    val targetLabel: String = "",
    val value: String = "",
    val isPasswordValue: Boolean = false,
    val status: AutoStepStatus = AutoStepStatus.PENDING,
    val lastMessage: String = "",
)

data class AutoActionResult(
    val ok: Boolean,
    val message: String,
    val refId: String = "",
)

data class ConsoleLogEntry(
    val id: Long,
    val level: AutoConsoleLevel,
    val message: String,
    val source: String,
    val lineNumber: Int,
    val timestampEpochMs: Long,
)

data class NetworkLogEntry(
    val id: Long,
    val url: String,
    val host: String,
    val method: String,
    val category: String,
    val timestampEpochMs: Long,
)

data class ScreenDiffReport(
    val baselineLabel: String,
    val hasChanged: Boolean,
    val hammingDistance: Int,
    val changedCellRatio: Float,
    val changedRegionCountLabel: String,
    val comparedAtEpochMs: Long = System.currentTimeMillis(),
)

data class ScreenOcrAuditReport(
    val textCharCount: Int,
    val lineCount: Int,
    val sensitiveCount: Int,
    val sensitiveCategories: List<String>,
    val auditedAtEpochMs: Long = System.currentTimeMillis(),
)

data class AutoDomDiffReport(
    val addedRefs: List<String>,
    val removedRefs: List<String>,
    val unchangedCount: Int,
)

/**
 * Pure-Kotlin Playwright-inspired DOM snapshot, locator ranking, page health audit,
 * JS action generation, safety classification, and trace JSON serialization.
 * Uses one-shot evaluateJavascript only (zero @JavascriptInterface bridges).
 */
object BrowserAutomationUtils {
    const val MAX_SNAPSHOT_ELEMENTS = 120
    const val MAX_FLOW_STEPS = 40
    const val MAX_LOG_ENTRIES = 120
    const val DEFAULT_WAIT_TIMEOUT_MS = 5000L

    private val SENSITIVE_KEYWORDS = listOf(
        "pay", "purchase", "buy now", "checkout", "place order",
        "delete", "remove account", "deactivate", "transfer",
        "wire", "withdraw", "authorize", "confirm order", "unsubscribe",
        "reset password", "change password",
    )

    fun buildPreferredLocator(el: AutoElementRef): String {
        if (el.testId.isNotBlank()) return "[data-testid=\"${escapeAttr(el.testId)}\"]"
        if (el.name.isNotBlank() && el.role.isNotBlank()) {
            return "getByRole('${el.role}', { name: '${escapeJsSingle(el.name.take(48))}' })"
        }
        if (el.placeholder.isNotBlank()) return "getByPlaceholder('${escapeJsSingle(el.placeholder.take(48))}')"
        if (el.cssSelector.isNotBlank()) return el.cssSelector
        if (el.xpath.isNotBlank()) return "xpath=${el.xpath}"
        return el.tagName
    }

    fun isSensitiveElement(el: AutoElementRef): Boolean {
        if (el.isPassword || el.inputType.equals("password", ignoreCase = true)) return true
        val haystack = "${el.name} ${el.placeholder} ${el.cssSelector} ${el.href}".lowercase(Locale.ROOT)
        return SENSITIVE_KEYWORDS.any { keyword -> haystack.contains(keyword) }
    }

    fun isSensitiveStep(step: AutoStep, snapshot: AutoDomSnapshot?): Boolean {
        if (step.isPasswordValue) return true
        val refEl = if (step.targetRef.isNotBlank()) snapshot?.findByRef(step.targetRef) else null
        if (refEl != null && refEl.isSensitiveTarget) return true
        val haystack = "${step.targetLabel} ${step.value}".lowercase(Locale.ROOT)
        return step.action == AutoActionType.CLICK &&
            SENSITIVE_KEYWORDS.any { keyword -> haystack.contains(keyword) }
    }

    fun inferNetworkCategory(url: String, acceptHeader: String?): String {
        val lowerUrl = url.lowercase(Locale.ROOT).substringBefore('?').substringBefore('#')
        val lowerAccept = acceptHeader.orEmpty().lowercase(Locale.ROOT)
        return when {
            lowerUrl.endsWith(".js") || lowerUrl.endsWith(".mjs") || lowerAccept.contains("javascript") -> "JS"
            lowerUrl.endsWith(".css") || lowerAccept.contains("text/css") -> "CSS"
            lowerUrl.endsWith(".png") || lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg") ||
                lowerUrl.endsWith(".webp") || lowerUrl.endsWith(".gif") || lowerUrl.endsWith(".svg") ||
                lowerAccept.contains("image/") -> "IMG"
            lowerUrl.endsWith(".json") || lowerAccept.contains("application/json") ||
                lowerUrl.contains("/api/") || lowerUrl.contains("/graphql") -> "API"
            lowerUrl.endsWith(".mp4") || lowerUrl.endsWith(".webm") || lowerUrl.endsWith(".m3u8") ||
                lowerUrl.endsWith(".mpd") || lowerUrl.endsWith(".mp3") || lowerAccept.contains("video/") ||
                lowerAccept.contains("audio/") -> "MEDIA"
            lowerUrl.endsWith(".woff") || lowerUrl.endsWith(".woff2") || lowerUrl.endsWith(".ttf") -> "FONT"
            lowerAccept.contains("text/html") -> "DOC"
            else -> "REQ"
        }
    }

    fun parseSnapshotJson(rawEvalResult: String): AutoDomSnapshot? {
        val unwrapped = BrowserUrlAndMediaUtils.unwrapEvaluateJsString(rawEvalResult) ?: return null
        if (unwrapped.isBlank() || unwrapped == "null") return null
        val obj = runCatching { JSONObject(unwrapped) }.getOrNull() ?: return null
        val arr = obj.optJSONArray("elements") ?: JSONArray()
        val elements = mutableListOf<AutoElementRef>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val refId = item.optString("ref").trim()
            if (refId.isBlank()) continue
            val checkedVal = when {
                !item.has("checked") || item.isNull("checked") -> null
                else -> item.optBoolean("checked", false)
            }
            elements.add(
                AutoElementRef(
                    refId = refId,
                    role = item.optString("role", "element").take(32),
                    name = item.optString("name", "").trim().take(90),
                    tagName = item.optString("tag", "div").lowercase(Locale.ROOT).take(24),
                    inputType = item.optString("type", "").lowercase(Locale.ROOT).take(24),
                    cssSelector = item.optString("css", "").trim().take(180),
                    xpath = item.optString("xpath", "").trim().take(180),
                    testId = item.optString("testId", "").trim().take(64),
                    placeholder = item.optString("ph", "").trim().take(64),
                    href = item.optString("href", "").trim().take(180),
                    valuePreview = if (item.optBoolean("pwd", false)) "••••" else item.optString("val", "").take(48),
                    isPassword = item.optBoolean("pwd", false),
                    isDisabled = item.optBoolean("dis", false),
                    isChecked = checkedVal,
                    isInViewport = item.optBoolean("vis", true),
                    leftCss = item.optDouble("l", 0.0),
                    topCss = item.optDouble("t", 0.0),
                    widthCss = item.optDouble("w", 0.0).coerceAtLeast(0.0),
                    heightCss = item.optDouble("h", 0.0).coerceAtLeast(0.0),
                    frameLabel = item.optString("frame", "").take(24),
                ),
            )
            if (elements.size >= MAX_SNAPSHOT_ELEMENTS) break
        }
        return AutoDomSnapshot(
            pageUrl = obj.optString("url", ""),
            pageTitle = obj.optString("title", ""),
            viewportWidthCss = obj.optDouble("vw", 1.0).coerceAtLeast(1.0),
            viewportHeightCss = obj.optDouble("vh", 1.0).coerceAtLeast(1.0),
            scrollX = obj.optDouble("sx", 0.0),
            scrollY = obj.optDouble("sy", 0.0),
            docWidthCss = obj.optDouble("dw", 1.0).coerceAtLeast(1.0),
            docHeightCss = obj.optDouble("dh", 1.0).coerceAtLeast(1.0),
            elements = elements,
            skippedCrossOriginFrames = obj.optInt("xFrames", 0).coerceAtLeast(0),
        )
    }

    fun parseAuditJson(rawEvalResult: String): PageHealthAudit? {
        val unwrapped = BrowserUrlAndMediaUtils.unwrapEvaluateJsString(rawEvalResult) ?: return null
        if (unwrapped.isBlank() || unwrapped == "null") return null
        val obj = runCatching { JSONObject(unwrapped) }.getOrNull() ?: return null
        val brokenArr = obj.optJSONArray("brokenSamples") ?: JSONArray()
        val samples = mutableListOf<String>()
        for (i in 0 until brokenArr.length()) {
            val s = brokenArr.optString(i).trim()
            if (s.isNotBlank()) samples.add(s.take(80))
        }
        return PageHealthAudit(
            brokenImageCount = obj.optInt("brokenImgs", 0).coerceAtLeast(0),
            brokenImageSamples = samples,
            missingAltCount = obj.optInt("missingAlt", 0).coerceAtLeast(0),
            unlabeledInputCount = obj.optInt("unlabeledInputs", 0).coerceAtLeast(0),
            emptyInteractiveCount = obj.optInt("emptyInteractive", 0).coerceAtLeast(0),
            horizontalOverflowPx = obj.optInt("overflowX", 0).coerceAtLeast(0),
            headingCount = obj.optInt("headings", 0).coerceAtLeast(0),
            linkCount = obj.optInt("links", 0).coerceAtLeast(0),
            formFieldCount = obj.optInt("fields", 0).coerceAtLeast(0),
            pageErrorCount = obj.optInt("jsErrors", 0).coerceAtLeast(0),
        )
    }

    fun parseActionResultJson(rawEvalResult: String, fallbackRef: String = ""): AutoActionResult {
        val unwrapped = BrowserUrlAndMediaUtils.unwrapEvaluateJsString(rawEvalResult)
            ?: return AutoActionResult(ok = false, message = "Empty JS response.", refId = fallbackRef)
        val obj = runCatching { JSONObject(unwrapped) }.getOrNull()
            ?: return AutoActionResult(ok = false, message = unwrapped.take(120), refId = fallbackRef)
        return AutoActionResult(
            ok = obj.optBoolean("ok", false),
            message = obj.optString("msg", "").ifBlank { if (obj.optBoolean("ok", false)) "Done" else "Action failed" },
            refId = obj.optString("ref", fallbackRef),
        )
    }

    fun diffSnapshots(previous: AutoDomSnapshot, current: AutoDomSnapshot): AutoDomDiffReport {
        val prevKeys = previous.elements.map { "${it.role}|${it.name}|${it.tagName}" }.toSet()
        val currKeys = current.elements.map { "${it.role}|${it.name}|${it.tagName}" }.toSet()
        val added = current.elements
            .filter { "${it.role}|${it.name}|${it.tagName}" !in prevKeys }
            .map { it.summaryLine }
            .take(20)
        val removed = previous.elements
            .filter { "${it.role}|${it.name}|${it.tagName}" !in currKeys }
            .map { it.summaryLine }
            .take(20)
        val unchanged = currKeys.intersect(prevKeys).size
        return AutoDomDiffReport(
            addedRefs = added,
            removedRefs = removed,
            unchangedCount = unchanged,
        )
    }

    fun formatSnapshotAsText(snapshot: AutoDomSnapshot): String = buildString {
        appendLine("URL: ${snapshot.pageUrl}")
        if (snapshot.pageTitle.isNotBlank()) appendLine("Title: ${snapshot.pageTitle}")
        appendLine(
            "Viewport: ${snapshot.viewportWidthCss.toInt()}x${snapshot.viewportHeightCss.toInt()} " +
                "Scroll: (${snapshot.scrollX.toInt()}, ${snapshot.scrollY.toInt()}) / " +
                "${snapshot.docWidthCss.toInt()}x${snapshot.docHeightCss.toInt()}",
        )
        if (snapshot.skippedCrossOriginFrames > 0) {
            appendLine("Cross-origin iframes skipped: ${snapshot.skippedCrossOriginFrames}")
        }
        appendLine("Elements (${snapshot.elements.size}, ${snapshot.visibleCount} in viewport):")
        snapshot.elements.forEach { el ->
            appendLine("  ${el.summaryLine}  -> ${el.preferredLocator}")
        }
    }.trimEnd()

    fun buildTraceBundleJson(
        pageUrl: String,
        pageTitle: String,
        snapshot: AutoDomSnapshot?,
        audit: PageHealthAudit?,
        ocrReport: ScreenOcrAuditReport?,
        diffReport: ScreenDiffReport?,
        steps: List<AutoStep>,
        consoleLogs: List<ConsoleLogEntry>,
        networkLogs: List<NetworkLogEntry>,
    ): String {
        val root = JSONObject()
        root.put("schema", "mobant.browser.trace.v1")
        root.put("exportedAtEpochMs", System.currentTimeMillis())
        root.put("url", pageUrl)
        root.put("title", pageTitle)

        if (snapshot != null) {
            val snapObj = JSONObject()
            snapObj.put("viewportW", snapshot.viewportWidthCss.toInt())
            snapObj.put("viewportH", snapshot.viewportHeightCss.toInt())
            snapObj.put("scrollY", snapshot.scrollY.toInt())
            snapObj.put("docH", snapshot.docHeightCss.toInt())
            snapObj.put("skippedCrossOriginFrames", snapshot.skippedCrossOriginFrames)
            val els = JSONArray()
            snapshot.elements.forEach { el ->
                els.put(
                    JSONObject().apply {
                        put("ref", el.refId)
                        put("role", el.role)
                        put("name", el.name)
                        put("tag", el.tagName)
                        put("locator", el.preferredLocator)
                        put("inViewport", el.isInViewport)
                        put("disabled", el.isDisabled)
                        put("rect", "${el.leftCss.toInt()},${el.topCss.toInt()},${el.widthCss.toInt()}x${el.heightCss.toInt()}")
                    },
                )
            }
            snapObj.put("elements", els)
            root.put("snapshot", snapObj)
        }

        if (audit != null) {
            root.put(
                "audit",
                JSONObject().apply {
                    put("totalIssues", audit.totalIssues)
                    put("brokenImageCount", audit.brokenImageCount)
                    put("missingAltCount", audit.missingAltCount)
                    put("unlabeledInputCount", audit.unlabeledInputCount)
                    put("emptyInteractiveCount", audit.emptyInteractiveCount)
                    put("horizontalOverflowPx", audit.horizontalOverflowPx)
                    put("pageErrorCount", audit.pageErrorCount)
                    put("brokenImageSamples", JSONArray(audit.brokenImageSamples))
                },
            )
        }

        if (ocrReport != null) {
            root.put(
                "ocrAudit",
                JSONObject().apply {
                    put("textCharCount", ocrReport.textCharCount)
                    put("lineCount", ocrReport.lineCount)
                    put("sensitiveCount", ocrReport.sensitiveCount)
                    put("sensitiveCategories", JSONArray(ocrReport.sensitiveCategories))
                },
            )
        }

        if (diffReport != null) {
            root.put(
                "visualDiff",
                JSONObject().apply {
                    put("baselineLabel", diffReport.baselineLabel)
                    put("hasChanged", diffReport.hasChanged)
                    put("hammingDistance", diffReport.hammingDistance)
                    put("changedCellRatio", diffReport.changedCellRatio)
                },
            )
        }

        val stepsArr = JSONArray()
        steps.forEach { step ->
            stepsArr.put(
                JSONObject().apply {
                    put("id", step.id)
                    put("action", step.action.name)
                    put("targetRef", step.targetRef)
                    put("targetLabel", step.targetLabel)
                    // Redact password input values in exported trace files.
                    put("value", if (step.isPasswordValue) "[REDACTED]" else step.value)
                    put("status", step.status.name)
                    put("lastMessage", step.lastMessage)
                },
            )
        }
        root.put("steps", stepsArr)

        val consoleArr = JSONArray()
        consoleLogs.forEach { c ->
            consoleArr.put(
                JSONObject().apply {
                    put("level", c.level.name)
                    put("message", c.message)
                    put("source", c.source)
                    put("line", c.lineNumber)
                    put("ts", c.timestampEpochMs)
                },
            )
        }
        root.put("consoleLogs", consoleArr)

        val netArr = JSONArray()
        networkLogs.forEach { n ->
            netArr.put(
                JSONObject().apply {
                    put("method", n.method)
                    put("category", n.category)
                    put("host", n.host)
                    put("url", n.url)
                    put("ts", n.timestampEpochMs)
                },
            )
        }
        root.put("networkLogs", netArr)

        return root.toString(2)
    }

    // --- One-shot JavaScript snippets (strictly no @JavascriptInterface) ---

    fun clickRefJs(refId: String): String {
        val safeRef = JSONObject.quote(refId)
        return """
(function() {
  var el = window.__mobantAutoRefs && window.__mobantAutoRefs[$safeRef];
  if (!el) return JSON.stringify({ ok: false, ref: $safeRef, msg: 'Ref not found. Take a fresh snapshot.' });
  try {
    if (el.disabled) return JSON.stringify({ ok: false, ref: $safeRef, msg: 'Element is disabled.' });
    el.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
    el.focus && el.focus();
    el.click();
    return JSON.stringify({ ok: true, ref: $safeRef, msg: 'Clicked ' + (el.tagName || '').toLowerCase() });
  } catch (e) {
    return JSON.stringify({ ok: false, ref: $safeRef, msg: String(e && e.message || e) });
  }
})();
"""
    }

    fun fillRefJs(refId: String, value: String): String {
        val safeRef = JSONObject.quote(refId)
        val safeVal = JSONObject.quote(value)
        return """
(function() {
  var el = window.__mobantAutoRefs && window.__mobantAutoRefs[$safeRef];
  if (!el) return JSON.stringify({ ok: false, ref: $safeRef, msg: 'Ref not found. Take a fresh snapshot.' });
  try {
    el.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
    el.focus && el.focus();
    var tag = (el.tagName || '').toLowerCase();
    var win = (el.ownerDocument && el.ownerDocument.defaultView) || window;
    if (tag === 'select') {
      var target = $safeVal;
      var matched = false;
      for (var i = 0; i < el.options.length; i++) {
        var opt = el.options[i];
        if (opt.value === target || (opt.text || '').trim().toLowerCase() === target.toLowerCase()) {
          el.value = opt.value;
          matched = true;
          break;
        }
      }
      if (!matched) return JSON.stringify({ ok: false, ref: $safeRef, msg: 'Option not found: ' + target });
    } else if (el.isContentEditable) {
      el.textContent = $safeVal;
    } else {
      var proto = tag === 'textarea' ? win.HTMLTextAreaElement.prototype : win.HTMLInputElement.prototype;
      var desc = proto && Object.getOwnPropertyDescriptor(proto, 'value');
      if (desc && desc.set) desc.set.call(el, $safeVal);
      else el.value = $safeVal;
    }
    el.dispatchEvent(new win.Event('input', { bubbles: true }));
    el.dispatchEvent(new win.Event('change', { bubbles: true }));
    return JSON.stringify({ ok: true, ref: $safeRef, msg: 'Filled ' + tag });
  } catch (e) {
    return JSON.stringify({ ok: false, ref: $safeRef, msg: String(e && e.message || e) });
  }
})();
"""
    }

    fun toggleRefJs(refId: String): String {
        val safeRef = JSONObject.quote(refId)
        return """
(function() {
  var el = window.__mobantAutoRefs && window.__mobantAutoRefs[$safeRef];
  if (!el) return JSON.stringify({ ok: false, ref: $safeRef, msg: 'Ref not found. Take a fresh snapshot.' });
  try {
    el.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
    el.click();
    var state = (typeof el.checked === 'boolean') ? (el.checked ? 'checked' : 'unchecked') : 'toggled';
    return JSON.stringify({ ok: true, ref: $safeRef, msg: 'Element ' + state });
  } catch (e) {
    return JSON.stringify({ ok: false, ref: $safeRef, msg: String(e && e.message || e) });
  }
})();
"""
    }

    fun scrollToRefJs(refId: String): String {
        val safeRef = JSONObject.quote(refId)
        return """
(function() {
  var el = window.__mobantAutoRefs && window.__mobantAutoRefs[$safeRef];
  if (!el) return JSON.stringify({ ok: false, ref: $safeRef, msg: 'Ref not found. Take a fresh snapshot.' });
  el.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
  return JSON.stringify({ ok: true, ref: $safeRef, msg: 'Scrolled into view' });
})();
"""
    }

    fun highlightRefJs(refId: String): String {
        val safeRef = JSONObject.quote(refId)
        return """
(function() {
  var el = window.__mobantAutoRefs && window.__mobantAutoRefs[$safeRef];
  var old = document.getElementById('__mobant_auto_hl__');
  if (old) old.remove();
  if (!el || !el.getBoundingClientRect) return JSON.stringify({ ok: false, ref: $safeRef, msg: 'Ref not found' });
  el.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
  var r = el.getBoundingClientRect();
  var box = document.createElement('div');
  box.id = '__mobant_auto_hl__';
  box.style.position = 'fixed';
  box.style.left = Math.max(0, r.left - 2) + 'px';
  box.style.top = Math.max(0, r.top - 2) + 'px';
  box.style.width = Math.max(6, r.width + 4) + 'px';
  box.style.height = Math.max(6, r.height + 4) + 'px';
  box.style.border = '3px solid #2563EB';
  box.style.background = 'rgba(37, 99, 235, 0.14)';
  box.style.borderRadius = '6px';
  box.style.pointerEvents = 'none';
  box.style.zIndex = '2147483647';
  var badge = document.createElement('span');
  badge.textContent = $safeRef;
  badge.style.position = 'absolute';
  badge.style.top = '-20px';
  badge.style.left = '-2px';
  badge.style.background = '#2563EB';
  badge.style.color = '#fff';
  badge.style.font = 'bold 11px monospace';
  badge.style.padding = '1px 5px';
  badge.style.borderRadius = '4px';
  box.appendChild(badge);
  document.documentElement.appendChild(box);
  setTimeout(function() { var x = document.getElementById('__mobant_auto_hl__'); if (x) x.remove(); }, 2800);
  return JSON.stringify({ ok: true, ref: $safeRef, msg: 'Highlighted ' + $safeRef });
})();
"""
    }

    fun checkTextExistsJs(query: String): String {
        val safeQuery = JSONObject.quote(query.lowercase(Locale.ROOT))
        return """
(function() {
  var q = $safeQuery;
  var txt = (document.body && document.body.innerText || '').toLowerCase();
  var found = txt.indexOf(q) !== -1;
  return JSON.stringify({ ok: found, msg: found ? 'Text found' : 'Text not found yet' });
})();
"""
    }

    const val AUTO_CLEAR_HIGHLIGHT_JS = """
(function() {
  var old = document.getElementById('__mobant_auto_hl__');
  if (old) old.remove();
  return 'OK';
})();
"""

    const val AUTO_SNAPSHOT_JS = """
(function() {
  if (!window.__mobantErrHooked) {
    window.__mobantErrHooked = true;
    window.__mobantJsErrCount = 0;
    window.addEventListener('error', function() { window.__mobantJsErrCount = (window.__mobantJsErrCount || 0) + 1; });
    window.addEventListener('unhandledrejection', function() { window.__mobantJsErrCount = (window.__mobantJsErrCount || 0) + 1; });
  }
  window.__mobantAutoRefs = {};
  var vw = window.innerWidth || document.documentElement.clientWidth || 1;
  var vh = window.innerHeight || document.documentElement.clientHeight || 1;
  var sx = window.scrollX || window.pageXOffset || 0;
  var sy = window.scrollY || window.pageYOffset || 0;
  var dw = Math.max(vw, document.documentElement.scrollWidth || vw);
  var dh = Math.max(vh, document.documentElement.scrollHeight || vh);
  var results = [];
  var seen = new Set();
  var xFrames = 0;
  var maxItems = 120;

  var SEL = 'a[href],button,input,select,textarea,[role="button"],[role="link"],[role="checkbox"],[role="radio"],[role="tab"],[role="menuitem"],[role="switch"],[role="option"],[contenteditable="true"],[onclick]';

  function roleFor(el) {
    var r = el.getAttribute && el.getAttribute('role');
    if (r) return r.toLowerCase();
    var tag = (el.tagName || '').toLowerCase();
    if (tag === 'a') return 'link';
    if (tag === 'button') return 'button';
    if (tag === 'select') return 'combobox';
    if (tag === 'textarea') return 'textbox';
    if (tag === 'input') {
      var t = (el.type || 'text').toLowerCase();
      if (t === 'submit' || t === 'button' || t === 'reset') return 'button';
      if (t === 'checkbox') return 'checkbox';
      if (t === 'radio') return 'radio';
      if (t === 'search') return 'searchbox';
      return 'textbox';
    }
    if (el.isContentEditable) return 'textbox';
    return 'button';
  }

  function nameFor(el) {
    var aria = el.getAttribute && el.getAttribute('aria-label');
    if (aria && aria.trim()) return aria.trim();
    var labelledBy = el.getAttribute && el.getAttribute('aria-labelledby');
    if (labelledBy) {
      var parts = labelledBy.split(/\s+/).map(function(id) {
        var d = el.ownerDocument.getElementById(id);
        return d ? (d.innerText || d.textContent || '').trim() : '';
      }).filter(Boolean).join(' ');
      if (parts) return parts;
    }
    var tag = (el.tagName || '').toLowerCase();
    if (el.id) {
      try {
        var lbl = el.ownerDocument.querySelector('label[for="' + el.id.replace(/"/g, '\\"') + '"]');
        if (lbl && lbl.innerText) return lbl.innerText.trim();
      } catch (e) {}
    }
    if (tag === 'input' && (el.type === 'submit' || el.type === 'button' || el.type === 'reset') && el.value) {
      return el.value.trim();
    }
    var title = el.getAttribute && el.getAttribute('title');
    var txt = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
    if (txt) return txt.slice(0, 90);
    if (el.alt) return el.alt.trim();
    if (title) return title.trim();
    return '';
  }

  function cssFor(el) {
    if (el.id) return '#' + el.id;
    var parts = [];
    var cur = el;
    var depth = 0;
    while (cur && cur.nodeType === 1 && depth < 4) {
      var seg = cur.tagName.toLowerCase();
      if (cur.id) { parts.unshift('#' + cur.id); break; }
      var cls = (typeof cur.className === 'string' ? cur.className.trim().split(/\s+/).filter(Boolean).slice(0, 2) : []);
      if (cls.length) seg += '.' + cls.join('.');
      var p = cur.parentElement;
      if (p) {
        var sibs = p.querySelectorAll(':scope > ' + cur.tagName.toLowerCase());
        if (sibs.length > 1) {
          var idx = Array.prototype.indexOf.call(sibs, cur) + 1;
          seg += ':nth-of-type(' + idx + ')';
        }
      }
      parts.unshift(seg);
      cur = p;
      depth++;
    }
    return parts.join(' > ');
  }

  function xpathFor(el) {
    var parts = [];
    var cur = el;
    var depth = 0;
    while (cur && cur.nodeType === 1 && depth < 5) {
      var tag = cur.tagName.toLowerCase();
      var idx = 1;
      var sib = cur.previousElementSibling;
      while (sib) {
        if (sib.tagName.toLowerCase() === tag) idx++;
        sib = sib.previousElementSibling;
      }
      parts.unshift(tag + '[' + idx + ']');
      cur = cur.parentElement;
      depth++;
    }
    return '//' + parts.join('/');
  }

  function isVisible(el, r) {
    if (r.width < 2 || r.height < 2) return false;
    var win = (el.ownerDocument && el.ownerDocument.defaultView) || window;
    try {
      var st = win.getComputedStyle(el);
      if (st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity) < 0.05) return false;
    } catch (e) {}
    return true;
  }

  function scanRoot(root, offsetX, offsetY, frameLabel) {
    if (!root || results.length >= maxItems) return;
    var nodes = [];
    try { nodes = root.querySelectorAll(SEL); } catch (e) { nodes = []; }
    for (var i = 0; i < nodes.length && results.length < maxItems; i++) {
      var el = nodes[i];
      if (seen.has(el)) continue;
      seen.add(el);
      if (el.id && el.id.indexOf('__mobant_') === 0) continue;
      var r = el.getBoundingClientRect();
      if (!isVisible(el, r)) continue;
      var l = r.left + offsetX;
      var t = r.top + offsetY;
      var inVp = (t + r.height > 0 && t < vh && l + r.width > 0 && l < vw);
      var ref = 'e' + (results.length + 1);
      window.__mobantAutoRefs[ref] = el;
      var tag = (el.tagName || '').toLowerCase();
      var type = (el.type || '').toLowerCase();
      var isPwd = tag === 'input' && type === 'password';
      var checked = (tag === 'input' && (type === 'checkbox' || type === 'radio')) ? !!el.checked : null;
      results.push({
        ref: ref,
        role: roleFor(el),
        name: nameFor(el).slice(0, 90),
        tag: tag,
        type: type,
        css: cssFor(el).slice(0, 180),
        xpath: xpathFor(el).slice(0, 180),
        testId: (el.getAttribute && (el.getAttribute('data-testid') || el.getAttribute('data-test-id') || '')) || '',
        ph: (el.getAttribute && el.getAttribute('placeholder')) || '',
        href: (tag === 'a' ? (el.getAttribute('href') || '') : '').slice(0, 160),
        val: (!isPwd && (tag === 'input' || tag === 'textarea' || tag === 'select')) ? String(el.value || '').slice(0, 48) : '',
        pwd: isPwd,
        dis: !!el.disabled || (el.getAttribute && el.getAttribute('aria-disabled') === 'true'),
        checked: checked,
        vis: inVp,
        l: l, t: t, w: r.width, h: r.height,
        frame: frameLabel || ''
      });
      if (el.shadowRoot) {
        scanRoot(el.shadowRoot, offsetX, offsetY, 'shadow');
      }
    }
    if (!frameLabel && root.querySelectorAll) {
      var frames = root.querySelectorAll('iframe');
      for (var f = 0; f < frames.length && results.length < maxItems; f++) {
        var fr = frames[f];
        var frRect = fr.getBoundingClientRect();
        try {
          var doc = fr.contentDocument || (fr.contentWindow && fr.contentWindow.document);
          if (doc && doc.body) {
            scanRoot(doc, offsetX + frRect.left, offsetY + frRect.top, 'iframe#' + (f + 1));
          } else {
            xFrames++;
          }
        } catch (e) {
          xFrames++;
        }
      }
    }
  }

  scanRoot(document, 0, 0, '');
  // Prioritize visible elements at top while keeping deterministic ref order.
  return JSON.stringify({
    url: location.href,
    title: document.title || '',
    vw: vw, vh: vh, sx: sx, sy: sy, dw: dw, dh: dh,
    xFrames: xFrames,
    elements: results
  });
})();
"""

    const val PAGE_AUDIT_JS = """
(function() {
  var imgs = document.querySelectorAll('img');
  var broken = [];
  var missingAlt = 0;
  for (var i = 0; i < imgs.length; i++) {
    var im = imgs[i];
    if (!im.complete || im.naturalWidth === 0) {
      broken.push((im.getAttribute('src') || 'inline').slice(0, 80));
    }
    if (!im.hasAttribute('alt') || !(im.getAttribute('alt') || '').trim()) {
      var role = (im.getAttribute('role') || '').toLowerCase();
      if (role !== 'presentation' && role !== 'none') missingAlt++;
    }
  }
  var fields = document.querySelectorAll('input:not([type="hidden"]):not([type="submit"]):not([type="button"]),select,textarea');
  var unlabeled = 0;
  for (var j = 0; j < fields.length; j++) {
    var f = fields[j];
    var hasAria = (f.getAttribute('aria-label') || '').trim() || (f.getAttribute('aria-labelledby') || '').trim();
    var hasPh = (f.getAttribute('placeholder') || '').trim();
    var hasLbl = false;
    if (f.id) {
      try { hasLbl = !!document.querySelector('label[for="' + f.id.replace(/"/g, '\\"') + '"]'); } catch (e) {}
    }
    if (!hasAria && !hasLbl && !hasPh && !f.closest('label')) unlabeled++;
  }
  var btns = document.querySelectorAll('button,a[href]');
  var emptyInt = 0;
  for (var k = 0; k < btns.length; k++) {
    var b = btns[k];
    var txt = (b.innerText || b.textContent || '').trim();
    var aria = (b.getAttribute('aria-label') || '').trim();
    var imgAlt = b.querySelector('img[alt]') ? (b.querySelector('img[alt]').getAttribute('alt') || '').trim() : '';
    if (!txt && !aria && !imgAlt) emptyInt++;
  }
  var vw = window.innerWidth || document.documentElement.clientWidth || 1;
  var overflowX = Math.max(0, Math.round((document.documentElement.scrollWidth || vw) - vw));
  return JSON.stringify({
    brokenImgs: broken.length,
    brokenSamples: broken.slice(0, 8),
    missingAlt: missingAlt,
    unlabeledInputs: unlabeled,
    emptyInteractive: emptyInt,
    overflowX: overflowX,
    headings: document.querySelectorAll('h1,h2,h3,h4').length,
    links: document.querySelectorAll('a[href]').length,
    fields: fields.length,
    jsErrors: window.__mobantJsErrCount || 0
  });
})();
"""

    private fun escapeAttr(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun escapeJsSingle(raw: String): String =
        raw.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
}
