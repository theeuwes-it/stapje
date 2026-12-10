package nl.theeuwesit.stapje

import kotlinx.datetime.LocalDate
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.reminder.ReminderLogic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReminderLogicTest {
    // Donderdag 10 december 2026.
    private val today = LocalDate(2026, 12, 10)

    @Test
    fun lastSevenWorkdaysSkipWeekend() {
        val days = ReminderLogic.recentWorkdays(today, Settings(workdays = listOf(1, 2, 3, 4, 5)))
        assertEquals(
            listOf("2026-12-09", "2026-12-08", "2026-12-07", "2026-12-04", "2026-12-03", "2026-12-02", "2026-12-01"),
            days.map { it.toString() },
        )
    }

    @Test
    fun fewWorkdaysReachFurtherBack() {
        // Alleen maandag en woensdag: 7 werkdagen beslaan dan ruim drie weken.
        val days = ReminderLogic.recentWorkdays(today, Settings(workdays = listOf(1, 3)))
        assertEquals(7, days.size)
        assertEquals("2026-12-09", days.first().toString())
        assertEquals("2026-11-18", days.last().toString())
    }

    @Test
    fun noWorkdaysMeansNothingToFillIn() {
        assertTrue(ReminderLogic.recentWorkdays(today, Settings(workdays = emptyList())).isEmpty())
    }
}
