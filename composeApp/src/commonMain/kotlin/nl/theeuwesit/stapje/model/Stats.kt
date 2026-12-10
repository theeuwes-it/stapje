package nl.theeuwesit.stapje.model

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Eén waarde op een datum (een dag, of de maandag van een week); null = geen gegevens. */
data class Point(val date: LocalDate, val value: Double?)

/** Berekeningen voor de grafieken op het startscherm. Gemiddelden nemen alle ingevulde dagdelen mee. */
object Stats {
    fun weekStart(date: LocalDate): LocalDate = date.minus(date.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)

    private fun scoresOn(entries: Map<String, DayEntry>, date: LocalDate, metricId: String): List<Int> =
        entries[date.toString()]?.scores?.values?.mapNotNull { it[metricId] }.orEmpty()

    /** Gemiddelde van de dagdelen op één dag. */
    fun dayAverage(entries: Map<String, DayEntry>, date: LocalDate, metricId: String): Double? =
        scoresOn(entries, date, metricId).takeIf { it.isNotEmpty() }?.average()

    /** Weekgemiddelden van de laatste [weeks] weken (maandag t/m zondag), oudste eerst; de laatste is deze week. */
    fun weeklyAverages(entries: Map<String, DayEntry>, metricId: String, today: LocalDate, weeks: Int = 6): List<Point> {
        val thisWeek = weekStart(today)
        return (weeks - 1 downTo 0).map { back ->
            val start = thisWeek.minus(back * 7, DateTimeUnit.DAY)
            val values = (0..6).flatMap { scoresOn(entries, start.plus(it, DateTimeUnit.DAY), metricId) }
            Point(start, values.takeIf { it.isNotEmpty() }?.average())
        }
    }

    /** De laatste [days] dagen t/m vandaag, oudste eerst. */
    fun lastDays(today: LocalDate, days: Int): List<LocalDate> =
        (days - 1 downTo 0).map { today.minus(it, DateTimeUnit.DAY) }

    /** Daggemiddelden van de laatste [days] dagen, oudste eerst. */
    fun dailyAverages(entries: Map<String, DayEntry>, metricId: String, today: LocalDate, days: Int = 30): List<Point> =
        lastDays(today, days).map { Point(it, dayAverage(entries, it, metricId)) }

    /**
     * Gemiddelde over de [window] dagen t/m elke dag (alle dagdelen in die periode), oudste eerst.
     * Ook de eerste dagen van de reeks kijken [window] dagen terug. Null als er in die periode niets is ingevuld.
     */
    fun rollingAverages(
        entries: Map<String, DayEntry>,
        metricId: String,
        today: LocalDate,
        days: Int = 30,
        window: Int = 7,
    ): List<Point> = lastDays(today, days).map { day ->
        val values = (0 until window).flatMap { scoresOn(entries, day.minus(it, DateTimeUnit.DAY), metricId) }
        Point(day, values.takeIf { it.isNotEmpty() }?.average())
    }

    /** Gewerkte uren per dag; null = dag niet ingevuld. */
    fun hoursPerDay(entries: Map<String, DayEntry>, today: LocalDate, days: Int = 30): List<Point> =
        lastDays(today, days).map { Point(it, entries[it.toString()]?.hours) }
}
