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
 * Native OkHttp client using Mi Claro's real microfrontend backend endpoints:
 * - /marco/back/usuario/detalle (all linked lines)
 * - /marco/back/perfil?billNumber=<line>
 * - /myconsumption/back/producto/accumulatedData (header X-Mimo-Producto)
 * - /myconsumption/back/producto/packageConsumption (header X-Mimo-Producto)
 * - /myconsumption/back/producto/rechargeInformation (header X-Mimo-Producto, Operation: BALANCES_CREDITS)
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

        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        sessionManager.getBearerToken()?.let { bearer ->
            builder.header("Authorization", bearer)
        }
        return builder
    }

    private fun getJson(url: String, headers: Map<String, String> = emptyMap()): String? {
        return try {
            client.newCall(newRequest(url, headers).build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.isNotBlank()) {
                        sessionManager.saveCapturedPayload(url, body)
                        return body
                    }
                }
                null
            }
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

        // 2. Fetch user details (/marco/back/usuario/detalle) to get all linked lines
        val detalleJson = getJson("$BASE_URL/marco/back/usuario/detalle")
        val baseLines = mutableListOf<ClaroLine>()
        if (!detalleJson.isNullOrBlank()) {
            baseLines.addAll(parseRecursiveJson(detalleJson, now))
        }

        // Also check /marco/back/perfil and any captured payloads / DOM for any missing lines
        val perfilJson = getJson("$BASE_URL/marco/back/perfil")
        if (!perfilJson.isNullOrBlank()) {
            baseLines.addAll(parseRecursiveJson(perfilJson, now))
        }
        sessionManager.getCapturedPayloads().values.forEach { payload ->
            baseLines.addAll(parseRecursiveJson(payload, now))
        }
        val dom = sessionManager.getDomSnapshot().orEmpty()
        if (dom.isNotBlank()) {
            baseLines.addAll(parseLinesFromDomText(dom, now))
        }

        val uniqueLines = baseLines.distinctBy { it.lineNumber }
        if (uniqueLines.isEmpty()) {
            return@withContext emptyList()
        }

        // 3. For each line, query real consumption, packs, and balance endpoints
        uniqueLines.map { line ->
            val lineId = line.lineNumber
            val hdrs = mapOf("X-Mimo-Producto" to lineId)

            val accData = getJson("$BASE_URL/myconsumption/back/producto/accumulatedData", hdrs)
            val pkgCons = getJson(
                "$BASE_URL/myconsumption/back/producto/packageConsumption",
                hdrs + mapOf("packageType" to "INTERNET", "businessType" to "MOBILE")
            )
            val recInfo = getJson(
                "$BASE_URL/myconsumption/back/producto/rechargeInformation",
                hdrs + mapOf("Operation" to "BALANCES_CREDITS", "packageType" to "PREPAID")
            )
            val linePerfil = getJson("$BASE_URL/marco/back/perfil?billNumber=$lineId")

            enrichLine(line, linePerfil, accData, pkgCons, recInfo, now)
        }
    }

    private fun enrichLine(
        base: ClaroLine,
        perfilJson: String?,
        accDataJson: String?,
        pkgConsJson: String?,
        recInfoJson: String?,
        timestamp: String
    ): ClaroLine {
        val consumptions = base.consumptions.toMutableList()
        val packs = base.activePacks.toMutableList()
        var balance = base.balance
        var planName = base.planName
        var alias = base.alias

        if (!perfilJson.isNullOrBlank()) {
            try {
                val obj = JSONObject(perfilJson)
                val pPlan = obj.optString("planName").ifBlank { obj.optString("plan") }.ifBlank { obj.optString("nombrePlan") }
                if (pPlan.isNotBlank() && pPlan != "null") planName = pPlan
                val pAlias = obj.optString("alias").ifBlank { obj.optString("nombre") }
                if (pAlias.isNotBlank() && pAlias != "null") alias = pAlias
            } catch (_: Exception) {
            }
        }

        if (!recInfoJson.isNullOrBlank()) {
            extractBalanceFromJson(recInfoJson)?.let { balance = it }
        }

        if (!accDataJson.isNullOrBlank()) {
            consumptions.addAll(extractConsumptionsFromJson(accDataJson))
        }

        if (!pkgConsJson.isNullOrBlank()) {
            packs.addAll(extractPacksFromJson(pkgConsJson))
        }

        return base.copy(
            alias = alias,
            planName = planName,
            balance = balance,
            consumptions = consumptions.distinctBy { "${it.label}_${it.remainingText}" },
            activePacks = packs.distinctBy { "${it.name}_${it.expiresAt}" },
            lastUpdated = timestamp
        )
    }

    private fun extractBalanceFromJson(raw: String): String? {
        return try {
            val amountRegex = Regex("""(?:"balance"|"saldo"|"credit"|"monto"|"amount")\s*:\s*"?(\$?\s*\d+(?:[.,]\d+)?)"?""", RegexOption.IGNORE_CASE)
            val m = amountRegex.find(raw)
            m?.groupValues?.get(1)?.let { if (it.startsWith("$")) it else "$$it" }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractConsumptionsFromJson(raw: String): List<ConsumptionItem> {
        val list = mutableListOf<ConsumptionItem>()
        try {
            val root = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw)
            walkForConsumptions(root, list)
        } catch (_: Exception) {
        }
        return list
    }

    private fun walkForConsumptions(node: Any?, out: MutableList<ConsumptionItem>) {
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) walkForConsumptions(node.opt(i), out)
            is JSONObject -> {
                val rem = listOf("remaining", "disponible", "available", "cantidadDisponible", "saldo")
                    .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                val tot = listOf("total", "totalDisponible", "initial", "cantidadTotal", "cuota")
                    .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                val lbl = listOf("label", "nombre", "name", "descripcion", "description", "tipo")
                    .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() && it != "null" } }

                if (rem != null && lbl != null) {
                    val unit = node.optString("unidad").ifBlank { node.optString("unit") }
                    val remText = if (unit.isNotBlank() && !rem.contains(unit, true)) "$rem $unit" else rem
                    val totText = if (tot != null && unit.isNotBlank() && !tot.contains(unit, true)) "$tot $unit" else (tot ?: "")
                    val pct = computeProgress(rem, tot, node)
                    val upper = lbl.uppercase()
                    val type = when {
                        upper.contains("DATO") || upper.contains("INTERNET") || upper.contains("MB") || upper.contains("GB") -> ConsumptionType.DATA
                        upper.contains("MIN") || upper.contains("VOZ") || upper.contains("LLAM") -> ConsumptionType.MINUTES
                        upper.contains("SMS") -> ConsumptionType.SMS
                        else -> ConsumptionType.OTHER
                    }
                    out.add(
                        ConsumptionItem(
                            label = lbl,
                            usedText = "",
                            totalText = totText.ifBlank { remText },
                            remainingText = remText,
                            progress = pct,
                            type = type
                        )
                    )
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    walkForConsumptions(node.opt(keys.next()), out)
                }
            }
        }
    }

    private fun extractPacksFromJson(raw: String): List<ActivePack> {
        val list = mutableListOf<ActivePack>()
        try {
            val root = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw)
            walkForPacks(root, list)
        } catch (_: Exception) {
        }
        return list
    }

    private fun walkForPacks(node: Any?, out: MutableList<ActivePack>) {
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) walkForPacks(node.opt(i), out)
            is JSONObject -> {
                val exp = listOf("expiresAt", "fechaVencimiento", "vencimiento", "expirationDate", "endDate", "fechaFin")
                    .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                val name = listOf("name", "nombre", "descripcion", "packName", "producto")
                    .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                val rem = listOf("remaining", "disponible", "available", "cantidadDisponible")
                    .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() && it != "null" } } ?: ""
                val tot = listOf("total", "totalDisponible", "cantidadTotal")
                    .firstNotNullOfOrNull { k -> node.optString(k).takeIf { it.isNotBlank() && it != "null" } }

                if (name != null && exp != null) {
                    val unit = node.optString("unidad").ifBlank { node.optString("unit") }
                    val remText = if (rem.isNotBlank() && unit.isNotBlank() && !rem.contains(unit, true)) "$rem $unit" else rem
                    out.add(
                        ActivePack(
                            name = name,
                            remaining = remText.ifBlank { "Activo" },
                            expiresAt = exp,
                            progress = computeProgress(rem, tot, node)
                        )
                    )
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    walkForPacks(node.opt(keys.next()), out)
                }
            }
        }
    }

    private fun computeProgress(rem: String, tot: String?, node: JSONObject): Float {
        val explicit = node.optDouble("progress", node.optDouble("porcentaje", -1.0))
        if (explicit >= 0.0) {
            return (if (explicit > 1.0) explicit / 100.0 else explicit).toFloat().coerceIn(0f, 1f)
        }
        val rVal = rem.replace(",", ".").filter { it.isDigit() || it == '.' }.toFloatOrNull()
        val tVal = tot?.replace(",", ".")?.filter { it.isDigit() || it == '.' }?.toFloatOrNull()
        if (rVal != null && tVal != null && tVal > 0f) {
            return (rVal / tVal).coerceIn(0f, 1f)
        }
        return 0.5f
    }

    fun getDiagnosticSummary(): String {
        val urls = sessionManager.getDiscoveredApiUrls()
        val payloads = sessionManager.getCapturedPayloads()
        val dom = sessionManager.getDomSnapshot().orEmpty()
        return buildString {
            appendLine("Cookies: ${if (sessionManager.hasSession()) "OK" else "Faltan"}")
            appendLine("Bearer: ${if (sessionManager.getBearerToken() != null) "Sí" else "No"}")
            appendLine("URLs (${urls.size}):")
            urls.take(15).forEach { appendLine(" - $it") }
            appendLine()
            appendLine("Payloads (${payloads.size}):")
            payloads.entries.take(6).forEach { (u, b) ->
                appendLine("* $u -> ${b.take(300)}")
            }
            appendLine()
            appendLine("DOM (${dom.length} chars):")
            appendLine(dom.take(500))
        }
    }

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
                        throw IllegalStateException("Usá el botón Packs / Recarga Web (simple.claro.com.ar) para completar el pago.")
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
            "billNumber", "cellularNumber", "lineNumber", "numeroLinea",
            "nroLinea", "msisdn", "linea", "telefono", "phoneNumber", "subscriberId"
        ).firstNotNullOfOrNull { key ->
            obj.optString(key).takeIf { it.isNotBlank() && it != "null" }
        } ?: return null

        val digits = rawLine.filter { it.isDigit() }
        if (digits.length < 8) return null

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
            consumptions = emptyList(),
            activePacks = emptyList(),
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
                planName = "Detectada desde Mi Claro",
                balance = "Consultar",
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
        const val PACKS_URL = "https://simple.claro.com.ar/inicio/login/miclaro"
    }
}
