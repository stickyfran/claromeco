package com.miclaro.manager.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AddCard
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.ConsumptionType
import com.miclaro.manager.data.LineAlert
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private data class AppPalette(
    val bg: Color,
    val cardBg: Color,
    val boxBg: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val claroRed: Color,
    val cyan: Color,
    val emerald: Color,
    val amber: Color,
    val alertBg: Color,
    val alertText: Color
)

@Composable
private fun rememberAppPalette(isDark: Boolean): AppPalette {
    return if (isDark) {
        AppPalette(
            bg = Color(0xFF0F1115),
            cardBg = Color(0xFF1A1D24),
            boxBg = Color(0xFF222630),
            border = Color(0xFF2D3240),
            textPrimary = Color(0xFFF3F4F6),
            textSecondary = Color(0xFF9CA3AF),
            claroRed = Color(0xFFFF3B30),
            cyan = Color(0xFF38BDF8),
            emerald = Color(0xFF34D399),
            amber = Color(0xFFFBBF24),
            alertBg = Color(0xFF2D1E12),
            alertText = Color(0xFFFCD34D)
        )
    } else {
        AppPalette(
            bg = Color(0xFFF5F6F8),
            cardBg = Color(0xFFFFFFFF),
            boxBg = Color(0xFFF8F9FB),
            border = Color(0xFFE5E7EB),
            textPrimary = Color(0xFF111827),
            textSecondary = Color(0xFF6B7280),
            claroRed = Color(0xFFDA291C),
            cyan = Color(0xFF0284C7),
            emerald = Color(0xFF059669),
            amber = Color(0xFFD97706),
            alertBg = Color(0xFFFFF3E0),
            alertText = Color(0xFFE65100)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    lines: List<ClaroLine>,
    isRefreshing: Boolean,
    needsRelogin: Boolean,
    autoReloginAttempt: Int,
    isDarkMode: Boolean,
    lineOrder: List<String>,
    primaryPhoneLine: String?,
    currentVersion: String,
    updateStatus: String?,
    isCheckingUpdate: Boolean,
    errorMessage: String?,
    diagnosticText: String,
    onToggleDarkMode: () -> Unit,
    onMoveLine: (String, Int) -> Unit,
    onTogglePrimaryLine: (String) -> Unit,
    onRefresh: () -> Unit,
    onCheckUpdate: () -> Unit,
    onReloginClick: () -> Unit,
    onRechargeClick: (ClaroLine) -> Unit,
    onBuyPacksClick: (ClaroLine) -> Unit,
    onOpenQuickWebView: () -> Unit,
    onLogout: () -> Unit
) {
    val palette = rememberAppPalette(isDarkMode)
    var showDiagnostic by remember { mutableStateOf(false) }
    var alarmTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    val sortedLines = remember(lines, lineOrder) {
        if (lineOrder.isEmpty()) {
            lines
        } else {
            val rank = lineOrder.withIndex().associate { it.value to it.index }
            lines.sortedBy { rank[it.lineNumber] ?: Int.MAX_VALUE }
        }
    }

    Scaffold(
        containerColor = palette.bg
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg)
                .padding(padding)
        ) {
            if (sortedLines.isEmpty() && isRefreshing) {
                LoadingSkeletonCards(palette = palette)
            } else if (sortedLines.isEmpty() && !isRefreshing) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        if (needsRelogin) {
                            Text(
                                text = "Tu sesión de Mi Claro venció.",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = onReloginClick,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.claroRed)
                            ) {
                                Text("Renovar sesión", color = Color.White)
                            }
                        } else {
                            Text(
                                text = errorMessage ?: "No se encontraron líneas todavía.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.textPrimary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onRefresh,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.claroRed)
                            ) {
                                Text("Reintentar", color = Color.White)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenQuickWebView) {
                            Text("Abrir Mi Claro Web", color = palette.textPrimary)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = { showDiagnostic = true }) {
                            Text("Ver diagnóstico", color = palette.textSecondary)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (autoReloginAttempt > 0) {
                        item {
                            AutoReloginBanner(palette = palette, attempt = autoReloginAttempt)
                        }
                    } else if (needsRelogin) {
                        item {
                            ReloginBanner(palette = palette, onReloginClick = onReloginClick)
                        }
                    }

                    if (errorMessage != null) {
                        item {
                            Text(
                                text = errorMessage,
                                color = palette.claroRed,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    itemsIndexed(sortedLines, key = { _, it -> it.lineNumber }) { index, line ->
                        LineCard(
                            line = line,
                            palette = palette,
                            isPrimaryPhone = line.lineNumber == primaryPhoneLine,
                            canMoveUp = index > 0,
                            canMoveDown = index < sortedLines.lastIndex,
                            onTogglePrimary = { onTogglePrimaryLine(line.lineNumber) },
                            onMoveUp = { onMoveLine(line.lineNumber, -1) },
                            onMoveDown = { onMoveLine(line.lineNumber, 1) },
                            onSetAlarm = { title, exp -> alarmTarget = title to exp },
                            onBuyPacks = { onBuyPacksClick(line) },
                            onRecharge = { onRechargeClick(line) }
                        )
                    }

                    item {
                        BottomHeaderActionsCard(
                            lineCount = lines.size,
                            isDarkMode = isDarkMode,
                            palette = palette,
                            currentVersion = currentVersion,
                            updateStatus = updateStatus,
                            isCheckingUpdate = isCheckingUpdate,
                            onToggleDarkMode = onToggleDarkMode,
                            onOpenDiagnostic = { showDiagnostic = true },
                            onOpenQuickWebView = onOpenQuickWebView,
                            onRefresh = onRefresh,
                            onCheckUpdate = onCheckUpdate,
                            onLogout = onLogout
                        )
                    }
                }
            }
        }
    }

    alarmTarget?.let { (title, exp) ->
        AlertDialog(
            onDismissRequest = { alarmTarget = null },
            title = { Text("Crear recordatorio") },
            text = { Text("$title\nVence: $exp") },
            dismissButton = {
                TextButton(onClick = {
                    AlarmHelper.openClockAlarm(context, title, exp)
                    alarmTarget = null
                }) {
                    Text("Alarma en Reloj")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        AlarmHelper.openCalendarReminder(context, title, exp)
                        alarmTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.claroRed)
                ) {
                    Text("Agendar en Calendario", color = Color.White)
                }
            }
        )
    }

    if (showDiagnostic) {
        AlertDialog(
            onDismissRequest = { showDiagnostic = false },
            title = { Text("Diagnóstico de sesión") },
            text = {
                Text(
                    text = diagnosticText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            dismissButton = {
                TextButton(onClick = {
                    clipboardManager.setText(AnnotatedString(diagnosticText))
                }) {
                    Text("Copiar todo")
                }
            },
            confirmButton = {
                TextButton(onClick = { showDiagnostic = false }) {
                    Text("Cerrar")
                }
            }
        )
    }
}

@Composable
private fun LoadingSkeletonCards(palette: AppPalette) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(3) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = palette.cardBg),
                border = BorderStroke(1.dp, palette.border)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(palette.boxBg)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .width(120.dp)
                                    .height(16.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.boxBg)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(160.dp)
                                    .height(12.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.boxBg)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        color = palette.claroRed,
                        trackColor = palette.boxBg
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(84.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.boxBg)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(84.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.boxBg)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomHeaderActionsCard(
    lineCount: Int,
    isDarkMode: Boolean,
    palette: AppPalette,
    currentVersion: String,
    updateStatus: String?,
    isCheckingUpdate: Boolean,
    onToggleDarkMode: () -> Unit,
    onOpenDiagnostic: () -> Unit,
    onOpenQuickWebView: () -> Unit,
    onRefresh: () -> Unit,
    onCheckUpdate: () -> Unit,
    onLogout: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardBg),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Mi Claro ($lineCount líneas) • v$currentVersion",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleDarkMode) {
                    Icon(
                        if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Cambiar tema",
                        tint = palette.textPrimary
                    )
                }
                IconButton(onClick = onOpenDiagnostic) {
                    Icon(
                        Icons.Default.BugReport,
                        contentDescription = "Ver diagnóstico",
                        tint = palette.textPrimary
                    )
                }
                IconButton(onClick = onOpenQuickWebView) {
                    Icon(
                        Icons.Default.Language,
                        contentDescription = "Abrir web Mi Claro",
                        tint = palette.textPrimary
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Actualizar",
                        tint = palette.textPrimary
                    )
                }
                IconButton(onClick = onLogout) {
                    Icon(
                        Icons.Default.Logout,
                        contentDescription = "Cerrar sesión",
                        tint = palette.claroRed
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onCheckUpdate,
                enabled = !isCheckingUpdate,
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = palette.cyan,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isCheckingUpdate) (updateStatus ?: "Buscando actualización...") else "Buscar actualización (GitHub)",
                    color = palette.textPrimary
                )
            }
            if (!isCheckingUpdate && !updateStatus.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = updateStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun AutoReloginBanner(palette: AppPalette, attempt: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardBg),
        border = BorderStroke(1.dp, palette.cyan.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Refrescando sesión automáticamente (intento $attempt/2)...",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.cyan
            )
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = palette.cyan,
                trackColor = palette.border
            )
        }
    }
}

