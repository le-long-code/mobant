package com.example.ui.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.browser.BrowserUrlAndMediaUtils

/**
 * Wraps Android WebView inside Compose with strict security defaults:
 * - No file:// or content:// access
 * - No @JavascriptInterface bridge exposed to untrusted web content
 * - Safe Browsing enabled on API 26+
 * - Mixed content blocked unless user explicitly confirms cleartext http://
 * - Clean pause/destroy lifecycle inside DisposableEffect
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserWebViewHost(
    tab: BrowserTabState,
    isDesktopMode: Boolean,
    isPrivacyMode: Boolean,
    sessionClearToken: Long,
    pendingUrlCommand: BrowserPendingUrlCommand?,
    pendingAction: BrowserPendingAction?,
    onUrlCommandConsumed: (Long) -> Unit,
    onActionConsumed: (Long) -> Unit,
    onTabStateUpdate: (
        tabId: String,
        url: String?,
        title: String?,
        isLoading: Boolean?,
        progress: Int?,
        canGoBack: Boolean?,
        canGoForward: Boolean?,
        error: String?,
        clearError: Boolean,
    ) -> Unit,
    onCleartextBlocked: (String) -> Unit,
    onUnsafeSchemeBlocked: (String) -> Unit,
    onDownloadRequested: (
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        userAgent: String?,
    ) -> Unit,
    onLinkLongPress: (url: String, isImage: Boolean) -> Unit,
    onMediaScanResult: (String) -> Unit,
    isLiveMediaMonitorEnabled: Boolean = false,
    onLiveMediaRequest: (url: String, method: String?, acceptHeader: String?) -> Unit = { _, _, _ -> },
    onViewportCaptured: (Bitmap?, pageTitle: String, pageUrl: String, wasScrollCapture: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentTab by rememberUpdatedState(tab)
    val currentDesktop by rememberUpdatedState(isDesktopMode)
    val currentPrivacy by rememberUpdatedState(isPrivacyMode)
    val currentLiveMonitor by rememberUpdatedState(isLiveMediaMonitorEnabled)
    val currentLiveRequestCallback by rememberUpdatedState(onLiveMediaRequest)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var defaultUserAgent by remember { mutableStateOf<String?>(null) }

    DisposableEffect(isLiveMediaMonitorEnabled) {
        val listener: (String, String?, String?) -> Unit = { url, method, accept ->
            if (currentLiveMonitor) {
                currentLiveRequestCallback(url, method, accept)
            }
        }
        if (isLiveMediaMonitorEnabled) {
            BrowserServiceWorkerMonitor.register(listener)
        }
        onDispose {
            BrowserServiceWorkerMonitor.unregister(listener)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.clearHistory()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    LaunchedEffect(webViewRef, isDesktopMode) {
        val wv = webViewRef ?: return@LaunchedEffect
        val baseUa = defaultUserAgent ?: wv.settings.userAgentString.also { defaultUserAgent = it }
        wv.settings.userAgentString = if (isDesktopMode) {
            BrowserUrlAndMediaUtils.DESKTOP_USER_AGENT
        } else {
            baseUa
        }
        wv.settings.useWideViewPort = isDesktopMode
        wv.settings.loadWithOverviewMode = isDesktopMode
    }

    LaunchedEffect(webViewRef, isPrivacyMode, sessionClearToken) {
        val wv = webViewRef ?: return@LaunchedEffect
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !isPrivacyMode)
        if (isPrivacyMode || sessionClearToken > 0L) {
            wv.clearCache(true)
            wv.clearFormData()
        }
    }

    LaunchedEffect(webViewRef, pendingUrlCommand?.nonce) {
        val cmd = pendingUrlCommand ?: return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        if (cmd.tabId == currentTab.id) {
            wv.loadUrl(cmd.url)
            onUrlCommandConsumed(cmd.nonce)
        }
    }

    LaunchedEffect(webViewRef, pendingAction?.nonce) {
        val act = pendingAction ?: return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        if (act.tabId != currentTab.id) return@LaunchedEffect
        when (act.action) {
            BrowserWebAction.BACK -> if (wv.canGoBack()) wv.goBack()
            BrowserWebAction.FORWARD -> if (wv.canGoForward()) wv.goForward()
            BrowserWebAction.RELOAD -> wv.reload()
            BrowserWebAction.STOP -> wv.stopLoading()
            BrowserWebAction.CLEAR_SESSION -> {
                wv.clearCache(true)
                wv.clearFormData()
                wv.clearHistory()
            }
            BrowserWebAction.SCAN_MEDIA -> {
                wv.evaluateJavascript(BrowserUrlAndMediaUtils.MEDIA_SCAN_JAVASCRIPT) { result ->
                    onMediaScanResult(result ?: "null")
                }
            }
            BrowserWebAction.CAPTURE_VIEWPORT -> {
                val bmp = captureWebViewViewport(wv)
                onViewportCaptured(bmp, wv.title.orEmpty(), wv.url ?: currentTab.url, false)
            }
            BrowserWebAction.CAPTURE_AND_SCROLL -> {
                val bmp = captureWebViewViewport(wv)
                onViewportCaptured(bmp, wv.title.orEmpty(), wv.url ?: currentTab.url, true)
                val scrollStep = (wv.height * 0.85f).toInt().coerceAtLeast(160)
                wv.scrollBy(0, scrollStep)
            }
        }
        onActionConsumed(act.nonce)
    }

    AndroidView(
        factory = { context ->
            createSafeWebView(
                context = context,
                initialUrl = currentTab.url,
                isDesktopMode = currentDesktop,
                isPrivacyMode = currentPrivacy,
                onTabStateUpdate = { url, title, loading, progress, back, forward, err, clearErr ->
                    onTabStateUpdate(currentTab.id, url, title, loading, progress, back, forward, err, clearErr)
                },
                onCleartextBlocked = { blockedUrl ->
                    if (!currentTab.allowCleartextForTab) {
                        onCleartextBlocked(blockedUrl)
                    }
                },
                allowCleartextProvider = { currentTab.allowCleartextForTab },
                onUnsafeSchemeBlocked = onUnsafeSchemeBlocked,
                onDownloadRequested = onDownloadRequested,
                onLinkLongPress = onLinkLongPress,
                liveMonitorProvider = { currentLiveMonitor },
                onLiveMediaRequest = { url, method, accept ->
                    currentLiveRequestCallback(url, method, accept)
                },
            ).also { wv ->
                defaultUserAgent = wv.settings.userAgentString
                webViewRef = wv
            }
        },
        modifier = modifier,
    )
}

@SuppressLint("SetJavaScriptEnabled")
private fun createSafeWebView(
    context: Context,
    initialUrl: String,
    isDesktopMode: Boolean,
    isPrivacyMode: Boolean,
    allowCleartextProvider: () -> Boolean,
    onTabStateUpdate: (
        url: String?,
        title: String?,
        isLoading: Boolean?,
        progress: Int?,
        canGoBack: Boolean?,
        canGoForward: Boolean?,
        error: String?,
        clearError: Boolean,
    ) -> Unit,
    onCleartextBlocked: (String) -> Unit,
    onUnsafeSchemeBlocked: (String) -> Unit,
    onDownloadRequested: (
        url: String,
        contentDisposition: String?,
        mimeType: String?,
        userAgent: String?,
    ) -> Unit,
    onLinkLongPress: (url: String, isImage: Boolean) -> Unit,
    liveMonitorProvider: () -> Boolean,
    onLiveMediaRequest: (url: String, method: String?, acceptHeader: String?) -> Unit,
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        isFocusable = true
        isFocusableInTouchMode = true

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
            if (isDesktopMode) {
                userAgentString = BrowserUrlAndMediaUtils.DESKTOP_USER_AGENT
                useWideViewPort = true
                loadWithOverviewMode = true
            }
        }

        CookieManager.getInstance().setAcceptCookie(!isPrivacyMode)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, !isPrivacyMode)

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onTabStateUpdate(null, null, newProgress < 100, newProgress, null, null, null, false)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                onTabStateUpdate(null, title, null, null, null, null, null, false)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val targetUrl = request?.url?.toString().orEmpty()
                if (BrowserUrlAndMediaUtils.isBlockedScheme(targetUrl) || !BrowserUrlAndMediaUtils.isSafeWebScheme(targetUrl)) {
                    onUnsafeSchemeBlocked("Blocked external/unsafe link scheme.")
                    return true
                }
                if (BrowserUrlAndMediaUtils.isCleartextHttp(targetUrl) && !allowCleartextProvider()) {
                    onCleartextBlocked(targetUrl)
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                onTabStateUpdate(url, null, true, 10, view?.canGoBack(), view?.canGoForward(), null, true)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                onTabStateUpdate(url, view?.title, false, 100, view?.canGoBack(), view?.canGoForward(), null, false)
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                if (request != null && liveMonitorProvider()) {
                    val url = request.url?.toString()
                    if (!url.isNullOrBlank()) {
                        val accept = request.requestHeaders?.get("Accept")
                            ?: request.requestHeaders?.get("accept")
                        onLiveMediaRequest(url, request.method, accept)
                    }
                }
                // Always return null so Chromium handles the request natively with full HTTP/2, cache, and CORS parity.
                return null
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString().orEmpty().ifBlank { "Unable to load page." }
                    onTabStateUpdate(null, null, false, 0, view?.canGoBack(), view?.canGoForward(), desc, false)
                }
            }
        }

        setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            onDownloadRequested(url, contentDisposition, mimeType, userAgent)
        }

        setOnLongClickListener { view ->
            val result = (view as? WebView)?.hitTestResult ?: return@setOnLongClickListener false
            val extra = result.extra?.takeIf { it.isNotBlank() } ?: return@setOnLongClickListener false
            when (result.type) {
                WebView.HitTestResult.IMAGE_TYPE,
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
                -> {
                    onLinkLongPress(extra, true)
                    true
                }
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                    onLinkLongPress(extra, false)
                    true
                }
                else -> false
            }
        }

        if (BrowserUrlAndMediaUtils.isSafeWebScheme(initialUrl)) {
            loadUrl(initialUrl)
        }
    }
}

private fun captureWebViewViewport(webView: WebView): Bitmap? {
    val width = webView.width
    val height = webView.height
    if (width <= 0 || height <= 0) return null
    val scale = if (width > 1600) 1600f / width.toFloat() else 1f
    val outWidth = (width * scale).toInt().coerceAtLeast(1)
    val outHeight = (height * scale).toInt().coerceAtLeast(1)
    return runCatching {
        val bitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.scale(scale, scale)
        canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
        webView.draw(canvas)
        bitmap
    }.getOrNull()
}

/**
 * Process-scoped passive ServiceWorker request observer (API 24+) that safely delegates
 * to the currently active Browser tab only when Live Monitor is toggled on.
 */
private object BrowserServiceWorkerMonitor {
    @Volatile
    private var activeListener: ((String, String?, String?) -> Unit)? = null

    @Volatile
    private var initialized: Boolean = false

    fun register(listener: (String, String?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        activeListener = listener
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    runCatching {
                        ServiceWorkerController.getInstance().setServiceWorkerClient(
                            object : ServiceWorkerClient() {
                                override fun shouldInterceptRequest(
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    val callback = activeListener
                                    if (callback != null && request != null) {
                                        val url = request.url?.toString()
                                        if (!url.isNullOrBlank()) {
                                            val accept = request.requestHeaders?.get("Accept")
                                                ?: request.requestHeaders?.get("accept")
                                            callback(url, request.method, accept)
                                        }
                                    }
                                    return null
                                }
                            },
                        )
                    }
                    initialized = true
                }
            }
        }
    }

    fun unregister(listener: (String, String?, String?) -> Unit) {
        if (activeListener === listener) {
            activeListener = null
        }
    }
}
