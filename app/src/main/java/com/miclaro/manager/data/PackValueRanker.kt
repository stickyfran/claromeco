package com.miclaro.manager.data

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Unified buyable pack entry presented to the user — seamlessly merges direct
 * account packs (with real packId for 1-tap balance purchase) and public catalog
 * metadata (apps, extra GB, discounts, prices) without exposing internal sources.
 */
data class DisplayPack(
    val key: String,
    val directPack: AvailablePack?,
    val title: String,
    val priceText: String,
    val priceAmount: Double,
    val priceWithoutTax: String? = null,
    val discountText: String? = null,
    val cashbackText: String? = null,
    val canBuyWithCredit: Boolean = false,
    val isEpic: Boolean = false,
    val hasRoaming: Boolean = false,
    val isNightPack: Boolean = false,
    val isVoiceOrSms: Boolean = false,
    val apps: List<String> = emptyList(),
    val extraDetails: List<String> = emptyList(),
    val totalGb: Double? = null,
    val durationDays: Int? = null,
    val pricePerGb: Double? = null,
    val valueScore: Double = 0.0
) {
    val canActivateDirectly: Boolean get() = directPack != null && canBuyWithCredit
    val pricePerGbFormatted: String?
        get() = pricePerGb?.let { ppg ->
            "$${String.format(Locale.US, "%,d", ppg.roundToInt()).replace(",", ".")}/GB"
        }
}

object PackValueRanker {

    private val GB_RE = Regex("""(\d+(?:[.,]\d+)?)\s*(?:gb|gigas?)""", RegexOption.IGNORE_CASE)
    private val DAYS_RE = Regex("""(\d+)\s*d[ií]as?""", RegexOption.IGNORE_CASE)

    fun extractTotalGb(text: String): Double? {
        val matches = GB_RE.findAll(text).mapNotNull {
            it.groupValues[1].replace(",", ".").toDoubleOrNull()
        }.toList()
        if (matches.isEmpty()) return null
        // Avoid double-counting when Claro writes "10 Gigas ... 5 GB + 5 GB": take max(first, sum if small)
        return matches.first()
    }

    fun extractDurationDays(text: String): Int? {
        val lower = text.lowercase()
        DAYS_RE.find(lower)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return when {
            lower.contains("1 noche") || lower.contains("24 hs") || lower.contains("por día") || lower.contains("por dia") -> 1
            lower.contains("semana") -> 7
            lower.contains("mes") -> 30
            lower.contains("año") || lower.contains("ano") -> 365
            else -> null
        }
    }

    fun computeValueScore(
        priceAmount: Double,
        totalGb: Double?,
        durationDays: Int?,
        isEpic: Boolean,
        hasRoaming: Boolean,
        hasDiscountOrCashback: Boolean,
        isNightPack: Boolean,
        isVoiceOrSms: Boolean
    ): Double {
        var score = 0.0
        if (isEpic) score += 65.0
        if (hasRoaming) score += 12.0
        if (hasDiscountOrCashback) score += 15.0

        when (durationDays) {
            30, 60 -> score += 20.0
            20 -> score += 12.0
            7, 15 -> score += 6.0
            else -> {}
        }

        if (totalGb != null && totalGb > 0.0 && priceAmount > 0.0) {
            val pricePerGb = priceAmount / totalGb
            // Better (lower) $/GB scores higher; cap bonus cleanly
            val efficiency = (4000.0 - pricePerGb).coerceIn(-1500.0, 3200.0) / 100.0
            score += efficiency
            if (totalGb >= 10.0) score += 8.0
        }

        if (isNightPack) score -= 50.0
        if (isVoiceOrSms) score -= 60.0
        return score
    }

