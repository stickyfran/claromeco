package com.miclaro.manager.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ClaroApiClient
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.DisplayPack
import com.miclaro.manager.data.PackValueRanker
import com.miclaro.manager.data.PublicPlanItem
import com.miclaro.manager.ui.theme.ClaroGoodDark
import com.miclaro.manager.ui.theme.ClaroInfoDark
import com.miclaro.manager.ui.theme.ClaroPromoAmber
import com.miclaro.manager.ui.theme.ClaroRed

private enum class PackDurationFilter(val label: String) {
    ALL("Todos"),
    MONTH("Mes"),
    WEEK("Semana"),
    THREE_DAYS("3 días"),
    ONE_DAY("1 día")
}

private enum class PackSortMode(val label: String) {
    BEST_VALUE("Mejor valor"),
    LOWEST_PRICE("Menor precio"),
    MOST_GB("Más GB")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PacksCatalogSheet(
    line: ClaroLine,
    publicPacks: List<PublicPlanItem> = emptyList(),
    isSyncing: Boolean = false,
    onOpenPublicCatalog: () -> Unit = {},
    onDismiss: () -> Unit,
    onSelectPack: (DisplayPack) -> Unit,
    onOpenFullWebCatalog: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf(PackDurationFilter.ALL) }
    var sortMode by remember { mutableStateOf(PackSortMode.BEST_VALUE) }
    var searchQuery by remember { mutableStateOf("") }
    var onlyCredit by remember { mutableStateOf(false) }
    var onlyEpic by remember { mutableStateOf(false) }
    var onlyRoaming by remember { mutableStateOf(false) }

    val currentBalanceVal = remember(line.balance) {
        ClaroApiClient.parseCurrencyAmount(line.balance)
    }

    val mergedPacks = remember(line.availablePacks, publicPacks, line.planName) {
        PackValueRanker.mergeAndRank(
            directPacks = line.availablePacks,
            publicPacks = publicPacks,
            linePlanName = line.planName
        )
    }

