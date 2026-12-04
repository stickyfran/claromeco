package com.miclaro.manager.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Native OkHttp client using Mi Claro Argentina's exact verified endpoints and headers.
 */
class ClaroApiClient(private val sessionManager: SessionManager) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private fun newRequest(url: String, extraHeaders: Map<String, String> = emptyMap()): Request.Builder {
        val cookies = sessionManager.getCookies()
            ?: throw SessionExpiredException()
        val builder = Request.Builder()
            .url(url)
            .header("Cookie", cookies)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "es-AR,es;q=0.9")
            .header("x-mimo-canal", "MIMO")

        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        return builder
    }

    private fun getJson(url: String, headers: Map<String, String> = emptyMap()): String? {
        return try {
            client.newCall(newRequest(url, headers).build()).execute().use { resp ->
                if (resp.code == 401) throw SessionExpiredException()
                val loc = resp.header("Location").orEmpty()
                if (resp.isRedirect && (loc.contains("oauth2") || loc.contains("ingreso.claro"))) {
                    throw SessionExpiredException()
                }
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.isNotBlank()) {
                        sessionManager.saveCapturedPayload(url, body)
                        return body
                    }
                }
                null
            }
        } catch (e: SessionExpiredException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchLinesAndConsumptions(): List<ClaroLine> = withContext(Dispatchers.IO) {
        val now = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

        // 1. Validate session against /home
        val pageReq = newRequest(HOME_URL).build()
        client.newCall(pageReq).execute().use { resp ->
            val loc = resp.header("Location").orEmpty()
            if (resp.code == 401 || (resp.isRedirect && (loc.contains("oauth2") || loc.contains("ingreso.claro")))) {
                throw SessionExpiredException()
            }
            val html = resp.body?.string().orEmpty()
            if (html.contains("kc-form-login") || html.contains("ingreso.claro.com.ar/auth")) {
                throw SessionExpiredException()
            }
        }

        // 2. Fetch all linked lines from /marco/back/usuario/detalle
        val detalleJson = getJson(
            "$BASE_URL/marco/back/usuario/detalle",
            mapOf("x-mimo-version" to "3.0.0")
        ) ?: return@withContext emptyList()

        val root = JSONObject(detalleJson)
        val vinculados = root.optJSONArray("productosVinculados") ?: JSONArray()
        val lines = mutableListOf<ClaroLine>()

        for (i in 0 until vinculados.length()) {
            val item = vinculados.optJSONObject(i) ?: continue
            val billNumber = item.optString("billNumber").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val rawAlias = item.optString("alias").takeIf { it.isNotBlank() && it != "null" }
            val alias = rawAlias ?: "Línea $billNumber"
            val negocio = item.optString("negocioClave", "pp").uppercase()
            val status = item.optString("estado", "ACTIVO")

            val consumptionHeaders = mapOf(
                "x-mimo-producto" to billNumber,
                "x-mimo-version" to "7.6.0"
            )

            // 3. Fetch real balance & expiration
            val recInfoJson = getJson(
                "$BASE_URL/myconsumption/back/producto/rechargeInformation",
                consumptionHeaders + mapOf("operation" to "BALANCES_CREDITS", "packagetype" to "RECHARGE")
            )
            var balance = "$0"
            var balanceExp = ""
            if (!recInfoJson.isNullOrBlank()) {
                val rObj = JSONObject(recInfoJson)
                val amt = rObj.optString("amount").takeIf { it.isNotBlank() && it != "null" }
                val unit = rObj.optString("amountUnit", "$")
                if (amt != null) balance = "$unit$amt"
                balanceExp = rObj.optString("expirationDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            }

            // 4. Fetch accumulated data (GB/MB total)
            val accDataJson = getJson(
                "$BASE_URL/myconsumption/back/producto/accumulatedData",
                consumptionHeaders
            )
            val consumptions = mutableListOf<ConsumptionItem>()
            if (!accDataJson.isNullOrBlank()) {
                val aObj = JSONObject(accDataJson)
                val formatted = aObj.optString("formattedAmount").takeIf { it.isNotBlank() && it != "null" }
                val unit = aObj.optString("unit", "MB")
                if (formatted != null) {
                    consumptions.add(
                        ConsumptionItem(
                            label = "Datos acumulados",
                            usedText = "",
                            totalText = "$formatted $unit",
                            remainingText = "$formatted $unit",
                            progress = 1f,
                            type = ConsumptionType.DATA
                        )
                    )
                }
            }

            // 5. Fetch DATA, VOICE, SMS packages (MB/GB + expiration dates)
            val packs = mutableListOf<ActivePack>()
            val dataPkgJson = getJson(
                "$BASE_URL/myconsumption/back/producto/packageConsumption",
                consumptionHeaders + mapOf("businesstype" to negocio, "packagetype" to "DATA")
            )
            if (!dataPkgJson.isNullOrBlank()) {
                parsePackages(dataPkgJson, ConsumptionType.DATA, consumptions, packs)
            }

            val voicePkgJson = getJson(
                "$BASE_URL/myconsumption/back/producto/packageConsumption",
                consumptionHeaders + mapOf("businesstype" to negocio, "packagetype" to "VOICE")
            )
            if (!voicePkgJson.isNullOrBlank()) {
                parsePackages(voicePkgJson, ConsumptionType.MINUTES, consumptions, packs)
            }

            val smsPkgJson = getJson(
                "$BASE_URL/myconsumption/back/producto/packageConsumption",
                consumptionHeaders + mapOf("businesstype" to negocio, "packagetype" to "SMS")
            )
            if (!smsPkgJson.isNullOrBlank()) {
                parsePackages(smsPkgJson, ConsumptionType.SMS, consumptions, packs)
            }

            // 6. Fetch WhatsApp benefit status
            val benJson = getJson(
                "$BASE_URL/myconsumption/back/producto/benefitsStatus",
                consumptionHeaders + mapOf("packagetype" to "BENEFITS", "service" to "SERVICE_WHATSAPP")
            )
            if (!benJson.isNullOrBlank()) {
                val bArr = JSONObject(benJson).optJSONArray("lineBenefits") ?: JSONArray()
                for (bIdx in 0 until bArr.length()) {
                    val b = bArr.optJSONObject(bIdx) ?: continue
                    val exp = b.optString("expirationDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                    val st = b.optInt("status", 0)
                    if (st == 1) {
                        packs.add(
                            ActivePack(
                                name = "WhatsApp Gratis",
                                remaining = "Activo",
                                expiresAt = exp,
                                progress = 1f
                            )
                        )
                    }
                }
            }

            // 7. Fetch recommended packs for this line
            val recPacksJson = getJson(
                "$BASE_URL/portal-de-compras/back/producto/packs/recommended",
                mapOf("x-mimo-producto-bn" to billNumber)
            )
            val recommendedPacks = parseRecommendedPacks(recPacksJson)

            lines.add(
                ClaroLine(
                    lineNumber = billNumber,
                    alias = alias,
                    planName = if (negocio == "PP") "Prepago" else negocio,
                    balance = balance,
                    balanceExpiration = balanceExp,
                    status = status,
                    consumptions = consumptions,
                    activePacks = packs,
                    recommendedPacks = recommendedPacks,
                    lastUpdated = now
                )
            )
        }

        lines
    }

    private fun parsePackages(
        rawJson: String,
        type: ConsumptionType,
        consumptionsOut: MutableList<ConsumptionItem>,
        packsOut: MutableList<ActivePack>
    ) {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("packages") ?: return
        for (i in 0 until arr.length()) {
            val pkg = arr.optJSONObject(i) ?: continue
            val additional = pkg.optJSONObject("additionalInfo")
            val title = additional?.optString("description")?.takeIf { it.isNotBlank() && it != "null" }
                ?: pkg.optString("title", "Pack")
            val pct = pkg.optString("availablePercentage", "0").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: 0f
            val avail = pkg.optString("available").takeIf { it.isNotBlank() && it != "null" }
            val availUnit = pkg.optString("availableUnit", "")
            val incl = pkg.optString("included").takeIf { it.isNotBlank() && it != "null" }
            val inclUnit = pkg.optString("includedUnit", "")
            val endDate = pkg.optString("endDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            val unlimited = pkg.optBoolean("unlimited", false)
            val inactive = pkg.optBoolean("inactive", false)
            val depleted = pkg.optBoolean("depleted", false)

            val remainingText = when {
                unlimited -> "Ilimitado"
                avail != null -> "$avail $availUnit".trim()
                else -> if (depleted) "Agotado" else "Activo"
            }
            val totalText = when {
                unlimited -> "Ilimitado"
                incl != null -> "$incl $inclUnit".trim()
                else -> remainingText
            }

            if (!inactive && !depleted) {
                consumptionsOut.add(
                    ConsumptionItem(
                        label = title,
                        usedText = "",
                        totalText = totalText,
                        remainingText = remainingText,
                        progress = pct,
                        type = type
                    )
                )
            }

            // Add as ActivePack (or expand sub-items if present)
            val subItems = pkg.optJSONArray("packagesItems")
            if (subItems != null && subItems.length() > 0) {
                for (j in 0 until subItems.length()) {
                    val sub = subItems.optJSONObject(j) ?: continue
                    val subDepleted = sub.optBoolean("depleted", false)
                    if (subDepleted) continue
                    val subPct = sub.optString("availablePercentage", "0").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: 0f
                    val subAvail = sub.optString("available").takeIf { it.isNotBlank() && it != "null" } ?: "0"
                    val subUnit = sub.optString("availableUnit", "")
                    val subEnd = sub.optString("endDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                    packsOut.add(
                        ActivePack(
                            name = title,
                            remaining = "$subAvail $subUnit".trim(),
                            expiresAt = subEnd,
                            progress = subPct,
                            isInactive = inactive
                        )
                    )
                }
            } else if (!depleted) {
                packsOut.add(
                    ActivePack(
                        name = title,
                        remaining = remainingText,
                        expiresAt = endDate,
                        progress = pct,
                        isInactive = inactive
                    )
                )
            }
        }
    }

    private fun parseRecommendedPacks(rawJson: String?): List<RecommendedPack> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONObject(rawJson).optJSONArray("packs") ?: return emptyList()
            val list = mutableListOf<RecommendedPack>()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val packId = p.optString("packId").takeIf { it.isNotBlank() } ?: continue
                val desc = p.optString("description", packId)
                val priceObj = p.optJSONObject("price")
                val priceText = priceObj?.optString("valueToShow").orEmpty()
                val hasCashback = p.optBoolean("hasCashback", false)
                val cbPct = p.optString("cashbackPercentageToShow").takeIf { it.isNotBlank() && it != "null" }
                list.add(
                    RecommendedPack(
                        packId = packId,
                        description = desc,
                        priceText = priceText,
                        cashbackText = if (hasCashback && cbPct != null) "$cbPct% cashback" else null
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getDiagnosticSummary(): String {
        val urls = sessionManager.getDiscoveredApiUrls()
        val payloads = sessionManager.getCapturedPayloads()
        return buildString {
            appendLine("Cookies: ${if (sessionManager.hasSession()) "OK" else "Faltan"}")
            appendLine("URLs (${urls.size}):")
            urls.take(15).forEach { appendLine(" - $it") }
            appendLine()
            appendLine("Payloads (${payloads.size}):")
            payloads.entries.take(5).forEach { (u, b) ->
                appendLine("* $u -> ${b.take(250)}")
            }
        }
    }

    companion object {
        const val BASE_URL = "https://m-miclaro.claro.com.ar"
        const val HOME_URL = "$BASE_URL/home"
        const val PACKS_URL = "https://simple.claro.com.ar/inicio/?sessionOrigin=mimoPdc"
        const val RECHARGE_URL = "https://simple.claro.com.ar/inicio/fe/recharge-amounts-view?skipLineSelectionPage=false&sessionOrigin=mimoPdc"
        fun buyPackUrl(packId: String) =
            "https://simple.claro.com.ar/inicio/compra-pack?packId=$packId&sessionOrigin=mimoPdc"
    }
}
