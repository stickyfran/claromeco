package com.miclaro.manager.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.miclaro.manager.MainActivity
import com.miclaro.manager.ui.AlarmHelper
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/**
 * Battery-efficient periodic background sync using WorkManager:
 * - Runs every 4 hours only when network is connected and battery is not low.
 * - Fetches lightweight JSON values (skips heavy HTML pack catalog).
 * - Notifies when a line drops below 300 MB or when data / main combo expires within 1 day.
 */
class ClaroSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val sessionManager = SessionManager(applicationContext)
        if (!sessionManager.hasSession()) return Result.success()

        return try {
            val apiClient = ClaroApiClient(sessionManager)
            val lines = apiClient.fetchLinesAndConsumptions(forceCatalog = false)
            val primaryLine = sessionManager.getPrimaryPhoneLine()
            val targetLines = if (!primaryLine.isNullOrBlank()) {
                lines.filter { it.lineNumber == primaryLine }
            } else {
                lines
            }

            targetLines.forEach { line ->
                checkLowMegas(sessionManager, line)
                checkExpiringSoon(sessionManager, line)
            }
            Result.success()
        } catch (_: SessionExpiredException) {
            // Try silent 2-attempt headless auto-relogin in background without user interaction
            val relogged = HeadlessAuthHelper.tryAutoRelogin(applicationContext, sessionManager)
            if (relogged) {
                return try {
                    val refreshedLines = ClaroApiClient(sessionManager).fetchLinesAndConsumptions(forceCatalog = false)
                    val primaryLine = sessionManager.getPrimaryPhoneLine()
                    val targetLines = if (!primaryLine.isNullOrBlank()) {
                        refreshedLines.filter { it.lineNumber == primaryLine }
                    } else {
                        refreshedLines
                    }
                    targetLines.forEach { line ->
                        checkLowMegas(sessionManager, line)
                        checkExpiringSoon(sessionManager, line)
                    }
                    Result.success()
                } catch (_: Exception) {
                    Result.retry()
                }
            }

            val key = "session_expired"
            if (!sessionManager.wasNotifiedToday(key)) {
                sendNotification(
                    id = 9991,
                    title = "Sesión de Mi Claro vencida",
                    body = "Abrí la app para renovar la sesión."
                )
                sessionManager.markNotifiedToday(key)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun checkLowMegas(sessionManager: SessionManager, line: ClaroLine) {
        val accText = line.consumptions.firstOrNull { it.label == "Datos acumulados" }?.remainingText ?: return
        val mb = parseToMb(accText) ?: return
        if (mb in 1.0..299.9) {
            val key = "low_${line.lineNumber}"
            if (!sessionManager.wasNotifiedToday(key)) {
                sendNotification(
                    id = line.lineNumber.hashCode(),
                    title = "Pocos megas en ${line.alias}",
                    body = "Quedan $accText disponibles en la línea ${line.lineNumber}."
                )
                sessionManager.markNotifiedToday(key)
            }
        }
    }

    private fun checkExpiringSoon(sessionManager: SessionManager, line: ClaroLine) {
        line.activePacks.forEach { pack ->
            if (pack.isInactive) return@forEach
            val isMainOrData = !pack.name.contains("WhatsApp", true) && !pack.name.contains("SMS", true)
            if (!isMainOrData) return@forEach

            val expDate = AlarmHelper.parseExpirationDate(pack.expiresAt) ?: return@forEach
            val days = ChronoUnit.DAYS.between(LocalDate.now(), expDate)
            if (days in 0..1) {
                val key = "exp_${line.lineNumber}_${pack.name.hashCode()}"
                if (!sessionManager.wasNotifiedToday(key)) {
                    val whenText = if (days == 0L) "hoy" else "mañana"
                    sendNotification(
                        id = (line.lineNumber + pack.name).hashCode(),
                        title = "Vence $whenText en ${line.alias}",
                        body = "${pack.name} (${pack.remaining}) vence ${pack.expiresAt}."
                    )
                    sessionManager.markNotifiedToday(key)
                }
            }
        }
    }

    private fun parseToMb(text: String): Double? {
        val cleaned = text.trim().replace(",", ".")
        val num = Regex("""(\d+(?:\.\d+)?)""").find(cleaned)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        return when {
            cleaned.contains("GB", ignoreCase = true) -> num * 1024.0
            cleaned.contains("MB", ignoreCase = true) -> num
            else -> null
        }
    }

    private fun sendNotification(id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Alertas Mi Claro",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Avisos de megas bajos (<300 MB) y vencimientos próximos"
            }
            nm.createNotificationChannel(channel)
        }

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(id, notif)
    }

    companion object {
        private const val CHANNEL_ID = "miclaro_alerts"
        private const val WORK_NAME = "ClaroPeriodicSync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val req = PeriodicWorkRequestBuilder<ClaroSyncWorker>(4, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