    val filteredPacks = remember(
        mergedPacks,
        selectedFilter,
        sortMode,
        searchQuery,
        onlyCredit,
        onlyEpic,
        onlyRoaming
    ) {
        val q = searchQuery.trim().lowercase()
        val filtered = mergedPacks
            .filter { pack -> matchesDuration(pack, selectedFilter) }
            .filter { pack -> !onlyCredit || pack.canActivateDirectly }
            .filter { pack -> !onlyEpic || pack.isEpic }
            .filter { pack -> !onlyRoaming || pack.hasRoaming }
            .filter { pack ->
                if (q.isEmpty()) true
                else {
                    pack.title.lowercase().contains(q) ||
                        pack.apps.any { it.lowercase().contains(q) } ||
                        pack.extraDetails.any { it.lowercase().contains(q) } ||
                        pack.priceText.lowercase().contains(q)
                }
            }

        when (sortMode) {
            PackSortMode.BEST_VALUE -> filtered.sortedWith(
                compareByDescending<DisplayPack> { it.valueScore }.thenBy { it.priceAmount }
            )
            PackSortMode.LOWEST_PRICE -> filtered.sortedBy {
                if (it.priceAmount > 0.0) it.priceAmount else Double.MAX_VALUE
            }
            PackSortMode.MOST_GB -> filtered.sortedWith(
                compareByDescending<DisplayPack> { it.totalGb ?: 0.0 }.thenBy { it.priceAmount }
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(
                text = "Packs · ${line.alias}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Saldo disponible: ${line.balance} · ${filteredPacks.size} opciones",
                style = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isSyncing) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp)),
                    color = ClaroRed,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Buscar GB, ÉPICO, Spotify, roaming...") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))

            // Sort row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PackSortMode.entries.forEach { mode ->
                    FilterChip(
                        selected = sortMode == mode,
                        onClick = { sortMode = mode },
                        label = { Text(mode.label) }
                    )
                }
            }

            // Duration + quick filters row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PackDurationFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) }
                    )
                }
                FilterChip(
                    selected = onlyCredit,
                    onClick = { onlyCredit = !onlyCredit },
                    label = { Text("Con saldo") }
                )
                FilterChip(
                    selected = onlyEpic,
                    onClick = { onlyEpic = !onlyEpic },
                    label = { Text("ÉPICO") }
                )
                FilterChip(
                    selected = onlyRoaming,
                    onClick = { onlyRoaming = !onlyRoaming },
                    label = { Text("Roaming") }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (filteredPacks.isEmpty()) {
                Text(
                    text = "No hay packs que coincidan con los filtros elegidos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.height(380.dp)
                ) {
                    itemsIndexed(filteredPacks, key = { _, p -> p.key }) { index, pack ->
                        val isTopPick = index == 0 && sortMode == PackSortMode.BEST_VALUE &&
                            !pack.isNightPack && !pack.isVoiceOrSms
                        val canAfford = currentBalanceVal != null &&
                            pack.priceAmount > 0.0 && currentBalanceVal >= pack.priceAmount
                        PackItemCard(
                            pack = pack,
                            isTopPick = isTopPick,
                            canAfford = canAfford,
                            onClick = { onSelectPack(pack) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenPublicCatalog,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Planes y Tarifas")
                }
                Button(
                    onClick = onOpenFullWebCatalog,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ClaroRed),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ir a Packs Ya")
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PackItemCard(
    pack: DisplayPack,
    isTopPick: Boolean,
    canAfford: Boolean,
    onClick: () -> Unit
) {
    val borderColor = when {
        isTopPick -> ClaroPromoAmber.copy(alpha = 0.75f)
        pack.isEpic -> ClaroRed.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (isTopPick) 1.5.dp else 1.dp, borderColor),
        colors = CardDefaults.cardColors(
            containerColor = if (isTopPick) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (isTopPick || pack.isEpic || !pack.discountText.isNullOrBlank() || pack.isNightPack) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isTopPick) {
                        StatusPill("MEJOR VALOR", ClaroPromoAmber)
                    }
                    if (pack.isEpic) {
                        StatusPill("ÉPICO", ClaroRed)
                    }
                    if (!pack.discountText.isNullOrBlank()) {
                        StatusPill(pack.discountText, ClaroGoodDark)
                    }
                    if (pack.isNightPack) {
                        StatusPill("NOCTURNO", ClaroInfoDark)
                    }
                    if (canAfford && pack.canActivateDirectly) {
                        StatusPill("TE ALCANZA", ClaroGoodDark)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = pack.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val priceLine = buildList {
                        if (pack.priceText.isNotBlank()) add(pack.priceText)
                        pack.pricePerGbFormatted?.let { add(it) }
                        if (!pack.cashbackText.isNullOrBlank()) add(pack.cashbackText)
                    }.joinToString(" · ")
                    if (priceLine.isNotBlank()) {
                        Text(
                            text = priceLine,
                            style = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (!pack.priceWithoutTax.isNullOrBlank()) {
                        Text(
                            text = "Sin imp.: ${pack.priceWithoutTax}",
                            style = MaterialTheme.typography.labelSmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                    }
                }

                Button(
                    onClick = onClick,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (pack.canActivateDirectly && canAfford) ClaroGoodDark else ClaroRed,
                        contentColor = if (pack.canActivateDirectly && canAfford) Color(0xFF0A1F12) else Color.White
                    )
                ) {
                    Text(
                        text = when {
                            pack.canActivateDirectly && canAfford -> "Activar"
                            else -> "Comprar"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            val tags = buildList {
                if (pack.hasRoaming) add("Roaming")
                addAll(pack.apps)
            }.distinct()

            if (tags.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = tags.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = ClaroInfoDark
                )
            }

            if (pack.extraDetails.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = pack.extraDetails.take(2).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.5f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

private fun matchesDuration(pack: DisplayPack, filter: PackDurationFilter): Boolean {
    if (filter == PackDurationFilter.ALL) return true
    val days = pack.durationDays
    if (days != null) {
        return when (filter) {
            PackDurationFilter.ONE_DAY -> days <= 1
            PackDurationFilter.THREE_DAYS -> days in 2..3
            PackDurationFilter.WEEK -> days in 4..14
            PackDurationFilter.MONTH -> days >= 15
            PackDurationFilter.ALL -> true
        }
    }
    val d = pack.title.lowercase()
    return when (filter) {
        PackDurationFilter.ONE_DAY -> d.contains("1 d") || d.contains("noche") || d.contains("24 hs")
        PackDurationFilter.THREE_DAYS -> d.contains("2 d") || d.contains("3 d")
        PackDurationFilter.WEEK -> d.contains("7 d") || d.contains("semana")
        PackDurationFilter.MONTH -> d.contains("20 d") || d.contains("30 d") || d.contains("60 d") || d.contains("mes")
        PackDurationFilter.ALL -> true
    }
}
