package nl.theeuwesit.stapje.ui

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPart
import nl.theeuwesit.stapje.model.Metric
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay
import kotlin.math.abs
import kotlin.math.roundToInt

val DAY_NAMES = listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag")
val DAY_SHORT = listOf("ma", "di", "wo", "do", "vr", "za", "zo")
private val MONTHS = listOf(
    "januari", "februari", "maart", "april", "mei", "juni",
    "juli", "augustus", "september", "oktober", "november", "december",
)

/** 8.0 -> "8", 7.5 -> "7,5" */
fun formatHours(hours: Double): String {
    val halves = (hours * 2).roundToInt()
    return if (halves % 2 == 0) "${halves / 2}" else "${halves / 2},5"
}

/** 4.25 -> "4,3" */
fun formatOneDecimal(value: Double): String {
    val tenths = (value * 10).roundToInt()
    val sign = if (tenths < 0) "-" else ""
    return "$sign${abs(tenths) / 10},${abs(tenths) % 10}"
}

fun formatTime(hour: Int, minute: Int): String =
    "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

/** "vrijdag 13 november" */
fun LocalDate.longLabel(): String =
    "${DAY_NAMES[dayOfWeek.isoDayNumber - 1]} $day ${MONTHS[month.number - 1]}"

/** "1 dec" */
fun LocalDate.shortLabel(): String = "$day ${MONTHS[month.number - 1].take(3)}"

/** "di 1 dec" */
fun LocalDate.shortDayLabel(): String = "${DAY_SHORT[dayOfWeek.isoDayNumber - 1]} ${shortLabel()}"

fun String.capitalized(): String = replaceFirstChar { it.uppercase() }

/** "Vandaag", "Gisteren" of "Woensdag 11 november" */
fun relativeLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Vandaag"
    today.minus(1, DateTimeUnit.DAY) -> "Gisteren"
    else -> date.longLabel().capitalized()
}

fun DayEntry.workSummary(settings: Settings): String = buildList {
    add(dayPart.label)
    if (dayPart != DayPart.NIET_GEWERKT) add("${formatHours(hours)} uur")
    if (activities.isNotEmpty()) {
        add(
            activities.joinToString(", ") { log ->
                val name = settings.activityName(log.activityId) ?: log.name
                log.hours?.let { "$name ${formatHours(it)} uur" } ?: name
            },
        )
    }
    if (restHours > 0) add("${formatHours(restHours)} uur gelegen")
}.joinToString(" · ")

/**
 * Metrieken met een score in [values], in de volgorde van de instellingen (actieve eerst, daarna
 * verwijderde). Scores van onbekende metrieken (bijv. nog niet gesynchroniseerd) worden overgeslagen.
 */
fun Settings.metricsIn(values: Collection<Map<String, Int>>): List<Metric> {
    val ids = values.flatMap { it.keys }.toSet()
    return (activeMetrics + allMetrics.filter { it.archived }).filter { it.id in ids }
}

fun Map<String, Int>.summary(settings: Settings): String =
    settings.metricsIn(listOf(this)).joinToString(" · ") { "${it.name} ${getValue(it.id)}" }

/** Eén regel per ingevuld dagdeel, bijv. "Ochtend: Pijn algemeen 3 · Rugpijn 2 · Energie 6". */
fun DayEntry.scoreSummary(settings: Settings): String =
    TimeOfDay.entries.mapNotNull { t ->
        scores[t]?.summary(settings)?.takeIf { it.isNotEmpty() }?.let { "${t.label}: $it" }
    }.joinToString("\n").ifEmpty { "Nog geen scores ingevuld" }
