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
 * Native OkHttp client that reuses the cookies & Bearer token captured from WebView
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
        val builder = Request.Builder()
            .url(url)
            .header("Cookie", cookies)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "es-AR,es;q=0.9")

        sessionManager.getBearerToken()?.let { bearer ->
            builder.header("Authorization", bearer)
        }
        return builder
    }

    /**
     * Validates session against /home and fetches lines/consumptions using
     * discovered API endpoints (or cached SPA payloads / DOM snapshot).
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

        // 2. Always query known Mi Claro backend endpoints + any discovered API URLs
        val candidateUrls = LinkedHashSet<String>().apply {
            add("$BASE_URL/marco/back/perfil")
            add("$BASE_URL/marco/back/usuario/detalle")
            addAll(sessionManager.getDiscoveredApiUrls())
        }
        val parsedFromNetwork = mutableListOf<ClaroLine>()
        for (apiUrl in candidateUrls) {
            try {
                val req = newRequest(apiUrl).build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            sessionManager.saveCapturedPayload(apiUrl, body)
                            parsedFromNetwork.addAll(parseRecursiveJson(body, now))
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

        // 3. Fallback to all cached payloads captured from the SPA during login
        val parsedFromCache = mutableListOf<ClaroLine>()
        sessionManager.getCapturedPayloads().values.forEach { payload ->
            parsedFromCache.addAll(parseRecursiveJson(payload, now))
        }
        if (parsedFromCache.isNotEmpty()) {
            return@withContext parsedFromCache.distinctBy { it.lineNumber }
        }

        // 4. Fallback to DOM text snapshot if SPA rendered lines without JSON XHR capture
        val dom = sessionManager.getDomSnapshot().orEmpty()
        if (dom.isNotBlank()) {
            val domLines = parseLinesFromDomText(dom, now)
            if (domLines.isNotEmpty()) {
                return@withContext domLines
            }
        }

        emptyList()
    }

    fun getDiagnosticSummary(): String {
        val urls = sessionManager.getDiscoveredApiUrls()
        val payloads = sessionManager.getCapturedPayloads()
        val dom = sessionManager.getDomSnapshot().orEmpty()
        return buildString {
            appendLine("Cookies: ${if (sessionManager.hasSession()) "OK" else "Faltan"}")
            appendLine("Bearer: ${if (sessionManager.getBearerToken() != null) "Sí" else "No"}")
            appendLine("URLs capturadas (${urls.size}):")
            urls.take(15).forEach { appendLine(" - $it") }
            appendLine()
            appendLine("Payloads (${payloads.size}):")
            payloads.entries.take(5).forEach { (u, b) ->
                appendLine("* $u -> ${b.take(250)}")
            }
            appendLine()
            appendLine("DOM (${dom.length} chars):")
            appendLine(dom.take(600))
        }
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

    fun parseRecursiveJson(rawJson: String, timestamp: String): List<ClaroLine> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return emptyList()

        val found = mutableListOf<ClaroLine>()
        try {
            if (trimmed.startsWith("[")) {
                walkJsonArray(JSONArray(trimmed), timestamp, found)
            } else {
                walkJsonObject(JSONObject(trimmed), timestamp, found)
            }
        } catch (_: Exception) {
        }
        return found.distinctBy { it.lineNumber }
    }

    private fun walkJsonObject(obj: JSONObject, timestamp: String, out: MutableList<ClaroLine>) {
        extractLineFromObject(obj, timestamp)?.let { out.add(it) }
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            when (val v = obj.opt(k)) {
                is JSONObject -> walkJsonObject(v, timestamp, out)
                is JSONArray -> walkJsonArray(v, timestamp, out)
            }
        }
    }

    private fun walkJsonArray(arr: JSONArray, timestamp: String, out: MutableList<ClaroLine>) {
        for (i in 0 until arr.length()) {
            when (val v = arr.opt(i)) {
                is JSONObject -> walkJsonObject(v, timestamp, out)
                is JSONArray -> walkJsonArray(v, timestamp, out)
            }
        }
    }

    private fun extractLineFromObject(obj: JSONObject, timestamp: String): ClaroLine? {
        val rawLine = listOf(
            "lineNumber", "numeroLinea", "nroLinea", "msisdn",
            "linea", "telefono", "phoneNumber", "subscriberId"
        ).firstNotNullOfOrNull { key ->
            obj.optString(key).takeIf { it.isNotBlank() && it != "null" }
        } ?: return null

        val digits = rawLine.filter { it.isDigit() }
        if (digits.length < 8) return null

        val consumptions = mutableListOf<ConsumptionItem>()
        val cArr = obj.optJSONArray("consumptions")
            ?: obj.optJSONArray("consumos")
            ?: obj.optJSONArray("balances")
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

        val alias = listOf("alias", "nombre", "name", "descripcion")
            .firstNotNullOfOrNull { k -> obj.optString(k).takeIf { it.isNotBlank() && it != "null" } }
            ?: "Línea $digits"

        val plan = listOf("planName", "plan", "nombrePlan", "oferta")
            .firstNotNullOfOrNull { k -> obj.optString(k).takeIf { it.isNotBlank() && it != "null" } }
            ?: ""

        val balance = listOf("balance", "saldo", "saldoDisponible", "credito")
            .firstNotNullOfOrNull { k -> obj.optString(k).takeIf { it.isNotBlank() && it != "null" } }
            ?: "$0"

        return ClaroLine(
            lineNumber = digits,
            alias = alias,
            planName = plan,
            balance = balance,
            status = obj.optString("status").ifBlank { obj.optString("estado", "Activa") },
            consumptions = consumptions,
            activePacks = packs,
            lastUpdated = timestamp
        )
    }

    private fun parseLinesFromDomText(domText: String, timestamp: String): List<ClaroLine> {
        val phoneRegex = Regex("""\b(?:54)?(?:9)?(11\d{8}|[23]\d{9})\b""")
        val matches = phoneRegex.findAll(domText.replace("-", "").replace(" ", ""))
            .map { it.groupValues[1] }
            .distinct()
            .toList()

        return matches.mapIndexed { idx, num ->
            ClaroLine(
                lineNumber = num,
                alias = "Línea ${idx + 1}",
                planName = "Detectada desde Mi Claro Web",
                balance = "Ver en web",
                status = "Activa",
                consumptions = emptyList(),
                activePacks = emptyList(),
                lastUpdated = timestamp
            )
        }
    }

    companion object {
        const val BASE_URL = "https://m-miclaro.claro.com.ar"
        const val HOME_URL = "$BASE_URL/home"
    }
}
