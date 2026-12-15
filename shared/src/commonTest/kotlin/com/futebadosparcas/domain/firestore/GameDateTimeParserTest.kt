package com.futebadosparcas.domain.firestore

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GameDateTimeParserTest {

    @Test
    fun `normalizeDate normaliza formatos validos e rejeita datas invalidas`() {
        assertEquals("2026-12-20", GameDateTimeParser.normalizeDate("2026-12-20"))
        assertEquals("2026-05-07", GameDateTimeParser.normalizeDate(" 2026-5-7 "))
        assertEquals("2026-05-07", GameDateTimeParser.normalizeDate("2026/05/07"))

        assertNull(GameDateTimeParser.normalizeDate(""))
        assertNull(GameDateTimeParser.normalizeDate("2026-02-30"))
        assertNull(GameDateTimeParser.normalizeDate("20-12-2026"))
        assertNull(GameDateTimeParser.normalizeDate("invalida"))
    }

    @Test
    fun `normalizeTime normaliza formatos curtos e com h`() {
        assertEquals("20:00", GameDateTimeParser.normalizeTime("20:00"))
        assertEquals("08:05", GameDateTimeParser.normalizeTime("8:5"))
        assertEquals("20:30", GameDateTimeParser.normalizeTime("20h30"))
        assertEquals("09:00", GameDateTimeParser.normalizeTime(" 9h00 "))
        assertEquals("19:45", GameDateTimeParser.normalizeTime("19:45:00"))

        assertNull(GameDateTimeParser.normalizeTime(""))
        assertNull(GameDateTimeParser.normalizeTime("24:00"))
        assertNull(GameDateTimeParser.normalizeTime("19:60"))
        assertNull(GameDateTimeParser.normalizeTime("noon"))
    }

    @Test
    fun `parseEpochSeconds converte data e horario normalizados em epoch utc deterministico`() {
        val epoch = GameDateTimeParser.parseEpochSeconds(
            rawDate = "2026-12-20",
            rawTime = "8:05",
            timeZone = TimeZone.UTC
        )
        assertNotNull(epoch)
        // 2026-12-20T08:05:00Z = 1797753900
        assertEquals(1797753900L, epoch)

        assertNull(GameDateTimeParser.parseEpochSeconds("2026-02-30", "20:00", TimeZone.UTC))
        assertNull(GameDateTimeParser.parseEpochSeconds("2026-12-20", "99:00", TimeZone.UTC))
    }
}
