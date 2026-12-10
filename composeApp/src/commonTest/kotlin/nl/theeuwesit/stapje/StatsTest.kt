package nl.theeuwesit.stapje

import kotlinx.datetime.LocalDate
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPart
import nl.theeuwesit.stapje.model.Stats
import nl.theeuwesit.stapje.model.TimeOfDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StatsTest {
    // Donderdag 10 december 2026; de week begint op maandag 7 december.
    private val today = LocalDate(2026, 12, 10)

    private fun day(date: String, hours: Double = 8.0, vararg scores: Pair<TimeOfDay, Int>) =
        date to DayEntry(
            date = date,
            dayPart = DayPart.HELE_DAG,
            hours = hours,
            scores = scores.associate { (t, v) -> t to mapOf("pain" to v) },
        )

    private val entries = mapOf(
        day("2026-12-08", 8.0, TimeOfDay.OCHTEND to 2, TimeOfDay.AVOND to 4),
        day("2026-12-09", 4.0, TimeOfDay.MIDDAG to 6),
        day("2026-12-01", 6.0, TimeOfDay.OCHTEND to 8),
        day("2026-11-20", 0.0),
    )

    @Test
    fun weekStartsOnMonday() {
        assertEquals(LocalDate(2026, 12, 7), Stats.weekStart(today))
        assertEquals(LocalDate(2026, 12, 7), Stats.weekStart(LocalDate(2026, 12, 13)))
    }

    @Test
    fun weeklyAveragesUseAllDayParts() {
        val weeks = Stats.weeklyAverages(entries, "pain", today, weeks = 3)
        assertEquals(listOf(LocalDate(2026, 11, 23), LocalDate(2026, 11, 30), LocalDate(2026, 12, 7)), weeks.map { it.date })
        assertNull(weeks[0].value)
        assertEquals(8.0, weeks[1].value)
        assertEquals(4.0, weeks[2].value) // (2 + 4 + 6) / 3
    }

    @Test
    fun dailyAndRollingAverages() {
        val daily = Stats.dailyAverages(entries, "pain", today, days = 3)
        assertEquals(listOf(3.0, 6.0, null), daily.map { it.value }) // 8, 9 en 10 december

        val rolling = Stats.rollingAverages(entries, "pain", today, days = 2, window = 7)
        // 9 dec: 3 t/m 9 dec -> 2, 4, 6 = 4,0. 10 dec: 4 t/m 10 dec -> hetzelfde.
        assertEquals(listOf(4.0, 4.0), rolling.map { it.value })
        // 8 dec kijkt terug tot 2 dec; 1 dec (8) valt erbuiten.
        assertEquals(3.0, Stats.rollingAverages(entries, "pain", LocalDate(2026, 12, 8), days = 1).single().value)
    }

    @Test
    fun hoursPerDayLeavesEmptyDaysOut() {
        val hours = Stats.hoursPerDay(entries, today, days = 3)
        assertEquals(listOf(8.0, 4.0, null), hours.map { it.value })
    }
}
