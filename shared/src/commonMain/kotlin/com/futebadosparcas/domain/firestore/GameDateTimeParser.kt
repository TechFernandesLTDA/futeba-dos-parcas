package com.futebadosparcas.domain.firestore

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * Normaliza e interpreta data (`yyyy-MM-dd`) e horário (`HH:mm`) de jogos em KMP,
 * evitando que formatos curtos (`8:00`, `20h00`, `2026-5-7`) produzam `dateTime` nulo
 * na criação de jogos (rejeitada pelas `firestore.rules`).
 */
object GameDateTimeParser {

    /** Retorna data normalizada `YYYY-MM-DD`, ou null se inválida. */
    fun normalizeDate(rawDate: String): String? {
        val parts = rawDate.trim().split("-", "/")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        return runCatching { LocalDate(year, month, day) }
            .getOrNull()
            ?.let {
                val m = it.monthNumber.toString().padStart(2, '0')
                val d = it.dayOfMonth.toString().padStart(2, '0')
                "${it.year}-$m-$d"
            }
    }

    /** Retorna horário normalizado `HH:mm`, ou null se inválido. */
    fun normalizeTime(rawTime: String): String? {
        val cleaned = rawTime.trim()
            .lowercase()
            .replace("h", ":")
            .trimEnd(':')
        val parts = cleaned.split(":")
        if (parts.size !in 2..3) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
    }

    /** Converte [rawDate] e [rawTime] para epoch seconds no [timeZone] informado, ou null. */
    fun parseEpochSeconds(
        rawDate: String,
        rawTime: String,
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): Long? {
        val date = normalizeDate(rawDate) ?: return null
        val time = normalizeTime(rawTime) ?: return null
        return runCatching {
            val ldt = LocalDateTime.parse("${date}T$time")
            ldt.toInstant(timeZone).epochSeconds
        }.getOrNull()
    }
}
