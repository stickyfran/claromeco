package com.miclaro.manager.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.miclaro.manager.ui.injectKeycloakCredentialHook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Performs silent headless WebView auto-relogin in background (up to 2 attempts)
 * without requiring any user click.
 */
object HeadlessAuthHelper {

    suspend fun tryAutoRelogin(context: Context, sessionManager: SessionManager): Boolean {
        if (!sessionManager.hasCredentials()) return false

        for (attempt in 1..2) {
            val ok = withTimeoutOrNull(20_000L) {
                runSingleAttempt(context, sessionManager)
            } == true
            if (ok) return true
        }
        return false
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runSingleAttempt(
        context: Context,
        sessionManager: SessionManager
    ): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
            cm.setAcceptCookie(true)

            val mainHandler = Handler(Looper.getMainLooper())
            val wv = WebView(context)
            cm.setAcceptThirdPartyCookies(wv, true)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.databaseEnabled = true
            wv.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW

            var finished = false
            fun complete(success: Boolean) {
                if (!finished) {
                    finished = true
                    wv.destroy()
                    if (cont.isActive) cont.resume(success)
                }
            }

            cont.invokeOnCancellation {
                mainHandler.post {
                    if (!finished) {
                        finished = true
                        wv.destroy()
                    }
                }
            }

            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (finished || url == null) return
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
                            if (!finished) {
                                cm.flush()
                                val cookies = cm.getCookie(ClaroApiClient.BASE_URL)
                                if (!cookies.isNullOrBlank()) {
                                    sessionManager.saveCookies(cookies)
                                    complete(true)
                                } else {
                                    complete(false)
                                }
                            }
                        }, 1200L)
                    }
                }
            }

            wv.loadUrl(ClaroApiClient.HOME_URL)
        }
    }
}
