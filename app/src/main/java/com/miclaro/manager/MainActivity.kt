package com.miclaro.manager

import android.os.Bundle
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.miclaro.manager.data.ClaroApiClient
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.SessionExpiredException
import com.miclaro.manager.data.SessionManager
import com.miclaro.manager.ui.DashboardScreen
import com.miclaro.manager.ui.LoginWebViewScreen
import com.miclaro.manager.ui.RechargeSheet
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sessionManager = SessionManager(applicationContext)
        val apiClient = ClaroApiClient(sessionManager)

        setContent {
            MaterialTheme {
                val scope = rememberCoroutineScope()
                var isLoggedIn by remember { mutableStateOf(sessionManager.hasSession()) }
                var lines by remember { mutableStateOf<List<ClaroLine>>(emptyList()) }
                var isRefreshing by remember { mutableStateOf(false) }
                var errorMessage by remember { mutableStateOf<String?>(null) }
                var rechargeTarget by remember { mutableStateOf<ClaroLine?>(null) }
                var isSubmittingRecharge by remember { mutableStateOf(false) }
                var showQuickWebView by remember { mutableStateOf(false) }
                var quickWebViewUrl by remember { mutableStateOf(ClaroApiClient.HOME_URL) }

                fun refreshLines() {
                    scope.launch {
                        isRefreshing = true
                        errorMessage = null
                        try {
                            lines = apiClient.fetchLinesAndConsumptions()
                        } catch (e: SessionExpiredException) {
                            sessionManager.clearSession()
                            isLoggedIn = false
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "Error al actualizar consumos"
                        } finally {
                            isRefreshing = false
                        }
                    }
                }

                LaunchedEffect(isLoggedIn) {
                    if (isLoggedIn) {
                        refreshLines()
                    }
                }

                if (!isLoggedIn || showQuickWebView) {
                    LoginWebViewScreen(
                        sessionManager = sessionManager,
                        initialUrl = if (showQuickWebView) quickWebViewUrl else ClaroApiClient.HOME_URL,
                        isQuickWebView = showQuickWebView,
                        onCloseQuickWebView = {
                            showQuickWebView = false
                            refreshLines()
                        },
                        onLoginSuccess = { cookies ->
                            sessionManager.saveCookies(cookies)
                            isLoggedIn = true
                            showQuickWebView = false
                        }
                    )
                } else {
                    DashboardScreen(
                        lines = lines,
                        isRefreshing = isRefreshing,
                        errorMessage = errorMessage,
                        diagnosticText = apiClient.getDiagnosticSummary(),
                        onRefresh = { refreshLines() },
                        onRechargeClick = {
                            quickWebViewUrl = ClaroApiClient.RECHARGE_URL
                            showQuickWebView = true
                        },
                        onBuyPacksClick = {
                            quickWebViewUrl = ClaroApiClient.PACKS_URL
                            showQuickWebView = true
                        },
                        onBuyRecommendedPackClick = { packId ->
                            quickWebViewUrl = ClaroApiClient.buyPackUrl(packId)
                            showQuickWebView = true
                        },
                        onOpenQuickWebView = {
                            quickWebViewUrl = ClaroApiClient.HOME_URL
                            showQuickWebView = true
                        },
                        onLogout = {
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                            sessionManager.clearSession()
                            lines = emptyList()
                            isLoggedIn = false
                        }
                    )

                    rechargeTarget?.let { target ->
                        RechargeSheet(
                            line = target,
                            isSubmitting = isSubmittingRecharge,
                            onDismiss = { rechargeTarget = null },
                            onConfirmRecharge = { amount ->
                                scope.launch {
                                    isSubmittingRecharge = true
                                    val result = apiClient.rechargeLine(target.lineNumber, amount)
                                    isSubmittingRecharge = false
                                    result.onSuccess { msg ->
                                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                                        rechargeTarget = null
                                        refreshLines()
                                    }.onFailure { err ->
                                        if (err is SessionExpiredException) {
                                            sessionManager.clearSession()
                                            rechargeTarget = null
                                            isLoggedIn = false
                                        } else {
                                            Toast.makeText(
                                                this@MainActivity,
                                                err.message ?: "Error al recargar",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
