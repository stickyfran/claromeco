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
    val recommendedPacks: List<RecommendedPack> = emptyList(),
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

data class RecommendedPack(
    val packId: String,
    val description: String,
    val priceText: String,
    val cashbackText: String? = null
)

data class LineAlert(
    val lineNumber: String,
    val alias: String,
    val message: String,
    val isCritical: Boolean
)

class SessionExpiredException : Exception("La sesión de Mi Claro expiró. Iniciá sesión nuevamente.")
