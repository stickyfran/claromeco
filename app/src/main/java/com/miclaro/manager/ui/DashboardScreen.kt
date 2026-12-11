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
import androidx.compose.material.icons.filled.Chat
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.ConsumptionType

private data class AppPalette(
    val bg: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val primaryBtnBg: Color,
    val primaryBtnText: Color,
    val statusGood: Color
)

@Composable
private fun rememberAppPalette(isDark: Boolean): AppPalette {
    return if (isDark) {
        AppPalette(
            bg = Color(0xFF111215),
            surface = Color(0xFF181A1F),
            surfaceRaised = Color(0xFF1F2228),
            hairline = Color(0xFFFFFFFF).copy(alpha = 0.08f),
            textPrimary = Color(0xFFECEEF2),
            textSecondary = Color(0xFFA0A5B1),
            textMuted = Color(0xFF6B707C),
            accent = Color(0xFFDA291C),
            primaryBtnBg = Color(0xFFECEEF2),
            primaryBtnText = Color(0xFF111215),
            statusGood = Color(0xFF4ADE80)
        )
    } else {
        AppPalette(
            bg = Color(0xFFF6F6F7),
            surface = Color(0xFFFFFFFF),
            surfaceRaised = Color(0xFFF1F2F4),
            hairline = Color(0xFF111215).copy(alpha = 0.08f),
            textPrimary = Color(0xFF111215),
            textSecondary = Color(0xFF525660),
            textMuted = Color(0xFF838894),
            accent = Color(0xFFDA291C),
            primaryBtnBg = Color(0xFF111215),
            primaryBtnText = Color(0xFFFFFFFF),
            statusGood = Color(0xFF16A34A)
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
    onOpenChatClick: (ClaroLine) -> Unit,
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
                                text = "Sesión de Mi Claro vencida",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onReloginClick,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryBtnBg)
                            ) {
                                Text("Renovar sesión", color = palette.primaryBtnText)
                            }
                        } else {
                            Text(
                                text = errorMessage ?: "No se encontraron líneas",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.textPrimary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onRefresh,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryBtnBg)
                            ) {
                                Text("Reintentar", color = palette.primaryBtnText)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onOpenQuickWebView) {
                            Text("Abrir Mi Claro Web", color = palette.textSecondary)
                        }
                        TextButton(onClick = { showDiagnostic = true }) {
                            Text("Ver diagnóstico", color = palette.textMuted)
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
                                color = palette.accent,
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
                            onOpenChat = { onOpenChatClick(line) },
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
            title = { Text("Crear recordatorio", fontWeight = FontWeight.Medium) },
            text = { Text("$title\nVence $exp") },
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
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryBtnBg)
                ) {
                    Text("Agendar en Calendario", color = palette.primaryBtnText)
                }
            }
        )
    }

    if (showDiagnostic) {
        AlertDialog(
            onDismissRequest = { showDiagnostic = false },
            title = { Text("Diagnóstico de sesión", fontWeight = FontWeight.Medium) },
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
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = palette.surface),
                border = BorderStroke(1.dp, palette.hairline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.surfaceRaised)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .width(112.dp)
                                    .height(16.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.surfaceRaised)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .width(156.dp)
                                    .height(12.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.surfaceRaised)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(84.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.surfaceRaised)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(84.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.surfaceRaised)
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
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.hairline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Mi Claro ($lineCount líneas) · v$currentVersion",
                style = MaterialTheme.typography.bodyMedium.merge(
                    TextStyle(fontFeatureSettings = "tnum")
                ),
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onToggleDarkMode) {
                    Icon(
                        if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Cambiar tema",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onOpenDiagnostic) {
                    Icon(
                        Icons.Default.BugReport,
                        contentDescription = "Ver diagnóstico",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onOpenQuickWebView) {
                    Icon(
                        Icons.Default.Language,
                        contentDescription = "Abrir web Mi Claro",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Actualizar",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onLogout) {
                    Icon(
                        Icons.Default.Logout,
                        contentDescription = "Cerrar sesión",
                        tint = palette.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onCheckUpdate,
                enabled = !isCheckingUpdate,
                border = BorderStroke(1.dp, palette.hairline),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isCheckingUpdate) (updateStatus ?: "Buscando actualización") else "Buscar actualización",
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Medium
                )
            }
            if (!isCheckingUpdate && !updateStatus.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = updateStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted
                )
            }
        }
    }
}

