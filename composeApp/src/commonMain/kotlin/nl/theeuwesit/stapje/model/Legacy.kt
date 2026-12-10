package nl.theeuwesit.stapje.model

import kotlinx.serialization.Serializable

/**
 * Gegevens zoals de eerste versie ze bewaarde: vaste scores en activiteiten zonder uren, met een
 * aparte Labwerk-schakelaar. Gebruikt om lokaal te migreren en om oudere app-versies te blijven
 * bedienen via de oude kolommen op de server.
 *
 * Dezelfde omzetting staat in SQL in supabase/migrations/20261210000000_custom_metrics_activities.sql;
 * houd die twee gelijk.
 */
@Serializable
data class LegacyScores(
    val painOverall: Int,
    val backPain: Int,
    val energy: Int,
    val mood: Int,
)

@Serializable
data class LegacyDayEntry(
    val date: String,
    val dayPart: DayPart,
    val hours: Double,
    val activities: List<String> = emptyList(),
    val labWork: Boolean = false,
    val labHours: Double = 0.0,
    val labDescription: String = "",
    val note: String = "",
    val restHours: Double = 0.0,
    val scores: Map<TimeOfDay, LegacyScores> = emptyMap(),
    val updatedAt: Long = 0L,
) {
    fun migrate(): DayEntry = DayEntry(
        date = date,
        dayPart = dayPart,
        hours = hours,
        activities = Legacy.activities(activities, labWork, labHours, labDescription),
        note = note,
        restHours = restHours,
        scores = Legacy.scores(scores),
        updatedAt = updatedAt,
    )
}

/** De oude velden, afgeleid van een nieuwe [DayEntry]. */
data class LegacyFields(
    val activities: List<String>,
    val labWork: Boolean,
    val labHours: Double,
    val labDescription: String,
    val scores: Map<TimeOfDay, LegacyScores>,
)

object Legacy {
    fun activities(names: List<String>, labWork: Boolean, labHours: Double, labDescription: String): List<ActivityLog> {
        val logs = names.map { ActivityLog(legacyActivityId(it), it) }.distinctBy { it.activityId }
        if (!labWork) return logs
        return logs.filter { it.activityId != LAB_ACTIVITY_ID } +
            ActivityLog(LAB_ACTIVITY_ID, LAB_ACTIVITY_NAME, labHours, labDescription)
    }

    fun scores(scores: Map<TimeOfDay, LegacyScores>): Map<TimeOfDay, Map<String, Int>> =
        scores.mapValues { (_, s) ->
            mapOf(
                MetricIds.PAIN to s.painOverall,
                MetricIds.BACK to s.backPain,
                MetricIds.ENERGY to s.energy,
                MetricIds.MOOD to s.mood,
            )
        }

    fun fieldsOf(entry: DayEntry): LegacyFields {
        val lab = entry.activities.firstOrNull { it.activityId == LAB_ACTIVITY_ID }
        return LegacyFields(
            activities = entry.activities.filter { it.activityId != LAB_ACTIVITY_ID }.map { it.name },
            labWork = lab != null,
            labHours = lab?.hours ?: 0.0,
            labDescription = lab?.description ?: "",
            // Oudere versies kunnen alleen een dagdeel lezen waarin alle vier de oude scores staan.
            scores = entry.scores.mapNotNull { (time, values) ->
                LegacyScores(
                    painOverall = values[MetricIds.PAIN] ?: return@mapNotNull null,
                    backPain = values[MetricIds.BACK] ?: return@mapNotNull null,
                    energy = values[MetricIds.ENERGY] ?: return@mapNotNull null,
                    mood = values[MetricIds.MOOD] ?: return@mapNotNull null,
                ).let { time to it }
            }.toMap(),
        )
    }
}
