package com.miclaro.manager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.PublicCatalogSnapshot

private enum class PublicCatalogTab(val label: String) {
    PLANES("Planes"),
    TARIFAS("Tarifas prepago"),
    PACKS("Packs ref.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublicCatalogSheet(
    snapshot: PublicCatalogSnapshot?,
    isLoading: Boolean,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(PublicCatalogTab.PLANES) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Referencia pública de Claro",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = when {
                    isLoading -> "Cargando catálogo diario..."
                    snapshot != null && snapshot.updatedAt.isNotBlank() -> "Actualizado: ${snapshot.updatedAt.take(10)}"
                    else -> "Sin datos disponibles"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PublicCatalogTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (snapshot == null) {
                Text(
                    text = if (isLoading) "Descargando planes y tarifas..." else "No se pudo cargar el catálogo público.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.height(420.dp)
                ) {
                    when (selectedTab) {
                        PublicCatalogTab.PLANES -> {
                            items(snapshot.planes) { plan ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = buildString {
                                                append("[${plan.segment.uppercase()}] ")
                                                if (plan.isEpic) append("ÉPICO • ")
                                                append(plan.title)
                                            },
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val priceLine = listOfNotNull(
                                            plan.price,
                                            plan.data,
                                            plan.priceWithoutTax?.let { "s/imp: $it" }
                                        ).joinToString(" • ")
                                        if (priceLine.isNotBlank()) {
                                            Text(
                                                text = priceLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color(0xFFDA291C),
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        if (plan.apps.isNotEmpty()) {
                                            Text(
                                                text = "Apps: ${plan.apps.joinToString(", ")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF0284C7)
                                            )
                                        }
                                        if (plan.benefits.isNotEmpty()) {
                                            Text(
                                                text = plan.benefits.take(4).joinToString(" • "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PublicCatalogTab.TARIFAS -> {
                            items(snapshot.tariffs) { tariff ->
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
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = tariff.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = tariff.value,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        PublicCatalogTab.PACKS -> {
                            items(snapshot.packs) { pack ->
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = "[${pack.segment.uppercase()}] ${pack.title}",
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val meta = listOfNotNull(
                                            pack.price,
                                            pack.discount,
                                            pack.priceWithoutTax?.let { "s/imp: $it" }
                                        ).joinToString(" • ")
                                        if (meta.isNotBlank()) {
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (pack.apps.isNotEmpty()) {
                                            Text(
                                                text = "Apps: ${pack.apps.joinToString(", ")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF0284C7)
                                            )
                                        }
                                    }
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