@Composable
private fun AutoReloginBanner(palette: AppPalette, attempt: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.hairline)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Refrescando sesión automáticamente (intento $attempt/2)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)),
                color = palette.accent,
                trackColor = palette.surfaceRaised
            )
        }
    }
}

@Composable
private fun ReloginBanner(palette: AppPalette, onReloginClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Sesión expirada",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
                Text(
                    text = "Mostrando últimos datos guardados",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
            Button(
                onClick = onReloginClick,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryBtnBg)
            ) {
                Text("Renovar", color = palette.primaryBtnText)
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
    onOpenChat: () -> Unit,
    onRecharge: () -> Unit
) {
    val initial = line.alias.trim().firstOrNull()?.uppercase() ?: "L"

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.hairline)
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
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceRaised),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = line.alias,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                color = palette.textPrimary
                            )
                            if (isPrimaryPhone) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(palette.statusGood)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Este teléfono",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                        Text(
                            text = "${line.lineNumber} · ${line.planName}",
                            style = MaterialTheme.typography.bodySmall.merge(
                                TextStyle(fontFeatureSettings = "tnum")
                            ),
                            color = palette.textMuted
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenChat, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Chat,
                            contentDescription = "Chat atención al cliente",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = onTogglePrimary, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.PhoneAndroid,
                            contentDescription = "Marcar como línea principal",
                            tint = if (isPrimaryPhone) palette.textPrimary else palette.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (canMoveUp) {
                        IconButton(onClick = onMoveUp, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.KeyboardArrowUp,
                                contentDescription = "Subir línea",
                                tint = palette.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (canMoveDown) {
                        IconButton(onClick = onMoveDown, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = "Bajar línea",
                                tint = palette.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            FourSummaryBoxes(
                line = line,
                palette = palette,
                onSetAlarm = onSetAlarm
            )

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Act. ${line.lastUpdated}",
                    style = MaterialTheme.typography.labelSmall.merge(
                        TextStyle(fontFeatureSettings = "tnum")
                    ),
                    color = palette.textMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onBuyPacks,
                        border = BorderStroke(1.dp, palette.hairline),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            Icons.Default.ShoppingBag,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (line.availablePacks.isNotEmpty()) "Packs (${line.availablePacks.size})" else "Packs",
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Button(
                        onClick = onRecharge,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            Icons.Default.AddCard,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Recargar", color = Color.White, fontWeight = FontWeight.Medium)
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
                title = "Megas disponibles",
                value = totalData,
                progress = dataConsumption?.progress,
                details = dataPacks.map { p ->
                    val tag = if (p.isInactive) " (Inact.)" else ""
                    "${p.remaining} · ${p.name}$tag"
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
                title = "Minutos llamada",
                value = voicePack?.remaining ?: "Sin pack",
                progress = null,
                details = if (voicePack != null) listOf(voicePack.name) else emptyList(),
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
                title = "SMS",
                value = smsPack?.remaining ?: "Sin pack",
                progress = null,
                details = if (smsPack != null) listOf(smsPack.name) else emptyList(),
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
                title = "Saldo y beneficios",
                value = line.balance,
                progress = null,
                details = if (waPack != null) listOf("WhatsApp Gratis (${waPack.expiresAt})") else emptyList(),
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
    title: String,
    value: String,
    progress: Float?,
    details: List<String>,
    expiration: String,
    onAlarmClick: () -> Unit
) {
    Surface(
        modifier = modifier,
        color = palette.surfaceRaised,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, palette.hairline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.merge(
                    TextStyle(fontFeatureSettings = "tnum")
                ),
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            if (progress != null) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = palette.accent,
                    trackColor = palette.hairline
                )
            }
            if (details.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                details.take(3).forEach { d ->
                    Text(
                        text = d,
                        style = MaterialTheme.typography.labelSmall.merge(
                            TextStyle(fontFeatureSettings = "tnum")
                        ),
                        color = palette.textSecondary
                    )
                }
            }
            if (expiration.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onAlarmClick() }
                ) {
                    Icon(
                        Icons.Default.Alarm,
                        contentDescription = "Alarma",
                        tint = palette.textMuted,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Vence $expiration",
                        style = MaterialTheme.typography.labelSmall.merge(
                            TextStyle(fontFeatureSettings = "tnum")
                        ),
                        color = palette.textMuted
                    )
                }
            }
        }
    }
}
