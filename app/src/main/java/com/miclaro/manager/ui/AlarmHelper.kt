package com.miclaro.manager.ui

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.widget.Toast
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object AlarmHelper {

    fun parseExpirationDate(raw: String): LocalDate? {
        if (raw.isBlank()) return null
        val datePart = raw.trim().substringBefore(" ").take(10)
        val formatters = listOf(
            DateTimeFormatter.ofPattern("dd/MM/yy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd")
        )
        for (fmt in formatters) {
            try {
                return LocalDate.parse(datePart, fmt)
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun openClockAlarm(context: Context, title: String, rawExpiration: String) {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_MESSAGE, "$title (Vence $rawExpiration)")
            putExtra(AlarmClock.EXTRA_HOUR, 9)
            putExtra(AlarmClock.EXTRA_MINUTES, 0)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No se encontró app de Reloj para crear la alarma", Toast.LENGTH_SHORT).show()
        }
    }

    fun openCalendarReminder(context: Context, title: String, rawExpiration: String) {
        val date = parseExpirationDate(rawExpiration) ?: LocalDate.now()
        val remindDate = if (date.isAfter(LocalDate.now())) date.minusDays(1) else date
        val startMillis = LocalDateTime.of(remindDate, LocalTime.of(9, 0))
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, "Vence Claro: $title")
            putExtra(CalendarContract.Events.DESCRIPTION, "Recordatorio automático de Mi Claro Manager. Vencimiento: $rawExpiration")
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMillis + 30 * 60 * 1000L)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No se encontró app de Calendario", Toast.LENGTH_SHORT).show()
        }
    }
}
