package com.miclaro.manager.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import com.miclaro.manager.data.ClaroApiClient
import com.miclaro.manager.data.SessionManager

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginWebViewScreen(
    sessionManager: SessionManager,
    isQuickWebView: Boolean = false,
    onCloseQuickWebView: () -> Unit = {},
    onLoginSuccess: (String) -> Unit
) {
    var isLoading by remember { mutableStateOf(true) }
    var captured by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun finishAndCapture() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()
        val cookies = cookieManager.getCookie(ClaroApiClient.BASE_URL)
        webViewRef?.evaluateJavascript("document.body ? document.body.innerText : ''") { raw ->
            val cleaned = raw?.trim('"')
                ?.replace("\\n", "\n")
                ?.replace("\\\"", "\"")
                .orEmpty()
            if (cleaned.isNotBlank()) {
                sessionManager.saveDomSnapshot(cleaned)
            }
            if (!cookies.isNullOrBlank()) {
                if (isQuickWebView) {
                    sessionManager.saveCookies(cookies)
                    onCloseQuickWebView()
                } else if (!captured) {
                    captured = true
                    onLoginSuccess(cookies)
                }
            } else if (isQuickWebView) {
                onCloseQuickWebView()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (isQuickWebView) "Mi Claro Web" else "Iniciar sesión en Mi Claro")
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFFDA291C),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    if (isQuickWebView) {
                        IconButton(onClick = onCloseQuickWebView) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { finishAndCapture() }) {
                        Icon(Icons.Default.Check, contentDescription = "Continuar al Dashboard")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFFDA291C)
                )
            }
            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        CookieManager.getInstance().setAcceptCookie(true)
                        WebView(context).apply {
                            webViewRef = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onApiResponse(url: String, body: String) {
                                        if (url.contains("claro.com.ar") || url.contains("claro.amx")) {
                                            sessionManager.saveCapturedPayload(url, body)
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onBearerToken(token: String) {
                                        if (token.startsWith("Bearer ", ignoreCase = true)) {
                                            sessionManager.saveBearerToken(token)
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onDomText(text: String) {
                                        if (text.isNotBlank()) {
                                            sessionManager.saveDomSnapshot(text)
                                        }
                                    }
                                },
                                "ClaroBridge"
                            )

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    isLoading = true
                                    return false
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isLoading = false
                                    if (url != null && url.startsWith(ClaroApiClient.BASE_URL)) {
                                        view?.evaluateJavascript(
                                            """
                                            (function() {
                                                if (!window.__claroHooked) {
                                                    window.__claroHooked = true;
                                                    const origFetch = window.fetch;
                                                    window.fetch = async function(...args) {
                                                        try {
                                                            const init = args[1] || {};
                                                            const hdrs = init.headers || {};
                                                            const auth = hdrs['Authorization'] || hdrs['authorization'];
                                                            if (auth) window.ClaroBridge?.onBearerToken(auth);
                                                        } catch(e) {}
                                                        const resp = await origFetch.apply(this, args);
                                                        try {
                                                            const clone = resp.clone();
                                                            const u = typeof args[0] === 'string' ? args[0] : (args[0]?.url || '');
                                                            clone.text().then(t => {
                                                                if (t && (t.trim().startsWith('{') || t.trim().startsWith('['))) {
                                                                    window.ClaroBridge?.onApiResponse(new URL(u, location.origin).href, t);
                                                                }
                                                            }).catch(() => {});
                                                        } catch(e) {}
                                                        return resp;
                                                    };
                                                    const origOpen = XMLHttpRequest.prototype.open;
                                                    XMLHttpRequest.prototype.open = function(method, u) {
                                                        this._claroUrl = u;
                                                        return origOpen.apply(this, arguments);
                                                    };
                                                    const origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
                                                    XMLHttpRequest.prototype.setRequestHeader = function(k, v) {
                                                        if (k && k.toLowerCase() === 'authorization') {
                                                            window.ClaroBridge?.onBearerToken(v);
                                                        }
                                                        return origSetHeader.apply(this, arguments);
                                                    };
                                                    const origSend = XMLHttpRequest.prototype.send;
                                                    XMLHttpRequest.prototype.send = function() {
                                                        this.addEventListener('load', function() {
                                                            try {
                                                                const t = this.responseText;
                                                                if (t && (t.trim().startsWith('{') || t.trim().startsWith('['))) {
                                                                    window.ClaroBridge?.onApiResponse(new URL(this._claroUrl, location.origin).href, t);
                                                                }
                                                            } catch(e) {}
                                                        });
                                                        return origSend.apply(this, arguments);
                                                    };
                                                }
                                                setTimeout(() => {
                                                    if (document.body) {
                                                        window.ClaroBridge?.onDomText(document.body.innerText || '');
                                                    }
                                                }, 3500);
                                            })();
                                            """.trimIndent(),
                                            null
                                        )
                                    }

                                    if (!isQuickWebView && !captured && url != null &&
                                        url.startsWith(ClaroApiClient.HOME_URL)
                                    ) {
                                        // Wait 4s for SPA XHR calls to finish and be captured before leaving WebView
                                        mainHandler.postDelayed({
                                            if (!captured) {
                                                finishAndCapture()
                                            }
                                        }, 4000L)
                                    }
                                }
                            }
                            loadUrl(ClaroApiClient.HOME_URL)
                        }
                    }
                )
            }
        }
    }
}
