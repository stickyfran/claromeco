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
     * Fetches all linked lines and their consumptions/packs.
     * Detects 401/302 to login and throws SessionExpiredException.
     */
    suspend fun fetchLinesAndConsumptions(): List<ClaroLine> = withContext(Dispatchers.IO) {
        val now = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

        // 1. Validate session against /home or backend API
        val homeReq = newRequest("$BASE_URL/api/v1/lines").build()
        client.newCall(homeReq).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403 || resp.isRedirect) {
                val loc = resp.header("Location").orEmpty()
                if (resp.code == 401 || loc.contains("oauth2") || loc.contains("ingreso.claro")) {
                    throw SessionExpiredException()
                }
            }

            if (resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                if (body.trimStart().startsWith("{") || body.trimStart().startsWith("[")) {
                    return@withContext parseLinesJson(body, now)
                }
            }
        }

        // Fallback: fetch /home HTML and verify session is still valid
        val pageReq = newRequest("$BASE_URL/home").build()
        client.newCall(pageReq).execute().use { resp ->
            if (resp.code == 401 || resp.isRedirect) {
                throw SessionExpiredException()
            }
            val html = resp.body?.string().orEmpty()
            if (html.contains("ingreso.claro.com.ar") || html.contains("kc-form-login")) {
                throw SessionExpiredException()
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
                    if (resp.code == 401 || resp.isRedirect) {
                        throw SessionExpiredException()
                    }
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Error ${resp.code} al iniciar recarga")
                    }
                    "Recarga de $$amountArs iniciada para $lineNumber"
                }
            }
        }

    private fun parseLinesJson(rawJson: String, timestamp: String): List<ClaroLine> {
        val result = mutableListOf<ClaroLine>()
        val array = if (rawJson.trimStart().startsWith("[")) {
            JSONArray(rawJson)
        } else {
            JSONObject(rawJson).optJSONArray("lines") ?: JSONArray()
        }

        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val consumptions = mutableListOf<ConsumptionItem>()
            val cArr = obj.optJSONArray("consumptions") ?: JSONArray()
            for (j in 0 until cArr.length()) {
                val c = cArr.getJSONObject(j)
                val type = when (c.optString("type").uppercase()) {
                    "DATA" -> ConsumptionType.DATA
                    "MINUTES" -> ConsumptionType.MINUTES
                    "SMS" -> ConsumptionType.SMS
                    else -> ConsumptionType.OTHER
                }
                consumptions.add(
                    ConsumptionItem(
                        label = c.optString("label", "Consumo"),
                        usedText = c.optString("used", ""),
                        totalText = c.optString("total", ""),
                        remainingText = c.optString("remaining", ""),
                        progress = c.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f),
                        type = type
                    )
                )
            }

            val packs = mutableListOf<ActivePack>()
            val pArr = obj.optJSONArray("packs") ?: JSONArray()
            for (k in 0 until pArr.length()) {
                val p = pArr.getJSONObject(k)
                packs.add(
                    ActivePack(
                        name = p.optString("name", "Pack"),
                        remaining = p.optString("remaining", ""),
                        expiresAt = p.optString("expiresAt", ""),
                        progress = p.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f)
                    )
                )
            }

            result.add(
                ClaroLine(
                    lineNumber = obj.optString("lineNumber", ""),
                    alias = obj.optString("alias", "Línea ${i + 1}"),
                    planName = obj.optString("planName", ""),
                    balance = obj.optString("balance", "$0"),
                    status = obj.optString("status", "Activa"),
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
