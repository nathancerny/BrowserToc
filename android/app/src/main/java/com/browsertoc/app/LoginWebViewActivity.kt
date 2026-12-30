package com.browsertoc.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.browsertoc.app.databinding.ActivityLoginWebviewBinding

/**
 * Clean, store-safe in-app WebView dedicated to signing into a chosen game site.
 * Shares the app-wide CookieManager and localStorage with WebViewManager so logins
 * persist automatically across every game card on the same domain (e.g., all 10 NYT games).
 */
class LoginWebViewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginWebviewBinding

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginWebviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val siteName = intent.getStringExtra(EXTRA_SITE_NAME).orEmpty().ifBlank { "Sign In" }
        val domain = intent.getStringExtra(EXTRA_DOMAIN).orEmpty()
        val loginUrl = intent.getStringExtra(EXTRA_LOGIN_URL).orEmpty()

        ViewCompat.setOnApplyWindowInsetsListener(binding.loginWebRoot) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.loginWebRoot.setPadding(sys.left, sys.top, sys.right, maxOf(sys.bottom, ime.bottom))
            insets
        }

        binding.txtLoginWebTitle.text = "Sign in to $siteName"
        binding.txtLoginWebDomain.text = domain

        val finishWithFlush = View.OnClickListener {
            runCatching { CookieManager.getInstance().flush() }
            setResult(RESULT_OK, Intent().putExtra(EXTRA_DOMAIN, domain))
            finish()
        }
        binding.btnLoginWebClose.setOnClickListener(finishWithFlush)
        binding.btnLoginWebDone.setOnClickListener(finishWithFlush)

        val wv = binding.loginWebView
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            wv.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = userAgentString
                .replace("; wv)", ")")
                .replace(" Version/4.0", "")
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    binding.loginWebProgress.visibility = View.VISIBLE
                    binding.loginWebProgress.progress = newProgress
                } else {
                    binding.loginWebProgress.visibility = View.GONE
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val temp = WebView(this@LoginWebViewActivity)
                temp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                        val url = req?.url?.toString() ?: return false
                        if (url.startsWith("http")) view?.loadUrl(url)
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
            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank()) {
                    binding.txtLoginWebDomain.text = url.substringAfter("://").substringBefore("/")
                }
                runCatching { CookieManager.getInstance().flush() }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (wv.canGoBack()) {
                    wv.goBack()
                } else {
                    runCatching { CookieManager.getInstance().flush() }
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_DOMAIN, domain))
                    finish()
                }
            }
        })

        if (loginUrl.startsWith("http")) {
            wv.loadUrl(loginUrl)
        }
    }

    override fun onPause() {
        binding.loginWebView.onPause()
        runCatching { CookieManager.getInstance().flush() }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        binding.loginWebView.onResume()
    }

    override fun onDestroy() {
        runCatching { CookieManager.getInstance().flush() }
        binding.loginWebView.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SITE_NAME = "site_name"
        const val EXTRA_DOMAIN = "domain"
        const val EXTRA_LOGIN_URL = "login_url"
    }
}
