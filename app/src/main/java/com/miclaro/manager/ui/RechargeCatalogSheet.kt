package com.miclaro.manager.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.PublicCatalogSnapshot
import com.miclaro.manager.data.RechargeOffer
import com.miclaro.manager.data.RechargePromoTier
import com.miclaro.manager.ui.theme.ClaroGoodDark
import com.miclaro.manager.ui.theme.ClaroInfoDark
import com.miclaro.manager.ui.theme.ClaroPromoAmber
import com.miclaro.manager.ui.theme.ClaroRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RechargeCatalogSheet(
    line: ClaroLine,
    promoTiers: List<RechargePromoTier> = PublicCatalogSnapshot.DEFAULT_RECHARGE_PROMOS,
    targetMinAmount: Double? = null,
    onDismiss: () -> Unit,
    onSelectRecharge: (RechargeOffer) -> Unit,
    onOpenFullRechargeWeb: () -> Unit
) {
    val activePromos = promoTiers.ifEmpty { PublicCatalogSnapshot.DEFAULT_RECHARGE_PROMOS }
    val bonusDataMin = remember(activePromos) {
        activePromos.firstOrNull { it.hasBonusData }?.minAmount ?: 9000
    }

    val offers = remember(line.rechargeOffers, bonusDataMin) {
        val base = line.rechargeOffers.ifEmpty {
            listOf(
                RechargeOffer("VTCM00", 1000.0, "$ 1.000"),
                RechargeOffer("VTC2M0", 2000.0, "$ 2.000"),
                RechargeOffer("VTC3M0", 3000.0, "$ 3.000"),
                RechargeOffer("VTC5M0", 5000.0, "$ 5.000"),
                RechargeOffer("VTC9M0", 9000.0, "$ 9.000"),
                RechargeOffer("VTC12M0", 12000.0, "$ 12.000")
            )
        }.toMutableList()
        if (base.none { it.amount.toInt() == bonusDataMin }) {
            base.add(
                RechargeOffer(
                    id = "PROMO_$bonusDataMin",
                    amount = bonusDataMin.toDouble(),
                    formattedAmount = "$ ${String.format(java.util.Locale.US, "%,d", bonusDataMin).replace(",", ".")}"
                )
            )
        }
        base.sortedBy { it.amount }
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
                text = "Recargar · ${line.alias}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Línea ${line.lineNumber} · Saldo actual: ${line.balance}",
                style = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFeatureSettings = "tnum")),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            val bonusTier = activePromos.firstOrNull { it.hasBonusData }
            if (bonusTier != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ClaroPromoAmber.copy(alpha = 0.7f)),
                    colors = CardDefaults.cardColors(
                        containerColor = ClaroPromoAmber.copy(alpha = 0.12f)
                    )
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "★ ${bonusTier.label}: ${bonusTier.badge}",
                            style = MaterialTheme.typography.labelLarge,
                            color = ClaroPromoAmber,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = bonusTier.benefits,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (targetMinAmount != null && targetMinAmount > 0.0) {
                Text(
                    text = "Monto sugerido para cubrir el pack elegido: $${targetMinAmount.toInt()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ClaroInfoDark,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.height(350.dp)
            ) {
                items(offers, key = { it.id }) { offer ->
                    val tier = activePromos.lastOrNull { it.matches(offer.amount) }
                    val isBonusData = tier?.hasBonusData == true
                    val isRecommendedForPack = targetMinAmount != null && offer.amount >= targetMinAmount

                    val borderColor = when {
                        isBonusData -> ClaroPromoAmber.copy(alpha = 0.75f)
                        isRecommendedForPack -> ClaroInfoDark.copy(alpha = 0.65f)
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(if (isBonusData) 1.5.dp else 1.dp, borderColor),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isBonusData) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            }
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = offer.formattedAmount,
                                        style = MaterialTheme.typography.titleMedium.merge(
                                            TextStyle(fontFeatureSettings = "tnum")
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (isBonusData) {
                                        Surface(
                                            color = ClaroPromoAmber.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "CON GIGAS",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ClaroPromoAmber,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    } else if (offer.amount.toInt() == 12000) {
                                        Surface(
                                            color = ClaroRed.copy(alpha = 0.18f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "ALCANZA ÉPICO",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ClaroRed,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                val promoText = offer.benefitsText?.takeIf { it.isNotBlank() } ?: tier?.benefits
                                if (!promoText.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = promoText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isBonusData) MaterialTheme.colorScheme.onSurface else ClaroInfoDark
                                    )
                                }
                                if (!offer.cashbackText.isNullOrBlank()) {
                                    Text(
                                        text = offer.cashbackText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ClaroGoodDark,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Button(
                                onClick = { onSelectRecharge(offer) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isBonusData) ClaroPromoAmber else ClaroRed,
                                    contentColor = if (isBonusData) Color(0xFF1F1600) else Color.White
                                )
                            ) {
                                Text("Claro Pay", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onOpenFullRechargeWeb,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ClaroRed),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Recargar por Web / Préstamo Claro")
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}
