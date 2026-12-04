package com.miclaro.manager.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCard
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ActivePack
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.ConsumptionItem
import com.miclaro.manager.data.ConsumptionType
import com.miclaro.manager.data.LineAlert
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    lines: List<ClaroLine>,
    isRefreshing: Boolean,
    needsRelogin: Boolean,
    errorMessage: String?,
    diagnosticText: String,
    onRefresh: () -> Unit,
    onReloginClick: () -> Unit,
    onRechargeClick: (ClaroLine) -> Unit,
    onBuyPacksClick: (ClaroLine) -> Unit,
    onOpenQuickWebView: () -> Unit,
    onLogout: () -> Unit
) {
    var showDiagnostic by remember { mutableStateOf(false) }
    var alarmTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // (title, expiration)
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mi Claro (${lines.size} líneas)") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFFDA291C),
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = { showDiagnostic = true }) {
                        Icon(Icons.Default.BugReport, contentDescription = "Ver diagnóstico")
                    }
                    IconButton(onClick = onOpenQuickWebView) {
                        Icon(Icons.Default.Language, contentDescription = "Abrir web Mi Claro")
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualizar")
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Default.Logout, contentDescription = "Cerrar sesión")
                    }
                }
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (lines.isEmpty() && !isRefreshing) {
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
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = onReloginClick,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C))
                            ) {
                                Text("Renovar sesión")
                            }
                        } else {
                            Text(
                                text = errorMessage ?: "No se encontraron líneas todavía.",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onRefresh,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C))
                            ) {
                                Text("Reintentar")
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenQuickWebView) {
                            Text("Abrir Mi Claro Web")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = { showDiagnostic = true }) {
                            Text("Ver diagnóstico")
                        }
                    }
                }
            } else {
                val allAlerts = remember(lines) { lines.flatMap { evaluateLineAlerts(it) } }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (needsRelogin) {
                        item {
                            ReloginBanner(onReloginClick = onReloginClick)
                        }
                    }

                    if (allAlerts.isNotEmpty()) {
                        item {
                            SmartAlertsBanner(alerts = allAlerts)
                        }
                    }

                    if (errorMessage != null) {
                        item {
                            Text(
                                text = errorMessage,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    items(lines, key = { it.lineNumber }) { line ->
                        LineCard(
                            line = line,
                            alerts = evaluateLineAlerts(line),
                            onSetAlarm = { title, exp -> alarmTarget = title to exp },
                            onBuyPacks = { onBuyPacksClick(line) },
                            onRecharge = { onRechargeClick(line) }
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C))
                ) {
                    Text("Agendar en Calendario")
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
private fun ReloginBanner(onReloginClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))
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
                    color = Color(0xFFB71C1C)
                )
                Text(
                    text = "Mostrando últimos datos guardados. Tocá para renovar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF4E342E)
                )
            }
            Button(
                onClick = onReloginClick,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C))
            ) {
                Text("Renovar")
            }
        }
    }
}

@Composable
private fun SmartAlertsBanner(alerts: List<LineAlert>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFE65100)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Recordatorios (${alerts.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFE65100)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            alerts.forEach { alert ->
                Text(
                    text = "• ${alert.alias} (${alert.lineNumber}): ${alert.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF4E342E)
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun LineCard(
    line: ClaroLine,
    alerts: List<LineAlert>,
    onSetAlarm: (String, String) -> Unit,
    onBuyPacks: () -> Unit,
    onRecharge: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        Icons.Default.SimCard,
                        contentDescription = null,
                        tint = Color(0xFFDA291C)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = line.alias,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = buildString {
                                append(line.lineNumber)
                                if (line.planName.isNotBlank()) append(" • ${line.planName}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (line.balanceExpiration.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable {
                                    onSetAlarm("Saldo ${line.alias}", line.balanceExpiration)
                                }
                            ) {
                                Icon(
                                    Icons.Default.Alarm,
                                    contentDescription = "Crear alarma",
                                    tint = Color(0xFFDA291C),
                                    modifier = Modifier.height(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Saldo vence ${line.balanceExpiration}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFDA291C)
                                )
                            }
                        }
                    }
                }
                AssistChip(
                    onClick = {},
                    label = { Text(line.balance, fontWeight = FontWeight.Bold) }
                )
            }

            if (alerts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = Color(0xFFFFEBEE),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        alerts.forEach { alert ->
                            Text(
                                text = "⚠ ${alert.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB71C1C),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (line.consumptions.isNotEmpty() || line.activePacks.isNotEmpty() || line.balance.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                FourSummaryBoxes(
                    line = line,
                    onSetAlarm = onSetAlarm
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Actualizado: ${line.lastUpdated}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onBuyPacks) {
                        Icon(Icons.Default.ShoppingBag, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (line.availablePacks.isNotEmpty()) "Packs (${line.availablePacks.size})" else "Packs")
                    }
                    Button(
                        onClick = onRecharge,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C))
                    ) {
                        Icon(Icons.Default.AddCard, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Recargar")
                    }
                }
            }
        }
    }
}

