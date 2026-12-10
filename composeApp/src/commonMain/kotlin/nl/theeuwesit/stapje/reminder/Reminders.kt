package nl.theeuwesit.stapje.reminder

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.Settings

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

    /** Plan (of annuleer) de dagelijkse herinnering volgens de instellingen. */
    fun apply(settings: Settings)

    /** Toon direct een melding (alleen gebruikt als [runsOnlyWhileOpen]). */
    fun showNow(title: String, body: String)

    /** Toestemmingsstatus opnieuw uitlezen. */
    fun refresh()

    /** Vandaag is ingevuld: eventuele openstaande melding weghalen. */
    fun onTodayCompleted() {}
}

object ReminderLogic {
    const val TITLE = "Hoe was je werkdag?"
    const val BODY = "Je hebt vandaag nog niet ingevuld. Het kost minder dan een minuut."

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

    fun needsReminder(date: LocalDate, settings: Settings, entries: Map<String, DayEntry>): Boolean =
        settings.reminderEnabled && isWorkday(date, settings) && !entries.containsKey(date.toString())

    fun isPastReminderTime(now: LocalDateTime, settings: Settings): Boolean =
        now.hour * 60 + now.minute >= settings.reminderHour * 60 + settings.reminderMinute
}
