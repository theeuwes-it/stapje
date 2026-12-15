package nl.theeuwesit.stapje

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPart
import nl.theeuwesit.stapje.model.DayPartReminder
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay
import nl.theeuwesit.stapje.reminder.ReminderLogic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    private val settings = Settings().normalized()

    private fun at(hour: Int, minute: Int = 0) = LocalDateTime(2026, 12, 10, hour, minute)

    private fun entryWith(vararg times: TimeOfDay) = mapOf(
        today.toString() to DayEntry(
            date = today.toString(),
            dayPart = DayPart.HELE_DAG,
            hours = 8.0,
            scores = times.associateWith { mapOf("pain" to 3) },
        ),
    )

    @Test
    fun oldSingleReminderBecomesAfternoon() {
        val migrated = Settings(reminderHour = 16, reminderMinute = 30).normalized()
        assertEquals(DayPartReminder(hour = 16, minute = 30), migrated.reminderFor(TimeOfDay.MIDDAG))
        assertEquals(12, migrated.reminderFor(TimeOfDay.OCHTEND).hour)
        assertEquals(21, migrated.reminderFor(TimeOfDay.AVOND).hour)
    }

    @Test
    fun changingAfternoonKeepsLegacyTimeInStep() {
        val changed = settings.withReminder(TimeOfDay.MIDDAG, DayPartReminder(hour = 18, minute = 15)).withLegacyFields()
        assertEquals(18, changed.reminderHour)
        assertEquals(15, changed.reminderMinute)
    }

    @Test
    fun nextReminderPicksFirstLaterTimeOrTomorrow() {
        val morning = ReminderLogic.nextReminder(at(8), settings)!!
        assertEquals(TimeOfDay.OCHTEND, morning.time)
        assertFalse(morning.tomorrow)

        // Precies op het tijdstip telt als geweest: dan is de volgende aan de beurt.
        assertEquals(TimeOfDay.MIDDAG, ReminderLogic.nextReminder(at(12), settings)!!.time)

        val late = ReminderLogic.nextReminder(at(22), settings)!!
        assertEquals(TimeOfDay.OCHTEND, late.time)
        assertTrue(late.tomorrow)
    }

    @Test
    fun nextReminderSkipsDisabledParts() {
        val noMorning = settings.withReminder(TimeOfDay.OCHTEND, DayPartReminder(enabled = false, hour = 12))
        assertEquals(TimeOfDay.MIDDAG, ReminderLogic.nextReminder(at(8), noMorning)!!.time)
        assertEquals(TimeOfDay.MIDDAG, ReminderLogic.nextReminder(at(22), noMorning)!!.time)
        assertNull(ReminderLogic.nextReminder(at(8), settings.copy(reminderEnabled = false)))
    }

    @Test
    fun latestDueReminderIsTheMostRecentPastTime() {
        assertNull(ReminderLogic.latestDueReminder(at(11, 59), settings))
        assertEquals(TimeOfDay.OCHTEND, ReminderLogic.latestDueReminder(at(12), settings))
        assertEquals(TimeOfDay.AVOND, ReminderLogic.latestDueReminder(at(23), settings))
    }

    @Test
    fun remindsOnlyForPartsNotYetFilledIn() {
        assertTrue(ReminderLogic.needsReminder(today, TimeOfDay.OCHTEND, settings, emptyMap()))
        val morningDone = entryWith(TimeOfDay.OCHTEND)
        assertFalse(ReminderLogic.needsReminder(today, TimeOfDay.OCHTEND, settings, morningDone))
        assertTrue(ReminderLogic.needsReminder(today, TimeOfDay.MIDDAG, settings, morningDone))
    }

    @Test
    fun noReminderOnNonWorkdaysOrWhenSwitchedOff() {
        val saturday = LocalDate(2026, 12, 12)
        assertFalse(ReminderLogic.needsReminder(saturday, TimeOfDay.OCHTEND, settings, emptyMap()))
        val eveningOff = settings.withReminder(TimeOfDay.AVOND, DayPartReminder(enabled = false, hour = 21))
        assertFalse(ReminderLogic.needsReminder(today, TimeOfDay.AVOND, eveningOff, emptyMap()))
    }

    @Test
    fun withoutQuestionsAFilledInDayNeedsNoReminder() {
        val noMetrics = settings.copy(metrics = emptyList())
        assertFalse(ReminderLogic.needsReminder(today, TimeOfDay.AVOND, noMetrics, entryWith()))
    }
}
