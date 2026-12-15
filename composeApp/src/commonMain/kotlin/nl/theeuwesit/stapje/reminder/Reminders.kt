package nl.theeuwesit.stapje.reminder

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPartReminder
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay

/** Platform-specifieke kant van herinneringen (Android: AlarmManager, web: browsermeldingen). */
interface ReminderController {
    /** Mag de app meldingen tonen? (State-backed, zodat Compose ververst.) */
    val permissionGranted: Boolean

    /** Kan de app (nog) om toestemming vragen? */
    val canRequestPermission: Boolean

    /** Uitleg voor de gebruiker als meldingen niet kunnen, of null. */
    val permissionNote: String?

    /** True op web: herinneringen werken alleen zolang de pagina open is. */
    val runsOnlyWhileOpen: Boolean

    fun requestPermission()

    /** Plan (of annuleer) de herinneringen per dagdeel volgens de instellingen. */
    fun apply(settings: Settings)

    /** Toon direct een melding (alleen gebruikt als [runsOnlyWhileOpen]). */
    fun showNow(title: String, body: String)

    /** Toestemmingsstatus opnieuw uitlezen. */
    fun refresh()

    /** Vandaag is (deels) ingevuld: eventuele openstaande melding weghalen. */
    fun onTodayCompleted() {}
}

/** De eerstvolgende herinnering: voor welk dagdeel, en of dat vandaag of morgen is. */
data class NextReminder(val time: TimeOfDay, val reminder: DayPartReminder, val tomorrow: Boolean)

object ReminderLogic {
    fun title(time: TimeOfDay): String = when (time) {
        TimeOfDay.OCHTEND -> "Hoe was je ochtend?"
        TimeOfDay.MIDDAG -> "Hoe was je middag?"
        TimeOfDay.AVOND -> "Hoe was je avond?"
    }

    fun body(time: TimeOfDay, todayStarted: Boolean): String =
        if (todayStarted) "Vul de cijfers voor de ${time.label.lowercase()} in. Het kost maar even."
        else "Je hebt vandaag nog niet ingevuld. Het kost minder dan een minuut."

    fun isWorkday(date: LocalDate, settings: Settings): Boolean =
        date.dayOfWeek.isoDayNumber in settings.workdays

    /** Hoeveel werkdagen terug het startscherm laat zien wat nog in te vullen is. */
    const val RECENT_WORKDAYS = 7

    /** De laatste [count] werkdagen vóór [today], nieuwste eerst. */
    fun recentWorkdays(today: LocalDate, settings: Settings, count: Int = RECENT_WORKDAYS): List<LocalDate> {
        if (settings.workdays.isEmpty()) return emptyList()
        return generateSequence(today.minus(1, DateTimeUnit.DAY)) { it.minus(1, DateTimeUnit.DAY) }
            .filter { isWorkday(it, settings) }
            .take(count)
            .toList()
    }

    /**
     * Is [time] op [date] nog niet ingevuld? Dat is zo als de dag helemaal leeg is, of als er
     * vragen zijn maar dit dagdeel nog geen cijfers heeft.
     */
    fun isDayPartMissing(date: LocalDate, time: TimeOfDay, settings: Settings, entries: Map<String, DayEntry>): Boolean {
        val entry = entries[date.toString()] ?: return true
        return settings.activeMetrics.isNotEmpty() && entry.scores[time].isNullOrEmpty()
    }

    fun needsReminder(date: LocalDate, time: TimeOfDay, settings: Settings, entries: Map<String, DayEntry>): Boolean =
        settings.reminderEnabled && settings.reminderFor(time).enabled && isWorkday(date, settings) &&
            isDayPartMissing(date, time, settings, entries)

    private fun enabledReminders(settings: Settings): List<Pair<TimeOfDay, DayPartReminder>> =
        if (!settings.reminderEnabled) emptyList()
        else TimeOfDay.entries.map { it to settings.reminderFor(it) }.filter { it.second.enabled }

    /** De eerste herinnering na [now] (vandaag of morgen), of null als ze allemaal uit staan. */
    fun nextReminder(now: LocalDateTime, settings: Settings): NextReminder? {
        val reminders = enabledReminders(settings).sortedBy { it.second.minuteOfDay }
        val current = now.hour * 60 + now.minute
        reminders.firstOrNull { it.second.minuteOfDay > current }
            ?.let { return NextReminder(it.first, it.second, tomorrow = false) }
        return reminders.firstOrNull()?.let { NextReminder(it.first, it.second, tomorrow = true) }
    }

    /** Het dagdeel waarvan het tijdstip vandaag het laatst is verstreken, of null. */
    fun latestDueReminder(now: LocalDateTime, settings: Settings): TimeOfDay? {
        val current = now.hour * 60 + now.minute
        return enabledReminders(settings)
            .filter { it.second.minuteOfDay <= current }
            .maxByOrNull { it.second.minuteOfDay }
            ?.first
    }
}
