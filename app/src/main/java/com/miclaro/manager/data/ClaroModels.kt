package com.miclaro.manager.data

data class ClaroLine(
    val lineNumber: String,
    val alias: String,
    val planName: String,
    val balance: String,
    val balanceExpiration: String = "",
    val status: String,
    val consumptions: List<ConsumptionItem>,
    val activePacks: List<ActivePack>,
    val availablePacks: List<AvailablePack> = emptyList(),
    val rechargeOffers: List<RechargeOffer> = emptyList(),
    val lastUpdated: String
)

data class ConsumptionItem(
    val label: String,
    val usedText: String,
    val totalText: String,
    val remainingText: String,
    val progress: Float, // 0f..1f remaining
    val type: ConsumptionType
)

enum class ConsumptionType {
    DATA, MINUTES, SMS, OTHER
}

data class ActivePack(
    val name: String,
    val remaining: String,
    val expiresAt: String,
    val progress: Float,
    val isInactive: Boolean = false
)

data class AvailablePack(
    val packId: String,
    val description: String,
    val priceText: String,
    val priceAmount: Double = 0.0,
    val offerType: String = "",
    val hasCashbackFlag: Boolean = false,
    val isRenewable: Boolean = false,
    val isNightPack: Boolean = false,
    val cashbackText: String? = null,
    val canBuyWithCredit: Boolean = false,
    val family: String = "INTERNET",
    val isEpic: Boolean = false,
    val hasRoaming: Boolean = false,
    val extraDetails: String? = null
)

data class RechargeOffer(
    val id: String,
    val amount: Double,
    val formattedAmount: String,
    val benefitsText: String? = null,
    val cashbackText: String? = null
)

data class LineAlert(
    val lineNumber: String,
    val alias: String,
    val message: String,
    val isCritical: Boolean
)

class SessionExpiredException : Exception("La sesión de Mi Claro expiró. Iniciá sesión nuevamente.")
