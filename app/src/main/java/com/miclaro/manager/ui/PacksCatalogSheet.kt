package com.miclaro.manager.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.AvailablePack
import com.miclaro.manager.data.ClaroLine

private enum class PackDurationFilter(val label: String) {
    MONTH("Mes"),
    WEEK("Semana"),
    THREE_DAYS("3 días"),
    ONE_DAY("1 día"),
    ALL("Todos")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PacksCatalogSheet(
    line: ClaroLine,
    onDismiss: () -> Unit,
    onBuyPack: (AvailablePack) -> Unit,
    onOpenFullWebCatalog: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf(PackDurationFilter.ALL) }

    val countsByFilter = remember(line.availablePacks) {
        PackDurationFilter.entries.associateWith { filter ->
            line.availablePacks.count { pack -> matchesDurationFilter(pack, filter) }
        }
    }

    val filteredAndSortedPacks = remember(line.availablePacks, selectedFilter) {
        line.availablePacks
            .filter { pack -> matchesDurationFilter(pack, selectedFilter) }
            .sortedBy { packRelevanceScore(it) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Packs disponibles hoy • ${line.alias}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Saldo disponible: ${line.balance} • ${line.availablePacks.size} packs",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (line.availablePacks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PackDurationFilter.entries.forEach { filter ->
                        val count = countsByFilter[filter] ?: 0
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text("${filter.label} ($count)") }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (line.availablePacks.isEmpty()) {
                Text(
                    text = "No se pudo cargar el catálogo offline. Abrí el catálogo web para ver todos los packs.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onOpenFullWebCatalog,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Abrir Packs Ya Web")
                }
            } else if (filteredAndSortedPacks.isEmpty()) {
                Text(
                    text = "No hay packs en la categoría '${selectedFilter.label}'. Probá con 'Todos'.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.height(400.dp)
                ) {
                    items(filteredAndSortedPacks, key = { it.packId }) { pack ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = buildString {
                                            if (pack.isEpic) append("ÉPICO • ")
                                            append(pack.description)
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val subTags = buildList {
                                        if (pack.hasRoaming) add("Roaming incluido")
                                        if (!pack.extraDetails.isNullOrBlank()) add(pack.extraDetails)
                                    }.joinToString(" • ")
                                    if (subTags.isNotBlank()) {
                                        Text(
                                            text = subTags,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF0284C7),
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Text(
                                        text = buildString {
                                            append(pack.priceText)
                                            if (!pack.cashbackText.isNullOrBlank()) append(" • ${pack.cashbackText}")
                                            append(if (pack.canBuyWithCredit) " • Con saldo" else " • Tarjeta / Claro Pay")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = { onBuyPack(pack) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C))
                                ) {
                                    Text("Comprar")
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

private fun matchesDurationFilter(pack: AvailablePack, filter: PackDurationFilter): Boolean {
    if (filter == PackDurationFilter.ALL) return true
    val d = pack.description.lowercase()
    return when (filter) {
        PackDurationFilter.ONE_DAY ->
            d.contains("1 día") || d.contains("1 dia") || d.contains("1 noche") || d.contains("24 hs")
        PackDurationFilter.THREE_DAYS ->
            d.contains("3 días") || d.contains("3 dias") || d.contains("2 días") || d.contains("2 dias")
        PackDurationFilter.WEEK ->
            d.contains("7 días") || d.contains("7 dias") || d.contains("semana")
        PackDurationFilter.MONTH ->
            d.contains("30 días") || d.contains("30 dias") || d.contains("20 días") ||
                d.contains("20 dias") || d.contains("60 días") || d.contains("60 dias") || d.contains("mes")
        PackDurationFilter.ALL -> true
    }
}

private fun packRelevanceScore(pack: AvailablePack): Int {
    val d = pack.description.lowercase()
    val isPromo = !pack.cashbackText.isNullOrBlank() ||
        d.contains("promo") || d.contains("épico") || d.contains("epico") || d.contains("oferta")
    val isMonth = d.contains("30 d") || d.contains("20 d") || d.contains("60 d") || d.contains("mes")
    return when {
        isPromo && isMonth -> 0
        isPromo -> 1
        isMonth -> 2
        d.contains("7 d") || d.contains("semana") -> 3
        d.contains("3 d") || d.contains("2 d") -> 4
        else -> 5
    }
}