@Composable
private fun ReloginBanner(palette: AppPalette, onReloginClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.alertBg),
        border = BorderStroke(1.dp, palette.claroRed.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Sesión expirada",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.claroRed
                )
                Text(
                    text = "Mostrando últimos datos guardados.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
            Button(
                onClick = onReloginClick,
                colors = ButtonDefaults.buttonColors(containerColor = palette.claroRed)
            ) {
                Text("Renovar", color = Color.White)
            }
        }
    }
}

@Composable
private fun LineCard(
    line: ClaroLine,
    palette: AppPalette,
    isPrimaryPhone: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onTogglePrimary: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onSetAlarm: (String, String) -> Unit,
    onBuyPacks: () -> Unit,
    onRecharge: () -> Unit
) {
    val initial = line.alias.trim().firstOrNull()?.uppercase() ?: "L"

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = palette.cardBg),
        border = BorderStroke(
            width = if (isPrimaryPhone) 1.5.dp else 1.dp,
            color = if (isPrimaryPhone) palette.cyan.copy(alpha = 0.7f) else palette.border
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(palette.claroRed.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.claroRed
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = line.alias,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            if (isPrimaryPhone) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    color = palette.cyan.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "ESTE TEL.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.cyan,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = "${line.lineNumber} • ${line.planName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onTogglePrimary, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.PhoneAndroid,
                            contentDescription = "Marcar como línea principal de este teléfono",
                            tint = if (isPrimaryPhone) palette.cyan else palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (canMoveUp) {
                        IconButton(onClick = onMoveUp, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.KeyboardArrowUp,
                                contentDescription = "Subir línea",
                                tint = palette.textSecondary
                            )
                        }
                    }
                    if (canMoveDown) {
                        IconButton(onClick = onMoveDown, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = "Bajar línea",
                                tint = palette.textSecondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Surface(
                        color = palette.emerald.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = line.balance,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = palette.emerald,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            FourSummaryBoxes(
                line = line,
                palette = palette,
                onSetAlarm = onSetAlarm
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Act. ${line.lastUpdated}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onBuyPacks,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            Icons.Default.ShoppingBag,
                            contentDescription = null,
                            tint = palette.textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (line.availablePacks.isNotEmpty()) "Packs (${line.availablePacks.size})" else "Packs",
                            color = palette.textPrimary
                        )
                    }
                    Button(
                        onClick = onRecharge,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.claroRed),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            Icons.Default.AddCard,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Recargar", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun FourSummaryBoxes(
    line: ClaroLine,
    palette: AppPalette,
    onSetAlarm: (String, String) -> Unit
) {
    val totalData = line.consumptions.firstOrNull { it.label == "Datos acumulados" }?.remainingText
        ?: line.consumptions.firstOrNull { it.type == ConsumptionType.DATA }?.remainingText
        ?: "0 MB"
    val dataConsumption = line.consumptions.firstOrNull {
        it.type == ConsumptionType.DATA && it.label != "Datos acumulados"
    }
    val dataPacks = line.activePacks.filter { pack ->
        !pack.name.contains("Llamadas", true) &&
            !pack.name.contains("Voz", true) &&
            !pack.name.contains("SMS", true) &&
            !pack.name.contains("WhatsApp", true)
    }
    val dataExp = dataPacks.mapNotNull { it.expiresAt.takeIf { d -> d.isNotBlank() } }.firstOrNull().orEmpty()

    val voicePack = line.activePacks.firstOrNull {
        it.name.contains("Llamadas", true) || it.name.contains("Voz", true) || it.name.contains("VOICE", true)
    }
    val smsPack = line.activePacks.firstOrNull {
        it.name.contains("SMS", true)
    }
    val waPack = line.activePacks.firstOrNull {
        it.name.contains("WhatsApp", true)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummaryBox(
                modifier = Modifier.weight(1f),
                palette = palette,
                icon = Icons.Default.DataUsage,
                accentColor = palette.cyan,
                title = "Megas disponibles",
                value = totalData,
                progress = dataConsumption?.progress,
                details = dataPacks.map { p ->
                    val tag = if (p.isInactive) " (Inact.)" else ""
                    "• ${p.remaining} ${p.name}$tag"
                },
                expiration = dataExp,
                onAlarmClick = {
                    if (dataExp.isNotBlank()) onSetAlarm("Datos ${line.alias}", dataExp)
                }
            )
            SummaryBox(
                modifier = Modifier.weight(1f),
                palette = palette,
                icon = Icons.Default.Call,
                accentColor = palette.emerald,
                title = "Minutos llamada",
                value = voicePack?.remaining ?: "Sin pack",
                progress = null,
                details = if (voicePack != null) listOf("• ${voicePack.name}") else emptyList(),
                expiration = voicePack?.expiresAt.orEmpty(),
                onAlarmClick = {
                    val exp = voicePack?.expiresAt.orEmpty()
                    if (exp.isNotBlank()) onSetAlarm("Minutos ${line.alias}", exp)
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummaryBox(
                modifier = Modifier.weight(1f),
                palette = palette,
                icon = Icons.Default.Sms,
                accentColor = palette.amber,
                title = "SMS",
                value = smsPack?.remaining ?: "Sin pack",
                progress = null,
                details = if (smsPack != null) listOf("• ${smsPack.name}") else emptyList(),
                expiration = smsPack?.expiresAt.orEmpty(),
                onAlarmClick = {
                    val exp = smsPack?.expiresAt.orEmpty()
                    if (exp.isNotBlank()) onSetAlarm("SMS ${line.alias}", exp)
                }
            )
            val saldoExp = line.balanceExpiration.ifBlank { waPack?.expiresAt.orEmpty() }
            SummaryBox(
                modifier = Modifier.weight(1f),
                palette = palette,
                icon = Icons.Default.AccountBalanceWallet,
                accentColor = palette.emerald,
                title = "Saldo / Beneficios",
                value = line.balance,
                progress = null,
                details = if (waPack != null) listOf("• WhatsApp Gratis (${waPack.expiresAt})") else emptyList(),
                expiration = saldoExp,
                onAlarmClick = {
                    if (saldoExp.isNotBlank()) onSetAlarm("Saldo/WhatsApp ${line.alias}", saldoExp)
                }
            )
        }
    }
}

@Composable
private fun SummaryBox(
    modifier: Modifier = Modifier,
    palette: AppPalette,
    icon: ImageVector,
    accentColor: Color,
    title: String,
    value: String,
    progress: Float?,
    details: List<String>,
    expiration: String,
    onAlarmClick: () -> Unit
) {
    Surface(
        modifier = modifier,
        color = palette.boxBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )
            if (progress != null) {
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = accentColor,
                    trackColor = palette.border
                )
            }
            if (details.isNotEmpty()) {
                Spacer(modifier = Modifier.height(5.dp))
                details.take(3).forEach { d ->
                    Text(
                        text = d,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
            if (expiration.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = palette.claroRed.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable { onAlarmClick() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            Icons.Default.Alarm,
                            contentDescription = "Alarma",
                            tint = palette.claroRed,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "Vence $expiration",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.claroRed
                        )
                    }
                }
            }
        }
    }
}

private fun evaluateLineAlerts(line: ClaroLine): List<LineAlert> {
    val alerts = mutableListOf<LineAlert>()

    line.consumptions.forEach { item ->
        if (item.type == ConsumptionType.DATA && item.progress <= 0.20f) {
            alerts.add(
                LineAlert(
                    lineNumber = line.lineNumber,
                    alias = line.alias,
                    message = "Low megas: quedan ${item.remainingText} de ${item.totalText}",
                    isCritical = item.progress <= 0.10f
                )
            )
        } else if (item.progress <= 0.15f) {
            alerts.add(
                LineAlert(
                    lineNumber = line.lineNumber,
                    alias = line.alias,
                    message = "${item.label} bajo (${item.remainingText} disponibles)",
                    isCritical = item.progress <= 0.05f
                )
            )
        }
    }

    line.activePacks.forEach { pack ->
        if (isExpiringSoon(pack.expiresAt)) {
            alerts.add(
                LineAlert(
                    lineNumber = line.lineNumber,
                    alias = line.alias,
                    message = "Pack '${pack.name}' por vencer (${pack.expiresAt})",
                    isCritical = true
                )
            )
        } else if (pack.progress <= 0.15f && !pack.isInactive) {
            alerts.add(
                LineAlert(
                    lineNumber = line.lineNumber,
                    alias = line.alias,
                    message = "Pack '${pack.name}' casi agotado (${pack.remaining})",
                    isCritical = false
                )
            )
        }
    }

    return alerts
}

private fun isExpiringSoon(expiresAt: String): Boolean {
    if (expiresAt.isBlank()) return false
    val lower = expiresAt.lowercase()
    if (lower.contains("hoy") || lower.contains("mañana") || lower.contains("hs") || lower.contains("hora")) {
        return true
    }
    val date = AlarmHelper.parseExpirationDate(expiresAt) ?: return false
    val days = ChronoUnit.DAYS.between(LocalDate.now(), date)
    return days in 0..2
}
