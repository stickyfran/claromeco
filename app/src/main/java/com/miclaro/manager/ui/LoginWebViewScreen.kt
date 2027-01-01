package com.miclaro.manager.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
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
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import com.miclaro.manager.data.ClaroApiClient
import com.miclaro.manager.data.SessionManager
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginWebViewScreen(
    sessionManager: SessionManager,
    initialUrl: String = ClaroApiClient.HOME_URL,
    isQuickWebView: Boolean = false,
    autoRelogin: Boolean = false,
    onCloseQuickWebView: () -> Unit = {},
    onLoginSuccess: (String) -> Unit
) {
    var isLoading by remember { mutableStateOf(true) }
    var captured by remember { mutableStateOf(false) }
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun finishAndCapture() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()
        val cookies = cookieManager.getCookie(ClaroApiClient.BASE_URL)
        val wv = webViewHolder[0]
        if (wv != null) {
            wv.evaluateJavascript("document.body ? document.body.innerText : ''") { raw ->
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
        } else if (!cookies.isNullOrBlank()) {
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

    DisposableEffect(Unit) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            webViewHolder[0]?.let { wv ->
                wv.stopLoading()
                wv.destroy()
                webViewHolder[0] = null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            autoRelogin -> "Renovando sesión automáticamente..."
                            initialUrl.contains("botmaker.com") -> "Atención al cliente Claro"
                            initialUrl.contains("simple.claro.com.ar") -> "Packs y Recargas Claro"
                            isQuickWebView -> "Mi Claro Web"
                            else -> "Iniciar sesión en Mi Claro"
                        }
                    )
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
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        WebView(context).apply {
                            webViewHolder[0] = this
                            setBackgroundColor(android.graphics.Color.parseColor("#0F1115"))
                            cm.setAcceptThirdPartyCookies(this, true)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            webChromeClient = WebChromeClient()

                            if (!isQuickWebView) {
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onApiResponse(url: String, body: String) {
                                            if (url.contains("m-miclaro.claro.com.ar") || url.contains("simple.claro.com.ar")) {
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

                                        @JavascriptInterface
                                        fun onUsernameSubmitted(username: String) {
                                            sessionManager.saveUsernameTemp(username)
                                        }

                                        @JavascriptInterface
                                        fun onPasswordSubmitted(password: String) {
                                            val user = sessionManager.getSavedUsername().orEmpty()
                                            if (user.isNotBlank() && password.isNotBlank()) {
                                                sessionManager.saveCredentials(user, password)
                                            }
                                        }
                                    },
                                    "ClaroBridge"
                                )
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    isLoading = true
                                    val reqUrl = request?.url?.toString()
                                    if (reqUrl != null && reqUrl.startsWith("http://") && reqUrl.contains("claro.com.ar", ignoreCase = true)) {
                                        view?.loadUrl(ClaroApiClient.upgradeClaroHttps(reqUrl))
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: Bitmap?
                                ) {
                                    isLoading = true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isLoading = false
                                    if (url != null && url.startsWith(ClaroApiClient.BASE_URL)) {
                                        injectClaroBridge(view)
                                    }

                                    if (url != null && url.contains("ingreso.claro.com.ar")) {
                                        injectKeycloakCredentialHook(
                                            view = view,
                                            autoRelogin = autoRelogin,
                                            savedUser = sessionManager.getSavedUsername(),
                                            savedPass = sessionManager.getSavedPassword()
                                        )
                                    }

                                    if (!isQuickWebView && !captured && url != null &&
                                        url.startsWith(ClaroApiClient.BASE_URL) &&
                                        (url.contains("/home") || url.contains("/elegirservicio"))
                                    ) {
                                        mainHandler.postDelayed({
                                            if (!captured) {
                                                finishAndCapture()
                                            }
                                        }, 1500L)
                                    }
                                }
                            }
                            loadUrl(ClaroApiClient.upgradeClaroHttps(initialUrl))
                        }
                    }
                )
            }
        }
    }
}

