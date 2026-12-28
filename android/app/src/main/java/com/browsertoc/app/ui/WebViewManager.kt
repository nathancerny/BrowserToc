package com.browsertoc.app.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.browsertoc.app.data.SiteAccounts

/**
 * Clean, store-safe LRU WebView pool.
 * Zero JavaScript injection, zero clipboard/DOM hooks — every webpage renders untouched.
 */
class WebViewManager(
    private val context: Context,
    private val useDesktopUa: () -> Boolean,
    private val onProgress: (key: String, progress: Int) -> Unit,
    private val onState: (key: String, isLoading: Boolean, error: String?) -> Unit,
    private val onUrlTitle: (key: String, title: String, url: String) -> Unit
) {

    data class Entry(
        val key: String,
        val webView: WebView,
        var currentUrl: String,
        var currentTitle: String = "",
        var progress: Int = 0,
        var isLoading: Boolean = true,
        var error: String? = null
    )

    private val pool = LinkedHashMap<String, Entry>(MAX_POOL, 0.75f, true)
    private var defaultMobileUa: String = ""

    init {
        CookieManager.getInstance().setAcceptCookie(true)
    }

    fun getOrCreate(key: String, url: String): Entry {
        pool[key]?.let { existing ->
            if (existing.currentUrl != url && existing.webView.url.isNullOrBlank()) {
                existing.currentUrl = url
                existing.webView.loadUrl(url)
            }
            return existing
        }

        while (pool.size >= MAX_POOL) {
            val eldest = pool.entries.firstOrNull()?.key ?: break
            pool.remove(eldest)?.let { destroy(it.webView) }
        }

        val wv = createWebView(key, url)
        val entry = Entry(key, wv, url, "", 10, true, null)
        pool[key] = entry
        wv.loadUrl(url)
        return entry
    }

    fun peek(key: String): Entry? = pool[key]

    fun preload(key: String, url: String) {
        if (pool.containsKey(key) || pool.size >= MAX_POOL) return
        getOrCreate(key, url)
    }

    fun loadUrlIn(key: String, url: String) {
        val entry = getOrCreate(key, url)
        entry.currentUrl = url
        entry.error = null
        entry.isLoading = true
        entry.progress = 10
        entry.webView.loadUrl(url)
    }

    fun reload(key: String) {
        val entry = pool[key] ?: return
        entry.error = null
        entry.isLoading = true
        entry.progress = 10
        entry.webView.reload()
    }

    fun reloadDomain(domain: String) {
        flushCookies()
        pool.values.forEach { entry ->
            if (SiteAccounts.matchesDomain(entry.currentUrl, domain)) {
                entry.webView.reload()
            }
        }
    }

    fun applyUaAll() {
        val desktop = useDesktopUa()
        pool.values.forEach { entry ->
            entry.webView.settings.userAgentString = resolveUa(desktop)
            entry.webView.reload()
        }
    }

    fun pauseAllExcept(activeKey: String?) {
        pool.values.forEach {
            if (it.key == activeKey) it.webView.onResume() else it.webView.onPause()
        }
        flushCookies()
    }

    fun onPause() {
        pool.values.forEach { it.webView.onPause() }
        flushCookies()
    }

    fun onResume(activeKey: String?) {
        activeKey?.let { pool[it]?.webView?.onResume() }
    }

    fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }

    fun destroyAll() {
        flushCookies()
        pool.values.forEach { destroy(it.webView) }
        pool.clear()
    }

    private fun destroy(wv: WebView) {
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.stopLoading()
        wv.webChromeClient = null
        wv.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(key: String, initialUrl: String): WebView {
        val wv = WebView(context).apply {
            setBackgroundColor(Color.parseColor("#0C0F14"))
            overScrollMode = View.OVER_SCROLL_NEVER
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
            }
        }

        val s = wv.settings
        if (defaultMobileUa.isEmpty()) {
            defaultMobileUa = s.userAgentString
                .replace("; wv)", ")")
                .replace(" Version/4.0", "")
        }
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.userAgentString = resolveUa(useDesktopUa())

        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                pool[key]?.progress = newProgress
                onProgress(key, newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                val e = pool[key] ?: return
                if (!title.isNullOrBlank()) {
                    e.currentTitle = title
                    onUrlTitle(key, title, e.currentUrl)
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val temp = WebView(context)
                temp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                        val url = req?.url?.toString() ?: return false
                        if (url.startsWith("http")) view?.loadUrl(url) else openExternal(url)
                        temp.destroy()
                        return true
                    }
                }
                (resultMsg?.obj as? WebView.WebViewTransport)?.webView = temp
                resultMsg?.sendToTarget()
                return true
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, req: WebResourceRequest?): Boolean {
                val url = req?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) return false
                openExternal(url)
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                val e = pool[key] ?: return
                if (!url.isNullOrBlank()) e.currentUrl = url
                e.isLoading = true
                e.error = null
                onState(key, true, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val e = pool[key] ?: return
                if (!url.isNullOrBlank()) e.currentUrl = url
                e.isLoading = false
                e.progress = 100
                e.currentTitle = view?.title?.ifBlank { e.currentTitle } ?: e.currentTitle
                onProgress(key, 100)
                onState(key, false, e.error)
                onUrlTitle(key, e.currentTitle, e.currentUrl)
                flushCookies()
            }

            override fun onReceivedError(view: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                if (req?.isForMainFrame != true) return
                val e = pool[key] ?: return
                e.isLoading = false
                e.error = err?.description?.toString()?.ifBlank { "Unable to load page" } ?: "Unable to load page"
                onState(key, false, e.error)
            }
        }
        return wv
    }

    private fun openExternal(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: ActivityNotFoundException) {
        }
    }

    private fun resolveUa(desktop: Boolean): String = if (desktop) {
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    } else defaultMobileUa

    companion object {
        private const val MAX_POOL = 8
    }
}
