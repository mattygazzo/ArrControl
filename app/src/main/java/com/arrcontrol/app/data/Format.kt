package com.arrcontrol.app.data

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Fmt {
    private val it = Locale.ITALIAN
    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", it)
    private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy", it)
    private val dateTimeFmt = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", it)

    fun bytes(b: Long?): String {
        if (b == null || b <= 0) return "—"
        val units = listOf("B", "KB", "MB", "GB", "TB", "PB")
        var v = b.toDouble(); var i = 0
        while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
        return if (i >= 2) String.format(it, "%.1f %s", v, units[i]) else String.format(it, "%.0f %s", v, units[i])
    }

    fun speed(b: Long): String = if (b <= 0) "0 B/s" else bytes(b) + "/s"

    fun speedParts(b: Long): Pair<String, String> {
        val s = speed(b); val idx = s.lastIndexOf(' ')
        return s.substring(0, idx) to s.substring(idx + 1)
    }

    fun eta(sec: Long): String = when {
        sec >= 8640000 || sec < 0 -> "∞"
        sec < 60 -> "$sec s"
        sec < 3600 -> "${sec / 60} min"
        sec < 86400 -> "${sec / 3600} h ${(sec % 3600) / 60} min"
        else -> "${sec / 86400} g"
    }

    fun parse(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull()
        ?: runCatching { java.time.LocalDate.parse(it.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant() }.getOrNull() }

    fun day(iso: String?): String = parse(iso)?.atZone(ZoneId.systemDefault())?.format(dayFmt)?.replaceFirstChar { c -> c.uppercase() } ?: "—"
    fun date(iso: String?): String = parse(iso)?.atZone(ZoneId.systemDefault())?.format(dateFmt) ?: "—"
    fun dateTime(iso: String?): String = parse(iso)?.atZone(ZoneId.systemDefault())?.format(dateTimeFmt) ?: "—"

    fun ago(iso: String?): String {
        val t = parse(iso) ?: return "—"
        val d = Duration.between(t, Instant.now())
        return when {
            d.isNegative -> "tra poco"
            d.toMinutes() < 1 -> "adesso"
            d.toMinutes() < 60 -> "${d.toMinutes()} min fa"
            d.toHours() < 24 -> "${d.toHours()} ${if (d.toHours() == 1L) "ora" else "ore"} fa"
            d.toDays() < 2 -> "ieri"
            d.toDays() < 30 -> "${d.toDays()} giorni fa"
            else -> date(iso)
        }
    }

    fun ageHours(h: Double?): String = when {
        h == null -> "—"
        h < 1 -> "${(h * 60).toInt()} min"
        h < 48 -> "${h.toInt()} h"
        else -> "${(h / 24).toInt()} g"
    }

    fun runtime(min: Int): String = if (min <= 0) "—" else "${min / 60}h ${"%02d".format(min % 60)}m"

    fun isFuture(iso: String?): Boolean = parse(iso)?.isAfter(Instant.now()) ?: true
}
