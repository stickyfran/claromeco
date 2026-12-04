package com.miclaro.manager.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Native OkHttp client that reuses the cookies captured from WebView
 * to refresh consumptions and trigger recharges without any WebView.
 */
class ClaroApiClient(private val sessionManager: SessionManager) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private fun newRequest(url: String): Request.Builder {
        val cookies = sessionManager.getCookies()
            ?: throw SessionExpiredException()
        return Request.Builder()
            .url(url)
            .header("Cookie", cookies)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "es-AR,es;q=0.9")
    }

    /**
     * Validates session against /home and fetches lines/consumptions using
     * discovered API endpoints (or cached SPA data).
     * Never loops on 404/unknown API paths when /home itself is authenticated.
     */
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

        // 2. Try all discovered API URLs natively with OkHttp
        val discoveredUrls = sessionManager.getDiscoveredApiUrls()
        val parsedFromNetwork = mutableListOf<ClaroLine>()
        for (apiUrl in discoveredUrls) {
            try {
                val req = newRequest(apiUrl).build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val lines = parseFlexibleJson(body, now)
                        if (lines.isNotEmpty()) {
                            parsedFromNetwork.addAll(lines)
                        }
                    }
                }
            } catch (_: Exception) {
                // Ignore individual endpoint failures so we don't trigger a login loop
            }
        }

        if (parsedFromNetwork.isNotEmpty()) {
            return@withContext parsedFromNetwork.distinctBy { it.lineNumber }
        }

        // 3. Fallback to cached JSON captured from the SPA during login
        val cached = sessionManager.getCachedLinesJson()
        if (!cached.isNullOrBlank()) {
            val cachedLines = parseFlexibleJson(cached, now)
            if (cachedLines.isNotEmpty()) {
                return@withContext cachedLines.distinctBy { it.lineNumber }
            }
        }

        emptyList()
    }

    /**
     * Initiates a recharge for a specific line.
     */
    suspend fun rechargeLine(lineNumber: String, amountArs: Int): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("lineNumber", lineNumber)
                    put("amount", amountArs)
                }.toString()

                val req = newRequest("$BASE_URL/api/v1/recharge")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(req).execute().use { resp ->
                    val loc = resp.header("Location").orEmpty()
                    if (resp.code == 401 || (resp.isRedirect && (loc.contains("oauth2") || loc.contains("ingreso.claro")))) {
                        throw SessionExpiredException()
                    }
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Error ${resp.code} al iniciar recarga. Usá el botón web para completar la recarga.")
                    }
                    "Recarga de $$amountArs iniciada para $lineNumber"
                }
            }
        }

    fun parseFlexibleJson(rawJson: String, timestamp: String): List<ClaroLine> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return emptyList()

        return try {
            val array = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                root.optJSONArray("lines")
                    ?: root.optJSONArray("lineas")
                    ?: root.optJSONArray("accounts")
                    ?: root.optJSONArray("cuentas")
                    ?: root.optJSONArray("productos")
                    ?: root.optJSONArray("data")
                    ?: return emptyList()
            }
            parseLinesArray(array, timestamp)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseLinesArray(array: JSONArray, timestamp: String): List<ClaroLine> {
        val result = mutableListOf<ClaroLine>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val lineNumber = obj.optString("lineNumber")
                .ifBlank { obj.optString("numeroLinea") }
                .ifBlank { obj.optString("msisdn") }
                .ifBlank { obj.optString("linea") }
                .ifBlank { obj.optString("id") }

            if (lineNumber.isBlank()) continue

            val consumptions = mutableListOf<ConsumptionItem>()
            val cArr = obj.optJSONArray("consumptions")
                ?: obj.optJSONArray("consumos")
                ?: JSONArray()
            for (j in 0 until cArr.length()) {
                val c = cArr.optJSONObject(j) ?: continue
                val typeStr = c.optString("type").ifBlank { c.optString("tipo") }.uppercase()
                val type = when {
                    typeStr.contains("DATA") || typeStr.contains("DATO") || typeStr.contains("MEGA") || typeStr.contains("GIGA") -> ConsumptionType.DATA
                    typeStr.contains("MIN") || typeStr.contains("VOZ") -> ConsumptionType.MINUTES
                    typeStr.contains("SMS") -> ConsumptionType.SMS
                    else -> ConsumptionType.OTHER
                }
                consumptions.add(
                    ConsumptionItem(
                        label = c.optString("label").ifBlank { c.optString("nombre", "Consumo") },
                        usedText = c.optString("used").ifBlank { c.optString("usado", "") },
                        totalText = c.optString("total").ifBlank { c.optString("totalDisponible", "") },
                        remainingText = c.optString("remaining").ifBlank { c.optString("disponible", "") },
                        progress = c.optDouble("progress", c.optDouble("porcentaje", 0.0))
                            .toFloat()
                            .let { if (it > 1f) it / 100f else it }
                            .coerceIn(0f, 1f),
                        type = type
                    )
                )
            }

            val packs = mutableListOf<ActivePack>()
            val pArr = obj.optJSONArray("packs")
                ?: obj.optJSONArray("paquetes")
                ?: JSONArray()
            for (k in 0 until pArr.length()) {
                val p = pArr.optJSONObject(k) ?: continue
                packs.add(
                    ActivePack(
                        name = p.optString("name").ifBlank { p.optString("nombre", "Pack") },
                        remaining = p.optString("remaining").ifBlank { p.optString("disponible", "") },
                        expiresAt = p.optString("expiresAt").ifBlank { p.optString("fechaVencimiento", "") },
                        progress = p.optDouble("progress", p.optDouble("porcentaje", 0.0))
                            .toFloat()
                            .let { if (it > 1f) it / 100f else it }
                            .coerceIn(0f, 1f)
                    )
                )
            }

            result.add(
                ClaroLine(
                    lineNumber = lineNumber,
                    alias = obj.optString("alias").ifBlank { obj.optString("nombre", "Línea ${i + 1}") },
                    planName = obj.optString("planName").ifBlank { obj.optString("plan", "") },
                    balance = obj.optString("balance").ifBlank { obj.optString("saldo", "$0") },
                    status = obj.optString("status").ifBlank { obj.optString("estado", "Activa") },
                    consumptions = consumptions,
                    activePacks = packs,
                    lastUpdated = timestamp
                )
            )
        }
        return result
    }

    companion object {
        const val BASE_URL = "https://m-miclaro.claro.com.ar"
        const val HOME_URL = "$BASE_URL/home"
    }
}
