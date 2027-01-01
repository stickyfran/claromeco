package com.miclaro.manager

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.miclaro.manager.data.AppUpdater
import com.miclaro.manager.data.ClaroApiClient
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.ClaroSyncWorker
import com.miclaro.manager.data.PublicCatalogRepository
import com.miclaro.manager.data.PublicCatalogSnapshot
import com.miclaro.manager.data.SessionExpiredException
import com.miclaro.manager.data.SessionManager
import com.miclaro.manager.ui.DashboardScreen
import com.miclaro.manager.ui.HiddenAutoReloginWebView
import com.miclaro.manager.ui.LoginWebViewScreen
import com.miclaro.manager.ui.PacksCatalogSheet
import com.miclaro.manager.ui.PublicCatalogSheet
import com.miclaro.manager.ui.RechargeCatalogSheet
import com.miclaro.manager.ui.theme.ClaroTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val sessionManager = SessionManager(applicationContext)
        val apiClient = ClaroApiClient(sessionManager)
        val publicCatalogRepo = PublicCatalogRepository(sessionManager)
        ClaroSyncWorker.schedule(applicationContext)

        setContent {
            var isDarkMode by remember { mutableStateOf(sessionManager.isDarkMode()) }
            ClaroTheme(darkTheme = isDarkMode) {
                val scope = rememberCoroutineScope()
                var isLoggedIn by remember { mutableStateOf(sessionManager.hasSession()) }
                var needsRelogin by remember { mutableStateOf(false) }
                var autoReloginAttempt by remember { mutableStateOf(0) }
                val view = LocalView.current
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !isDarkMode
                    controller.isAppearanceLightNavigationBars = !isDarkMode
                }
                var lineOrder by remember { mutableStateOf(sessionManager.getLineOrder()) }
                var primaryPhoneLine by remember { mutableStateOf(sessionManager.getPrimaryPhoneLine()) }
                var lines by remember { mutableStateOf(sessionManager.getCachedLines()) }
                var isRefreshing by remember { mutableStateOf(false) }
                var errorMessage by remember { mutableStateOf<String?>(null) }
                var packsTarget by remember { mutableStateOf<ClaroLine?>(null) }
                var rechargeTarget by remember { mutableStateOf<ClaroLine?>(null) }
                var rechargeTargetMinAmount by remember { mutableStateOf<Double?>(null) }
                var showPublicCatalog by remember { mutableStateOf(false) }
                var publicCatalogSnapshot by remember { mutableStateOf<PublicCatalogSnapshot?>(null) }
                var isLoadingPublicCatalog by remember { mutableStateOf(false) }
                var showQuickWebView by remember { mutableStateOf(false) }
                var quickWebViewUrl by remember { mutableStateOf(ClaroApiClient.HOME_URL) }
                var updateStatus by remember { mutableStateOf<String?>(null) }
                var isCheckingUpdate by remember { mutableStateOf(false) }
                val currentVersion = remember { AppUpdater.getCurrentVersionName(applicationContext) }
                val diagnosticText = remember(lines, isRefreshing, errorMessage) {
                    apiClient.getDiagnosticSummary()
                }

                fun openPublicCatalog() {
                    showPublicCatalog = true
                    scope.launch {
                        isLoadingPublicCatalog = true
                        publicCatalogSnapshot = publicCatalogRepo.loadCatalog(forceRefresh = false)
                        isLoadingPublicCatalog = false
                    }
                }

                fun refreshLines(forceCatalog: Boolean = false) {
                    scope.launch {
                        isRefreshing = true
                        errorMessage = null
                        try {
                            val updated = apiClient.fetchLinesAndConsumptions(forceCatalog = forceCatalog)
                            lines = updated
                            packsTarget?.let { cur ->
                                packsTarget = updated.firstOrNull { it.lineNumber == cur.lineNumber }
                            }
                            needsRelogin = false
                        } catch (_: SessionExpiredException) {
                            if (sessionManager.hasCredentials() && autoReloginAttempt == 0) {
                                CookieManager.getInstance().removeAllCookies(null)
                                CookieManager.getInstance().flush()
                                sessionManager.clearSession()
                                needsRelogin = false
                                autoReloginAttempt = 1
                            } else {
                                needsRelogin = true
                            }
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
                        autoRelogin = false,
                        onCloseQuickWebView = {
                            showQuickWebView = false
                            refreshLines()
                        },
                        onLoginSuccess = { cookies ->
                            sessionManager.saveCookies(cookies)
                            needsRelogin = false
                            autoReloginAttempt = 0
                            isLoggedIn = true
                            showQuickWebView = false
                        }
                    )
                } else {
                    DashboardScreen(
                        lines = lines,
                        isRefreshing = isRefreshing,
                        needsRelogin = needsRelogin,
                        autoReloginAttempt = autoReloginAttempt,
                        isDarkMode = isDarkMode,
                        lineOrder = lineOrder,
                        primaryPhoneLine = primaryPhoneLine,
                        currentVersion = currentVersion,
                        updateStatus = updateStatus,
                        isCheckingUpdate = isCheckingUpdate,
                        errorMessage = errorMessage,
                        diagnosticText = diagnosticText,
                        onToggleDarkMode = {
                            val next = !isDarkMode
                            isDarkMode = next
                            sessionManager.setDarkMode(next)
                        },
                        onTogglePrimaryLine = { lineNumber ->
                            val next = if (primaryPhoneLine == lineNumber) null else lineNumber
                            primaryPhoneLine = next
                            sessionManager.savePrimaryPhoneLine(next)
                        },
                        onMoveLine = { lineNumber, delta ->
                            val current = if (lineOrder.isEmpty()) {
                                lines.map { it.lineNumber }
                            } else {
                                val existing = lineOrder.filter { num -> lines.any { it.lineNumber == num } }
                                val missing = lines.map { it.lineNumber }.filter { it !in existing }
                                existing + missing
                            }.toMutableList()
                            val idx = current.indexOf(lineNumber)
                            val target = idx + delta
                            if (idx >= 0 && target in current.indices) {
                                current.removeAt(idx)
                                current.add(target, lineNumber)
                                lineOrder = current
                                sessionManager.saveLineOrder(current)
                            }
                        },
                        onRefresh = { refreshLines() },
                        onCheckUpdate = {
                            scope.launch {
                                isCheckingUpdate = true
                                try {
                                    val res = AppUpdater.checkAndInstallLatest(applicationContext) { status ->
                                        updateStatus = status
                                    }
                                    updateStatus = res.message
                                } catch (e: Exception) {
                                    updateStatus = "Error: ${e.message}"
                                } finally {
                                    isCheckingUpdate = false
                                }
                            }
                        },
                        onReloginClick = {
                            sessionManager.clearSession()
                            isLoggedIn = false
                        },
                        onRechargeClick = { line ->
                            rechargeTarget = line
                        },
                        onBuyPacksClick = { line ->
                            packsTarget = line
                        },
                        onOpenChatClick = { line ->
                            scope.launch {
                                val res = apiClient.resolveChatUrl(line.lineNumber)
                                res.onSuccess { chatUrl ->
                                    quickWebViewUrl = chatUrl
                                    showQuickWebView = true
                                }.onFailure { err ->
                                    if (err is SessionExpiredException) {
                                        needsRelogin = true
                                    } else {
                                        Toast.makeText(
                                            this@MainActivity,
                                            err.message ?: "Error al abrir chat",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        },
                        onOpenQuickWebView = {
                            quickWebViewUrl = ClaroApiClient.HOME_URL
                            showQuickWebView = true
                        },
                        onLogout = {
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                            sessionManager.clearAllOnLogout()
                            sessionManager.saveCachedLines(emptyList())
                            lines = emptyList()
                            needsRelogin = false
                            autoReloginAttempt = 0
                            isLoggedIn = false
                        }
                    )

                    if (autoReloginAttempt in 1..2) {
                        androidx.compose.runtime.key(autoReloginAttempt) {
                            HiddenAutoReloginWebView(
                                sessionManager = sessionManager,
                                attempt = autoReloginAttempt,
                                onSuccess = { cookies ->
                                    sessionManager.saveCookies(cookies)
                                    autoReloginAttempt = 0
                                    needsRelogin = false
                                    refreshLines()
                                },
                                onTimeoutOrError = {
                                    if (autoReloginAttempt < 2) {
                                        CookieManager.getInstance().removeAllCookies(null)
                                        CookieManager.getInstance().flush()
                                        autoReloginAttempt += 1
                                    } else {
                                        autoReloginAttempt = 0
                                        needsRelogin = true
                                    }
                                }
                            )
                        }
                    }

                    packsTarget?.let { target ->
                        var confirmPack by remember { mutableStateOf<com.miclaro.manager.data.AvailablePack?>(null) }
                        var isBuyingPack by remember { mutableStateOf(false) }

                        LaunchedEffect(target.lineNumber) {
                            if (publicCatalogSnapshot == null) {
                                publicCatalogSnapshot = publicCatalogRepo.loadCatalog(forceRefresh = false)
                            }
                            if (target.availablePacks.size <= 2 && !isRefreshing) {
                                refreshLines(forceCatalog = true)
                            }
                        }

                        PacksCatalogSheet(
                            line = target,
                            publicPacks = publicCatalogSnapshot?.packs.orEmpty(),
                            isSyncing = isRefreshing,
                            onOpenPublicCatalog = {
                                packsTarget = null
                                openPublicCatalog()
                            },
                            onDismiss = { packsTarget = null },
                            onSelectPack = { displayPack ->
                                val direct = displayPack.directPack
                                if (direct != null && direct.canBuyWithCredit) {
                                    confirmPack = direct
                                } else if (direct != null) {
                                    val lineNum = target.lineNumber
                                    packsTarget = null
                                    scope.launch {
                                        quickWebViewUrl = apiClient.resolveSsoUrl(
                                            lineNum,
                                            "/inicio/compra-pack?packId=${direct.packId}&sessionOrigin=mimoPdc"
                                        )
                                        showQuickWebView = true
                                    }
                                } else {
                                    val lineNum = target.lineNumber
                                    packsTarget = null
                                    scope.launch {
                                        quickWebViewUrl = apiClient.resolveSsoUrl(
                                            lineNum,
                                            "/inicio/?sessionOrigin=mimoPdc"
                                        )
                                        showQuickWebView = true
                                    }
                                }
                            },
                            onOpenFullWebCatalog = {
                                val lineNum = target.lineNumber
                                packsTarget = null
                                scope.launch {
                                    quickWebViewUrl = apiClient.resolveSsoUrl(
                                        lineNum,
                                        "/inicio/?sessionOrigin=mimoPdc"
                                    )
                                    showQuickWebView = true
                                }
                            }
                        )

                        confirmPack?.let { pack ->
                            val currentBalanceVal = ClaroApiClient.parseCurrencyAmount(target.balance)
                            val packPriceVal = if (pack.priceAmount > 0.0) {
                                pack.priceAmount
                            } else {
                                ClaroApiClient.parseCurrencyAmount(pack.priceText) ?: 0.0
                            }
                            val hasEnoughBalance = currentBalanceVal == null || packPriceVal <= 0.0 || currentBalanceVal >= packPriceVal
                            val missingAmount = if (currentBalanceVal != null && packPriceVal > currentBalanceVal) {
                                packPriceVal - currentBalanceVal
                            } else null
                            val estimatedRemaining = if (currentBalanceVal != null && packPriceVal > 0.0) {
                                currentBalanceVal - packPriceVal
                            } else null

                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { if (!isBuyingPack) confirmPack = null },
                                title = {
                                    androidx.compose.material3.Text(
                                        if (hasEnoughBalance) "Activar pack con saldo" else "Saldo insuficiente"
                                    )
                                },
                                text = {
                                    androidx.compose.material3.Text(
                                        buildString {
                                            append("'${pack.description}' (${pack.priceText}) para ${target.alias} (${target.lineNumber}).")
                                            if (hasEnoughBalance && estimatedRemaining != null) {
                                                append("\n\nSaldo actual: ${target.balance}")
                                                append("\nSaldo estimado luego: $${String.format(java.util.Locale.getDefault(), "%.2f", estimatedRemaining)}")
                                                append("\n\nEl pack se acredita y activa al instante.")
                                            } else if (missingAmount != null) {
                                                append("\n\nSaldo actual: ${target.balance}")
                                                append("\nTe faltan $${String.format(java.util.Locale.getDefault(), "%.0f", missingAmount)} para activarlo con saldo.")
                                            }
                                        }
                                    )
                                },
                                dismissButton = {
                                    if (!hasEnoughBalance) {
                                        androidx.compose.material3.TextButton(
                                            onClick = {
                                                val lineNum = target.lineNumber
                                                confirmPack = null
                                                packsTarget = null
                                                scope.launch {
                                                    quickWebViewUrl = apiClient.resolveSsoUrl(
                                                        lineNum,
                                                        "/inicio/compra-pack?packId=${pack.packId}&sessionOrigin=mimoPdc"
                                                    )
                                                    showQuickWebView = true
                                                }
                                            }
                                        ) {
                                            androidx.compose.material3.Text("Tarjeta / Préstamo")
                                        }
                                    } else {
                                        androidx.compose.material3.TextButton(
                                            enabled = !isBuyingPack,
                                            onClick = { confirmPack = null }
                                        ) {
                                            androidx.compose.material3.Text("Cancelar")
                                        }
                                    }
                                },
                                confirmButton = {
                                    if (!hasEnoughBalance) {
                                        androidx.compose.material3.Button(
                                            onClick = {
                                                val line = target
                                                confirmPack = null
                                                packsTarget = null
                                                rechargeTargetMinAmount = missingAmount
                                                rechargeTarget = line
                                            }
                                        ) {
                                            androidx.compose.material3.Text("Recargar saldo")
                                        }
                                    } else {
                                        androidx.compose.material3.Button(
                                            enabled = !isBuyingPack,
                                            onClick = {
                                                scope.launch {
                                                    isBuyingPack = true
                                                    val res = apiClient.buyPackWithBalance(target.lineNumber, pack)
                                                    isBuyingPack = false
                                                    res.onSuccess { msg ->
                                                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                                                        confirmPack = null
                                                        packsTarget = null
                                                        refreshLines(forceCatalog = false)
                                                    }.onFailure { err ->
                                                        Toast.makeText(
                                                            this@MainActivity,
                                                            err.message ?: "Error al activar pack",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                        ) {
                                            androidx.compose.material3.Text(if (isBuyingPack) "Activando..." else "Activar ahora")
                                        }
                                    }
                                }
                            )
                        }
                    }

                    if (showPublicCatalog) {
                        PublicCatalogSheet(
                            snapshot = publicCatalogSnapshot,
                            isLoading = isLoadingPublicCatalog,
                            onDismiss = { showPublicCatalog = false }
                        )
                    }

                    rechargeTarget?.let { target ->
                        LaunchedEffect(target.lineNumber) {
                            if (publicCatalogSnapshot == null) {
                                publicCatalogSnapshot = publicCatalogRepo.loadCatalog(forceRefresh = false)
                            }
                        }

                        RechargeCatalogSheet(
                            line = target,
                            promoTiers = publicCatalogSnapshot?.rechargePromos
                                ?: com.miclaro.manager.data.PublicCatalogSnapshot.DEFAULT_RECHARGE_PROMOS,
                            targetMinAmount = rechargeTargetMinAmount,
                            onDismiss = {
                                rechargeTarget = null
                                rechargeTargetMinAmount = null
                            },
                            onSelectRecharge = { _ ->
                                val lineNum = target.lineNumber
                                rechargeTarget = null
                                rechargeTargetMinAmount = null
                                val claroPayIntent = packageManager.getLaunchIntentForPackage("com.ar.claropay.app")
                                if (claroPayIntent != null) {
                                    startActivity(claroPayIntent)
                                } else {
                                    scope.launch {
                                        quickWebViewUrl = apiClient.resolveSsoUrl(
                                            lineNum,
                                            "/inicio/fe/recharge-amounts-view?skipLineSelectionPage=true&sessionOrigin=mimoPdc"
                                        )
                                        showQuickWebView = true
                                    }
                                }
                            },
                            onOpenFullRechargeWeb = {
                                val lineNum = target.lineNumber
                                rechargeTarget = null
                                rechargeTargetMinAmount = null
                                scope.launch {
                                    quickWebViewUrl = apiClient.resolveSsoUrl(
                                        lineNum,
                                        "/inicio/fe/recharge-amounts-view?skipLineSelectionPage=true&sessionOrigin=mimoPdc"
                                    )
                                    showQuickWebView = true
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
