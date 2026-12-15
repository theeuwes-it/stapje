package nl.theeuwesit.stapje.model

import kotlinx.serialization.Serializable
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Serializable
enum class DayPart(val label: String) {
    HELE_DAG("Hele dag"),
    OCHTEND("Ochtend"),
    MIDDAG("Middag"),
    NIET_GEWERKT("Niet gewerkt"),
}

/** Eén ingevulde dag. */
@Serializable
data class DayEntry(
    /** ISO-datum, bijv. 2026-11-13 */
    val date: String,
    val dayPart: DayPart,
    val hours: Double,
    /** Wat je gedaan hebt, met per activiteit (optioneel) uren en een omschrijving. */
    val activities: List<ActivityLog> = emptyList(),
    val note: String = "",
    /** Uren overdag gelegen of geslapen (rust), stappen van een half uur. */
    val restHours: Double = 0.0,
    /** Scores per dagdeel: metriek-id -> 0..10. Een dagdeel dat (nog) niet is ingevuld ontbreekt. */
    val scores: Map<TimeOfDay, Map<String, Int>> = emptyMap(),
    /** Laatste wijziging (ms sinds 1970), voor synchronisatie. */
    val updatedAt: Long = 0L,
)

/** Eén activiteit op een dag. */
@Serializable
data class ActivityLog(
    /** Verwijst naar [ActivityType.id]. */
    val activityId: String,
    /** Naam op het moment van invullen; gebruikt als de activiteit niet (meer) bekend is. */
    val name: String,
    /** Uren aan deze activiteit; null = niet ingevuld (bijv. dagen van vóór deze functie). */
    val hours: Double? = null,
    val description: String = "",
)

/** Dagdeel waarvoor je invult hoe het gaat. */
@Serializable
enum class TimeOfDay(val label: String) {
    OCHTEND("Ochtend"),
    MIDDAG("Middag"),
    AVOND("Avond"),
}

/** Herinnering voor één dagdeel: of hij aan staat en op welk tijdstip. */
@Serializable
data class DayPartReminder(
    val enabled: Boolean = true,
    val hour: Int,
    val minute: Int = 0,
) {
    val minuteOfDay: Int get() = hour * 60 + minute
}

/** Standaardtijdstippen: aan het eind van elk dagdeel. */
val DEFAULT_DAY_PART_REMINDERS: Map<TimeOfDay, DayPartReminder> = mapOf(
    TimeOfDay.OCHTEND to DayPartReminder(hour = 12),
    TimeOfDay.MIDDAG to DayPartReminder(hour = 17),
    TimeOfDay.AVOND to DayPartReminder(hour = 21),
)

/** Iets dat je per dagdeel met een cijfer van 0 t/m 10 bijhoudt, bijv. pijn of energie. */
@Serializable
data class Metric(
    val id: String,
    val name: String,
    /** Tekst bij 0, bijv. "geen pijn". */
    val lowLabel: String = "",
    /** Tekst bij 10, bijv. "ergst denkbaar". */
    val highLabel: String = "",
    /** Bepaalt de kleuren: bij pijn is hoog slecht, bij energie is hoog goed. */
    val highIsGood: Boolean = true,
    /** Verwijderd: niet meer in het formulier, maar oude scores blijven bewaard. */
    val archived: Boolean = false,
)

/** Een activiteit die je bij "Wat heb je gedaan?" kunt kiezen. */
@Serializable
data class ActivityType(
    val id: String,
    val name: String,
    /** Verwijderd: niet meer te kiezen, maar oude dagen houden hem. */
    val archived: Boolean = false,
)

@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.random().toString()

/** Vaste id's van de metrieken uit de eerste versie, zodat app en server hetzelfde migreren. */
object MetricIds {
    const val PAIN = "pain"
    const val BACK = "back"
    const val ENERGY = "energy"
    const val MOOD = "mood"
}

val DEFAULT_METRICS = listOf(
    Metric(MetricIds.PAIN, "Pijn algemeen", "geen pijn", "ergst denkbaar", highIsGood = false),
    Metric(MetricIds.BACK, "Rugpijn", "geen", "ergst denkbaar", highIsGood = false),
    Metric(MetricIds.ENERGY, "Energie", "leeg", "vol energie", highIsGood = true),
    Metric(MetricIds.MOOD, "Gevoel", "slecht", "heel goed", highIsGood = true),
)

/** Id van de activiteit waar het oude "Labwerk" naartoe is gemigreerd. */
const val LAB_ACTIVITY_ID = "lab"
const val LAB_ACTIVITY_NAME = "Labwerk"

