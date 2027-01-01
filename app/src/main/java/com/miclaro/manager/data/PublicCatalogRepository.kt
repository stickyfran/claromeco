package com.miclaro.manager.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class PublicPlanItem(
    val segment: String,
    val title: String,
    val data: String?,
    val duration: String?,
    val price: String?,
    val priceWithoutTax: String?,
    val discount: String?,
    val benefits: List<String>,
    val apps: List<String>,
    val extraData: List<String>,
    val isEpic: Boolean,
    val hasRoaming: Boolean
)

data class PublicTariffItem(
    val label: String,
    val value: String
)

data class RechargePromoTier(
    val minAmount: Int,
    val maxAmount: Int?,
    val label: String,
    val benefits: String,
    val hasBonusData: Boolean,
    val badge: String
) {
    fun matches(amount: Double): Boolean {
        val a = amount.toInt()
        if (a < minAmount) return false
        return maxAmount == null || a <= maxAmount
    }
}

data class PublicCatalogSnapshot(
    val updatedAt: String,
    val planes: List<PublicPlanItem>,
    val packs: List<PublicPlanItem>,
    val tariffs: List<PublicTariffItem>,
    val rechargePromos: List<RechargePromoTier> = DEFAULT_RECHARGE_PROMOS
) {
    companion object {
        val DEFAULT_RECHARGE_PROMOS = listOf(
            RechargePromoTier(
                minAmount = 2000,
                maxAmount = 2500,
                label = "$2.000 a $2.500",
                benefits = "WhatsApp gratis x 5 días",
                hasBonusData = false,
                badge = "PROMO"
            ),
            RechargePromoTier(
                minAmount = 3000,
                maxAmount = 4000,
                label = "$3.000 a $4.000",
                benefits = "WhatsApp gratis + Llamadas a Claro x 7 días",
                hasBonusData = false,
                badge = "PROMO"
            ),
            RechargePromoTier(
                minAmount = 5000,
                maxAmount = 8000,
                label = "$5.000 a $8.000",
                benefits = "WhatsApp gratis + Llamadas a Claro x 30 días",
                hasBonusData = false,
                badge = "PROMO"
            ),
            RechargePromoTier(
                minAmount = 9000,
                maxAmount = null,
                label = "Desde $9.000",
                benefits = "2 GB de regalo + 500 MB (YouTube, IG, TikTok, FB, X) + Noches Libres + WhatsApp + Llamadas ilimitadas x 30 días",
                hasBonusData = true,
                badge = "GIGAS DE REGALO"
            )
        )

        fun fromJson(raw: String): PublicCatalogSnapshot {
            val root = JSONObject(raw)
            val tariffs = mutableListOf<PublicTariffItem>()
            val tArr = root.optJSONArray("tariffs") ?: JSONArray()
            for (i in 0 until tArr.length()) {
                val o = tArr.optJSONObject(i) ?: continue
                tariffs.add(
                    PublicTariffItem(
                        label = o.optString("label"),
                        value = o.optString("value")
                    )
                )
            }

            val promos = mutableListOf<RechargePromoTier>()
            val pArr = root.optJSONArray("rechargePromos") ?: JSONArray()
            for (i in 0 until pArr.length()) {
                val o = pArr.optJSONObject(i) ?: continue
                val min = o.optInt("minAmount", 0)
                if (min <= 0) continue
                val max = if (o.isNull("maxAmount")) null else o.optInt("maxAmount")
                val benefits = o.optString("benefits").trim()
                if (benefits.isEmpty()) continue
                val hasBonusData = o.optBoolean("hasBonusData", false)
                promos.add(
                    RechargePromoTier(
                        minAmount = min,
                        maxAmount = max,
                        label = o.optString("label", "Desde $$min"),
                        benefits = benefits,
                        hasBonusData = hasBonusData,
                        badge = o.optString("badge", if (hasBonusData) "GIGAS DE REGALO" else "PROMO")
                    )
                )
            }

            return PublicCatalogSnapshot(
                updatedAt = root.optString("updatedAt"),
                planes = parseItems(root.optJSONArray("planes")),
                packs = parseItems(root.optJSONArray("packs")),
                tariffs = tariffs,
                rechargePromos = promos.ifEmpty { DEFAULT_RECHARGE_PROMOS }
            )
        }

        private fun parseItems(arr: JSONArray?): List<PublicPlanItem> {
            if (arr == null) return emptyList()
            val out = mutableListOf<PublicPlanItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    PublicPlanItem(
                        segment = o.optString("segment", "prepago"),
                        title = o.optString("title"),
                        data = o.optString("data").takeIf { it.isNotBlank() && it != "null" },
                        duration = o.optString("duration").takeIf { it.isNotBlank() && it != "null" },
                        price = o.optString("price").takeIf { it.isNotBlank() && it != "null" },
                        priceWithoutTax = o.optString("priceWithoutTax").takeIf { it.isNotBlank() && it != "null" },
                        discount = o.optString("discount").takeIf { it.isNotBlank() && it != "null" },
                        benefits = o.optJSONArray("benefits").toList(),
                        apps = o.optJSONArray("apps").toList(),
                        extraData = o.optJSONArray("extraData").toList(),
                        isEpic = o.optBoolean("isEpic", false),
                        hasRoaming = o.optBoolean("hasRoaming", false)
                    )
                )
            }
            return out
        }

        private fun JSONArray?.toList(): List<String> {
            if (this == null) return emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until length()) {
                val s = optString(i).trim()
                if (s.isNotEmpty() && s != "null") list.add(s)
            }
            return list
        }
    }
}

class PublicCatalogRepository(private val sessionManager: SessionManager) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun loadCatalog(forceRefresh: Boolean = false): PublicCatalogSnapshot? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cachedRaw = sessionManager.getPublicCatalogJson()
        val cacheValid = (now - sessionManager.getLastPublicCatalogSyncMs()) < CACHE_TTL_MS

        if (!forceRefresh && cacheValid && !cachedRaw.isNullOrBlank()) {
            return@withContext runCatching { PublicCatalogSnapshot.fromJson(cachedRaw) }.getOrNull()
        }

        val fetched = runCatching {
            val req = Request.Builder()
                .url(REMOTE_CATALOG_URL)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string()?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()

        if (!fetched.isNullOrBlank()) {
            val parsed = runCatching { PublicCatalogSnapshot.fromJson(fetched) }.getOrNull()
            if (parsed != null) {
                sessionManager.savePublicCatalogJson(fetched)
                sessionManager.setLastPublicCatalogSyncMs(now)
                return@withContext parsed
            }
        }

        cachedRaw?.let { runCatching { PublicCatalogSnapshot.fromJson(it) }.getOrNull() }
    }

    companion object {
        const val REMOTE_CATALOG_URL =
            "https://raw.githubusercontent.com/stickyfran/claromeco/main/data/claro_public_catalog.json"
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    }
}
