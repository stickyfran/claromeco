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

data class PublicCatalogSnapshot(
    val updatedAt: String,
    val planes: List<PublicPlanItem>,
    val packs: List<PublicPlanItem>,
    val tariffs: List<PublicTariffItem>
) {
    companion object {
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
            return PublicCatalogSnapshot(
                updatedAt = root.optString("updatedAt"),
                planes = parseItems(root.optJSONArray("planes")),
                packs = parseItems(root.optJSONArray("packs")),
                tariffs = tariffs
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
