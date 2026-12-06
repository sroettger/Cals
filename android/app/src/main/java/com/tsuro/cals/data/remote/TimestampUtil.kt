package com.tsuro.cals.data.remote

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * Normalizes PostgreSQL / PostgREST `timestamptz` strings (`2026-12-06 14:05:01+00`,
 * `2026-12-06T14:05:01.123456+00:00`, etc.) into canonical ISO-8601 UTC so `Instant.parse`
 * succeeds across all Android ART versions.
 */
object TimestampUtil {
    private val SHORT_OFFSET_REGEX = Regex("([+-]\\d{2})$")

    fun normalizeIso(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return "1970-01-01T00:00:00Z"
        if (s.length > 10 && s[10] == ' ') {
            s = s.substring(0, 10) + 'T' + s.substring(11)
        }
        s = when {
            s.endsWith("+00:00") -> s.dropLast(6) + "Z"
            s.endsWith("-00:00") -> s.dropLast(6) + "Z"
            s.endsWith("+0000") -> s.dropLast(5) + "Z"
            s.endsWith("+00") -> s.dropLast(3) + "Z"
            s.endsWith("-00") -> s.dropLast(3) + "Z"
            else -> SHORT_OFFSET_REGEX.replace(s, "$1:00")
        }
        return s
    }

    fun parseEpochMillis(raw: String?, fallbackMs: Long = 0L): Long {
        if (raw.isNullOrBlank()) return fallbackMs
        val norm = normalizeIso(raw)
        return runCatching { Instant.parse(norm).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(norm).toInstant().toEpochMilli() }
            .getOrDefault(fallbackMs)
    }

    fun formatIsoUtc(epochMillis: Long): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMillis))
}