    /**
     * Merges authenticated direct packs and public catalog packs into ONE clean list
     * ranked by Best Value (ÉPICO, best $/GB, discounts, roaming).
     */
    fun mergeAndRank(
        directPacks: List<AvailablePack>,
        publicPacks: List<PublicPlanItem>,
        linePlanName: String
    ): List<DisplayPack> {
        val lineSegment = if (
            linePlanName.contains("prepago", ignoreCase = true) ||
            linePlanName.equals("PP", ignoreCase = true)
        ) "prepago" else "pospago"

        val segmentPublic = publicPacks
            .filter { it.segment.equals(lineSegment, ignoreCase = true) }
            .ifEmpty { publicPacks }

        val matchedPublicIndices = mutableSetOf<Int>()
        val result = mutableListOf<DisplayPack>()

        directPacks.forEach { direct ->
            val directPrice = if (direct.priceAmount > 0.0) {
                direct.priceAmount
            } else {
                ClaroApiClient.parseCurrencyAmount(direct.priceText) ?: 0.0
            }
            val directGb = extractTotalGb("${direct.description} ${direct.extraDetails.orEmpty()}")
            val directDays = extractDurationDays(direct.description)

            // Match against public catalog entry to silently enrich apps/discount/extra GB
            val matchIdx = segmentPublic.indexOfFirst { pub ->
                val pubGb = extractTotalGb("${pub.title} ${pub.data.orEmpty()}")
                val pubDays = extractDurationDays("${pub.title} ${pub.duration.orEmpty()}")
                val pubPrice = pub.price?.let { ClaroApiClient.parseCurrencyAmount(it) }
                val sameGb = directGb != null && pubGb != null && directGb == pubGb
                val sameDays = directDays != null && pubDays != null && directDays == pubDays
                val closePrice = directPrice > 0.0 && pubPrice != null &&
                    kotlin.math.abs(directPrice - pubPrice) <= 250.0
                (sameGb && sameDays) || (sameGb && closePrice) || (direct.isEpic && pub.isEpic)
            }

            val pubMatch = if (matchIdx >= 0) {
                matchedPublicIndices.add(matchIdx)
                segmentPublic[matchIdx]
            } else null

            val isEpic = direct.isEpic || (pubMatch?.isEpic == true) ||
                direct.description.contains("épico", true) || direct.description.contains("epico", true)
            val hasRoaming = direct.hasRoaming || (pubMatch?.hasRoaming == true)
            val isNight = direct.isNightPack || direct.description.contains("noche", true)
            val isVoiceOrSms = direct.family.equals("SMS", true) ||
                direct.family.equals("VOICE", true) ||
                direct.description.contains("minuto", true) ||
                direct.description.contains("sms", true)

            val apps = (pubMatch?.apps.orEmpty()).distinct()
            val extra = buildList {
                direct.extraDetails?.split(" • ")?.map { it.trim() }?.filter { it.isNotBlank() }?.let { addAll(it) }
                pubMatch?.extraData?.let { addAll(it) }
            }.distinct()

            val effectiveGb = if (isNight) directGb else (directGb ?: pubMatch?.data?.let { extractTotalGb(it) })
            val pricePerGb = if (effectiveGb != null && effectiveGb > 0.0 && directPrice > 0.0 && !isNight && !isVoiceOrSms) {
                directPrice / effectiveGb
            } else null
            val hasDeal = !direct.cashbackText.isNullOrBlank() || direct.hasCashbackFlag || pubMatch?.discount != null

            result.add(
                DisplayPack(
                    key = "d_${direct.packId}",
                    directPack = direct,
                    title = direct.description,
                    priceText = direct.priceText.ifBlank { pubMatch?.price.orEmpty() },
                    priceAmount = directPrice,
                    priceWithoutTax = pubMatch?.priceWithoutTax,
                    discountText = pubMatch?.discount,
                    cashbackText = direct.cashbackText,
                    canBuyWithCredit = direct.canBuyWithCredit,
                    isEpic = isEpic,
                    hasRoaming = hasRoaming,
                    isNightPack = isNight,
                    isVoiceOrSms = isVoiceOrSms,
                    apps = apps,
                    extraDetails = extra,
                    totalGb = effectiveGb,
                    durationDays = directDays ?: pubMatch?.duration?.let { extractDurationDays(it) },
                    pricePerGb = pricePerGb,
                    valueScore = computeValueScore(
                        priceAmount = directPrice,
                        totalGb = effectiveGb,
                        durationDays = directDays,
                        isEpic = isEpic,
                        hasRoaming = hasRoaming,
                        hasDiscountOrCashback = hasDeal,
                        isNightPack = isNight,
                        isVoiceOrSms = isVoiceOrSms
                    )
                )
            )
        }

        // Include remaining catalog packs silently (no "scrap" label) so user sees all current Claro packs.
        segmentPublic.forEachIndexed { idx, pub ->
            if (idx in matchedPublicIndices) return@forEachIndexed
            val price = pub.price?.let { ClaroApiClient.parseCurrencyAmount(it) } ?: 0.0
            val gb = extractTotalGb("${pub.data.orEmpty()} ${pub.title}")
            val days = extractDurationDays("${pub.duration.orEmpty()} ${pub.title}")
            val isNight = pub.title.contains("noche", true) || pub.duration.orEmpty().contains("noche", true)
            val isVoiceOrSms = pub.title.contains("minuto", true) || pub.title.contains("sms", true)
            val pricePerGb = if (gb != null && gb > 0.0 && price > 0.0 && !isNight && !isVoiceOrSms) {
                price / gb
            } else null

            result.add(
                DisplayPack(
                    key = "p_${idx}_${pub.title}",
                    directPack = null,
                    title = pub.title,
                    priceText = pub.price.orEmpty(),
                    priceAmount = price,
                    priceWithoutTax = pub.priceWithoutTax,
                    discountText = pub.discount,
                    cashbackText = null,
                    canBuyWithCredit = false,
                    isEpic = pub.isEpic,
                    hasRoaming = pub.hasRoaming,
                    isNightPack = isNight,
                    isVoiceOrSms = isVoiceOrSms,
                    apps = pub.apps,
                    extraDetails = pub.extraData,
                    totalGb = gb,
                    durationDays = days,
                    pricePerGb = pricePerGb,
                    valueScore = computeValueScore(
                        priceAmount = price,
                        totalGb = gb,
                        durationDays = days,
                        isEpic = pub.isEpic,
                        hasRoaming = pub.hasRoaming,
                        hasDiscountOrCashback = pub.discount != null,
                        isNightPack = isNight,
                        isVoiceOrSms = isVoiceOrSms
                    )
                )
            )
        }

        return result.sortedWith(
            compareByDescending<DisplayPack> { it.valueScore }
                .thenBy { it.priceAmount }
        )
    }
}