/**
 * Id voor een activiteit uit de eerste versie (die alleen een naam had). Een zelf toegevoegde
 * activiteit "Labwerk" valt samen met de oude Labwerk-schakelaar.
 */
fun legacyActivityId(name: String): String =
    if (name.equals(LAB_ACTIVITY_NAME, ignoreCase = true)) LAB_ACTIVITY_ID else "legacy:$name"

val DEFAULT_ACTIVITIES = listOf(
    "Bureauwerk",
    "Overleg",
    "Schrijven",
    "Data-analyse",
    "Lezen",
    "Onderwijs",
    "Anders",
)

@Serializable
data class Settings(
    /** Hoofdschakelaar voor alle herinneringen. */
    val reminderEnabled: Boolean = true,
    /** Tijdstip van de enige herinnering uit oudere versies; nu gelijk aan die van de middag. */
    val reminderHour: Int = 17,
    val reminderMinute: Int = 0,
    /** Herinnering per dagdeel. null = nog niet gemigreerd; zie [normalized]. */
    val dayPartReminders: Map<TimeOfDay, DayPartReminder>? = null,
    /** ISO-dagnummers: 1 = maandag ... 7 = zondag */
    val workdays: List<Int> = listOf(1, 2, 3, 4, 5),
    val fullDayHours: Double = 8.0,
    /**
     * Namen van de actieve activiteiten. Alleen nog voor oudere app-versies (en om van te migreren);
     * de app zelf gebruikt [activityTypes].
     */
    val activities: List<String> = DEFAULT_ACTIVITIES,
    /** null = nog niet gemigreerd; zie [normalized]. */
    val activityTypes: List<ActivityType>? = null,
    /** null = nog niet gemigreerd; zie [normalized]. */
    val metrics: List<Metric>? = null,
    /** Laatste wijziging (ms sinds 1970), voor synchronisatie. */
    val updatedAt: Long = 0L,
) {
    val allActivityTypes: List<ActivityType> get() = activityTypes.orEmpty()
    val activeActivityTypes: List<ActivityType> get() = allActivityTypes.filter { !it.archived }
    val allMetrics: List<Metric> get() = metrics.orEmpty()
    val activeMetrics: List<Metric> get() = allMetrics.filter { !it.archived }

    fun reminderFor(time: TimeOfDay): DayPartReminder =
        dayPartReminders?.get(time) ?: DEFAULT_DAY_PART_REMINDERS.getValue(time)

    fun withReminder(time: TimeOfDay, reminder: DayPartReminder): Settings =
        copy(dayPartReminders = TimeOfDay.entries.associateWith { reminderFor(it) } + (time to reminder))

    fun activityName(id: String): String? = allActivityTypes.firstOrNull { it.id == id }?.name
    fun metric(id: String): Metric? = allMetrics.firstOrNull { it.id == id }

    /**
     * Vult ontbrekende velden van oudere versies aan: de oude activiteitnamen (plus Labwerk) worden
     * activiteiten met een vaste id, en zonder metrieken komen de vier standaardmetrieken.
     * Deterministisch, zodat elk apparaat hetzelfde resultaat krijgt.
     */
    fun normalized(): Settings {
        val types = activityTypes ?: buildList {
            activities.forEach { name ->
                val id = legacyActivityId(name)
                if (none { it.id == id }) add(ActivityType(id, name))
            }
            if (none { it.id == LAB_ACTIVITY_ID }) {
                add(ActivityType(LAB_ACTIVITY_ID, LAB_ACTIVITY_NAME))
            }
        }
        // De middag neemt het tijdstip over van de ene herinnering uit oudere versies.
        val reminders = TimeOfDay.entries.associateWith { time ->
            dayPartReminders?.get(time)
                ?: if (time == TimeOfDay.MIDDAG) DayPartReminder(hour = reminderHour, minute = reminderMinute)
                else DEFAULT_DAY_PART_REMINDERS.getValue(time)
        }
        val normalized = copy(activityTypes = types, metrics = metrics ?: DEFAULT_METRICS, dayPartReminders = reminders)
        return normalized.withLegacyFields()
    }

    /**
     * Houdt [activities] gelijk aan de actieve activiteiten, voor oudere app-versies. Labwerk hoort
     * daar niet bij: oudere versies hebben er een eigen schakelaar voor. Oudere versies kennen één
     * herinnering; die krijgt het tijdstip van de middag.
     */
    fun withLegacyFields(): Settings {
        val afternoon = reminderFor(TimeOfDay.MIDDAG)
        return copy(
            activities = activeActivityTypes.filter { it.id != LAB_ACTIVITY_ID }.map { it.name },
            reminderHour = afternoon.hour,
            reminderMinute = afternoon.minute,
        )
    }
}