@Composable
private fun FourSummaryBoxes(
    line: ClaroLine,
    onSetAlarm: (String, String) -> Unit
) {
    val totalData = line.consumptions.firstOrNull { it.label == "Datos acumulados" }?.remainingText
        ?: line.consumptions.firstOrNull { it.type == ConsumptionType.DATA }?.remainingText
        ?: "0 MB"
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
            // Recuadro 1: Megas totales disponibles + desglose
            SummaryBox(
                modifier = Modifier.weight(1f),
                title = "Megas disponibles",
                value = totalData,
                details = dataPacks.map { p ->
                    val tag = if (p.isInactive) " (Inact.)" else ""
                    "• ${p.remaining} ${p.name}$tag"
                },
                expiration = dataExp,
                onAlarmClick = {
                    if (dataExp.isNotBlank()) onSetAlarm("Datos ${line.alias}", dataExp)
                }
            )
            // Recuadro 2: Minutos llamada
            SummaryBox(
                modifier = Modifier.weight(1f),
                title = "Minutos llamada",
                value = voicePack?.remaining ?: "Sin pack",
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
            // Recuadro 3: SMS
            SummaryBox(
                modifier = Modifier.weight(1f),
                title = "SMS",
                value = smsPack?.remaining ?: "Sin pack",
                details = if (smsPack != null) listOf("• ${smsPack.name}") else emptyList(),
                expiration = smsPack?.expiresAt.orEmpty(),
                onAlarmClick = {
                    val exp = smsPack?.expiresAt.orEmpty()
                    if (exp.isNotBlank()) onSetAlarm("SMS ${line.alias}", exp)
                }
            )
            // Recuadro 4: Saldo / Beneficios
            val saldoExp = line.balanceExpiration.ifBlank { waPack?.expiresAt.orEmpty() }
            SummaryBox(
                modifier = Modifier.weight(1f),
                title = "Saldo / Beneficios",
                value = line.balance,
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
    title: String,
    value: String,
    details: List<String>,
    expiration: String,
    onAlarmClick: () -> Unit
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFDA291C)
            )
            if (details.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                details.take(3).forEach { d ->
                    Text(
                        text = d,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (expiration.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onAlarmClick() }
                ) {
                    Icon(
                        Icons.Default.Alarm,
                        contentDescription = "Alarma",
                        tint = Color(0xFFDA291C),
                        modifier = Modifier.height(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Vence $expiration",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFDA291C)
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsumptionRow(item: ConsumptionItem) {
    val barColor = when {
        item.progress < 0.2f -> Color(0xFFD32F2F)
        item.type == ConsumptionType.DATA -> Color(0xFFDA291C)
        item.type == ConsumptionType.MINUTES -> Color(0xFF1976D2)
        else -> Color(0xFF388E3C)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(item.label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = if (item.totalText == item.remainingText) item.remainingText else "${item.remainingText} / ${item.totalText}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { item.progress },
            modifier = Modifier.fillMaxWidth(),
            color = barColor
        )
    }
}

@Composable
private fun PackRow(pack: ActivePack, onSetAlarm: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (pack.isInactive) "${pack.name} (Inactivo)" else pack.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (pack.expiresAt.isNotBlank()) Modifier.clickable { onSetAlarm() } else Modifier
            ) {
                Text(
                    text = buildString {
                        append(pack.remaining)
                        if (pack.expiresAt.isNotBlank()) append(" • Vence ${pack.expiresAt}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pack.expiresAt.isNotBlank()) Color(0xFFDA291C) else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (pack.expiresAt.isNotBlank()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        Icons.Default.Alarm,
                        contentDescription = "Poner alarma",
                        tint = Color(0xFFDA291C),
                        modifier = Modifier.height(14.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { pack.progress },
            modifier = Modifier.fillMaxWidth(),
            color = if (pack.isInactive) Color.Gray else Color(0xFFDA291C)
        )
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