fun injectKeycloakCredentialHook(
    view: WebView?,
    autoRelogin: Boolean,
    savedUser: String?,
    savedPass: String?
) {
    val safeUserJs = JSONObject.quote(savedUser.orEmpty())
    val safePassJs = JSONObject.quote(savedPass.orEmpty())
    view?.evaluateJavascript(
        """
        (function() {
            const form = document.querySelector('#kc-form-login, form');
            const uInput = document.querySelector('#username, input[name="username"]');
            const pInput = document.querySelector('#password, input[name="password"]');

            const captureNow = function() {
                if (uInput && uInput.value) window.ClaroBridge?.onUsernameSubmitted(uInput.value);
                if (pInput && pInput.value) window.ClaroBridge?.onPasswordSubmitted(pInput.value);
            };

            if (uInput && !uInput.__claroHooked) {
                uInput.__claroHooked = true;
                uInput.addEventListener('input', captureNow);
                uInput.addEventListener('change', captureNow);
            }
            if (pInput && !pInput.__claroHooked) {
                pInput.__claroHooked = true;
                pInput.addEventListener('input', captureNow);
                pInput.addEventListener('change', captureNow);
            }
            if (form && !form.__claroCredHooked) {
                form.__claroCredHooked = true;
                form.addEventListener('submit', captureNow);
                form.querySelectorAll('button, input[type="submit"]').forEach(btn => {
                    btn.addEventListener('click', captureNow);
                });
            }

            if ($autoRelogin) {
                const userVal = $safeUserJs;
                const passVal = $safePassJs;
                setTimeout(function() {
                    if (uInput && userVal) {
                        uInput.value = userVal;
                        uInput.dispatchEvent(new Event('input', { bubbles: true }));
                        const btn = document.querySelector('#kc-login, button[type="submit"], input[type="submit"]');
                        if (btn) btn.click();
                        else if (form) form.submit();
                    } else if (pInput && passVal) {
                        pInput.value = passVal;
                        pInput.dispatchEvent(new Event('input', { bubbles: true }));
                        const btn = document.querySelector('#kc-login, button[type="submit"], input[type="submit"]');
                        if (btn) btn.click();
                        else if (form) form.submit();
                    }
                }, 400);
            }
        })();
        """.trimIndent(),
        null
    )
}

/**
 * Silent 1dp WebView that automatically logs in using encrypted credentials
 * without navigating away from the Dashboard.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HiddenAutoReloginWebView(
    sessionManager: SessionManager,
    attempt: Int,
    onSuccess: (String) -> Unit,
    onTimeoutOrError: () -> Unit
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }

    LaunchedEffect(attempt) {
        delay(18_000L)
        onTimeoutOrError()
    }

    DisposableEffect(attempt) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            webViewHolder[0]?.let { wv ->
                wv.stopLoading()
                wv.destroy()
                webViewHolder[0] = null
            }
        }
    }

    Box(modifier = Modifier.size(1.dp)) {
        AndroidView(
            modifier = Modifier.size(1.dp),
            factory = { context ->
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                WebView(context).apply {
                    webViewHolder[0] = this
                    cm.setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    var done = false

                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (done || url == null) return
                            if (url.contains("ingreso.claro.com.ar")) {
                                injectKeycloakCredentialHook(
                                    view = view,
                                    autoRelogin = true,
                                    savedUser = sessionManager.getSavedUsername(),
                                    savedPass = sessionManager.getSavedPassword()
                                )
                            } else if (url.startsWith(ClaroApiClient.BASE_URL) &&
                                (url.contains("/home") || url.contains("/elegirservicio"))
                            ) {
                                mainHandler.postDelayed({
                                    if (!done) {
                                        cm.flush()
                                        val cookies = cm.getCookie(ClaroApiClient.BASE_URL)
                                        if (!cookies.isNullOrBlank()) {
                                            done = true
                                            onSuccess(cookies)
                                        }
                                    }
                                }, 1200L)
                            }
                        }
                    }
                    loadUrl(ClaroApiClient.HOME_URL)
                }
            }
        )
    }
}

private fun injectClaroBridge(view: WebView?) {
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
