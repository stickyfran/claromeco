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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ClaroLine
import com.miclaro.manager.data.RechargeOffer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RechargeCatalogSheet(
    line: ClaroLine,
    onDismiss: () -> Unit,
    onSelectRecharge: (RechargeOffer) -> Unit,
    onOpenFullRechargeWeb: () -> Unit
) {
    val offers = line.rechargeOffers.ifEmpty {
        listOf(
            RechargeOffer("VTCM00", 1000.0, "$ 1.000"),
            RechargeOffer("VTC2M0", 2000.0, "$ 2.000"),
            RechargeOffer("VTC3M0", 3000.0, "$ 3.000", "WhatsApp + Llamadas a Claro 7 días", "Cashback 50%"),
            RechargeOffer("VTC5M0", 5000.0, "$ 5.000", "Beneficios incluidos", "Cashback 50%"),
            RechargeOffer("VTC10M0", 10000.0, "$ 10.000", "Beneficios incluidos", "Cashback 50%")
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Recargar saldo • ${line.alias}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Línea ${line.lineNumber} • Saldo actual: ${line.balance}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.height(380.dp)
            ) {
                items(offers, key = { it.id }) { offer ->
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
                                    text = offer.formattedAmount,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (!offer.benefitsText.isNullOrBlank()) {
                                    Text(
                                        text = offer.benefitsText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF0284C7)
                                    )
                                }
                                if (!offer.cashbackText.isNullOrBlank()) {
                                    Text(
                                        text = offer.cashbackText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF059669),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Button(
                                onClick = { onSelectRecharge(offer) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C))
                            ) {
                                Text("Claro Pay")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onOpenFullRechargeWeb,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Recargar por Web / Préstamo Claro")
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
