package com.miclaro.manager.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCard
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ActivePack
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.ConsumptionItem
import com.miclaro.manager.data.ConsumptionType
import com.miclaro.manager.data.LineAlert
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    lines: List<ClaroLine>,
    isRefreshing: Boolean,
    errorMessage: String?,
    diagnosticText: String,
    onRefresh: () -> Unit,
    onRechargeClick: (ClaroLine) -> Unit,
    onBuyPacksClick: (ClaroLine) -> Unit,
    onBuyRecommendedPackClick: (String) -> Unit,
    onOpenQuickWebView: () -> Unit,
    onLogout: () -> Unit
) {
    var showDiagnostic by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenQuickWebView) {
                            Text("Abrir Mi Claro Web (capturar datos)")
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
                            onRefresh = onRefresh,
                            onBuyPacks = { onBuyPacksClick(line) },
                            onBuyRecommendedPack = onBuyRecommendedPackClick,
                            onRecharge = { onRechargeClick(line) }
                        )
                    }
                }
            }
        }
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
    onRefresh: () -> Unit,
    onBuyPacks: () -> Unit,
    onBuyRecommendedPack: (String) -> Unit,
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
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                                if (line.balanceExpiration.isNotBlank()) append(" • Saldo vence ${line.balanceExpiration}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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

            if (line.consumptions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Consumos",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                line.consumptions.forEach { item ->
                    ConsumptionRow(item)
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            if (line.activePacks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Packs y beneficios",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                line.activePacks.forEach { pack ->
                    PackRow(pack)
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            if (line.recommendedPacks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Packs recomendados para comprar",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                line.recommendedPacks.take(3).forEach { rec ->
                    OutlinedButton(
                        onClick = { onBuyRecommendedPack(rec.packId) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = buildString {
                                append("${rec.description} • ${rec.priceText}")
                                if (!rec.cashbackText.isNullOrBlank()) append(" (${rec.cashbackText})")
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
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
                        Text("Packs")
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
                text = "${item.remainingText} / ${item.totalText}",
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
private fun PackRow(pack: ActivePack) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (pack.isInactive) "${pack.name} (Inactivo)" else pack.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = buildString {
                    append(pack.remaining)
                    if (pack.expiresAt.isNotBlank()) append(" • Vence ${pack.expiresAt}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
        } else if (pack.progress <= 0.15f) {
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
    val datePart = expiresAt.trim().substringBefore(" ").take(10)
    val formatters = listOf(
        DateTimeFormatter.ofPattern("dd/MM/yy"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd")
    )
    for (fmt in formatters) {
        try {
            val date = LocalDate.parse(datePart, fmt)
            val days = ChronoUnit.DAYS.between(LocalDate.now(), date)
            if (days in 0..2) return true
        } catch (_: Exception) {
        }
    }
    return false
}
