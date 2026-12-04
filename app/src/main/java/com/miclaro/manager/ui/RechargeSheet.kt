package com.miclaro.manager.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.miclaro.manager.data.ClaroLine

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RechargeSheet(
    line: ClaroLine,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirmRecharge: (Int) -> Unit
) {
    val presets = listOf(1000, 2000, 3000, 5000, 10000)
    var selectedAmount by remember { mutableStateOf(2000) }
    var customAmountText by remember { mutableStateOf("2000") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Recargar ${line.alias}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Línea ${line.lineNumber} • Saldo actual: ${line.balance}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))
            Text("Elegí un monto", style = MaterialTheme.typography.labelLarge)
            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { amount ->
                    FilterChip(
                        selected = selectedAmount == amount,
                        onClick = {
                            selectedAmount = amount
                            customAmountText = amount.toString()
                        },
                        label = { Text("$$amount") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = customAmountText,
                onValueChange = { input ->
                    val digits = input.filter { it.isDigit() }
                    customAmountText = digits
                    digits.toIntOrNull()?.let { selectedAmount = it }
                },
                label = { Text("Monto personalizado (ARS)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = {
                    val amount = customAmountText.toIntOrNull() ?: selectedAmount
                    if (amount > 0) onConfirmRecharge(amount)
                },
                enabled = !isSubmitting && (customAmountText.toIntOrNull() ?: 0) > 0,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA291C)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isSubmitting) "Procesando..." else "Confirmar recarga de $$selectedAmount")
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
