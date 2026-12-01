package de.mm20.launcher2.b2m

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONObject

/**
 * Full B2M interface in a WebView. Cookies and DOM storage are persistent, so
 * the PIN session survives app restarts.
 */
class B2mWebActivity : Activity() {

    private lateinit var webView: WebView
    private var autoLoginAttempted = false
    private var token: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = B2mConfigStore(this)
        val config = store.current()
        token = config.pin.ifBlank { config.token }

        val requested = intent?.getStringExtra(EXTRA_URL)
        val url = requested?.takeIf { it.isNotBlank() } ?: config.webUrl()
        if (url.isBlank()) {
            finish()
            return
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)

        webView = WebView(this)
        webView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            loadWithOverviewMode = true
            useWideViewPort = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = "$userAgentString B2MLauncher"
        }
        cookieManager.setAcceptThirdPartyCookies(webView, true)
        webView.setBackgroundColor(android.graphics.Color.parseColor("#0B0F1A"))
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                super.onPageFinished(view, loadedUrl)
                tryAutoLogin(view, loadedUrl)
            }
        }

        val container = FrameLayout(this)
        container.addView(webView)
        setContentView(container)

        webView.loadUrl(url)
    }

    private fun tryAutoLogin(view: WebView?, loadedUrl: String?) {
        if (autoLoginAttempted || token.isBlank()) return
        if (loadedUrl == null || !loadedUrl.contains("/login")) return
        autoLoginAttempted = true
        val quoted = JSONObject.quote(token)
        val script = """
            (function() {
              try {
                fetch('/api/auth/login', {
                  method: 'POST',
                  headers: {'Content-Type': 'application/json'},
                  body: JSON.stringify({pin: $quoted})
                }).then(function(r) {
                  return r.ok ? r.json() : null;
                }).then(function(data) {
                  if (data) { window.location.href = (data.redirect || '/learn'); }
                }).catch(function() {});
              } catch (e) {}
            })();
        """.trimIndent()
        view?.evaluateJavascript(script, null)
    }

    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "de.mm20.launcher2.b2m.EXTRA_URL"

        fun urlFor(config: B2mConfig, path: String?): String {
            if (path.isNullOrBlank()) return config.webUrl()
            if (path.startsWith("http://") || path.startsWith("https://")) return path
            return config.webUrl(path)
        }

        fun intent(context: Context, url: String): Intent {
            return Intent(context, B2mWebActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        fun open(context: Context, config: B2mConfig, path: String? = null) {
            context.startActivity(intent(context, urlFor(config, path)))
        }
    }
}
