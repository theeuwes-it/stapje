package nl.theeuwesit.stapje.sync

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.AuthConfig
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.serializer.KotlinXSerializer
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nl.theeuwesit.stapje.data.AccountOwner
import nl.theeuwesit.stapje.data.Repository
import nl.theeuwesit.stapje.model.ActivityLog
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPart
import nl.theeuwesit.stapje.model.Legacy
import nl.theeuwesit.stapje.model.LegacyScores
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay

fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

/** Eén gedeelde Supabase-client per proces. */
object Cloud {
    val isConfigured: Boolean = SupabaseConfig.URL.isNotBlank() && SupabaseConfig.PUBLISHABLE_KEY.isNotBlank()

    var client: SupabaseClient? = null
        private set

    /** Eén keer aanroepen bij het starten; [platformAuth] zet platform-specifieke opties (bijv. deeplink). */
    fun init(platformAuth: AuthConfig.() -> Unit = {}): SupabaseClient? {
        if (!isConfigured) return null
        client?.let { return it }
        return createSupabaseClient(SupabaseConfig.URL, SupabaseConfig.PUBLISHABLE_KEY) {
            // encodeDefaults: altijd alle kolommen meesturen, zodat een upsert niets oud laat staan.
            defaultSerializer = KotlinXSerializer(Json {
                encodeDefaults = true
                ignoreUnknownKeys = true
            })
            install(Auth) {
                flowType = FlowType.PKCE
                platformAuth()
            }
            install(Postgrest)
        }.also { client = it }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _loginError = MutableStateFlow<String?>(null)

    /** Foutmelding van de laatste terugkeer na inloggen, of null. */
    val loginError: StateFlow<String?> = _loginError

    fun clearLoginError() {
        _loginError.value = null
    }

    /**
     * Verwerkt de terugkeer na inloggen met Google (Android: stapje://login?code=...).
     * [params] zijn de query- en fragmentparameters van dat adres. Fouten komen in [loginError].
     */
    fun completeLogin(params: Map<String, String>) {
        val client = client ?: return
        _loginError.value = null
        val error = params["error_description"] ?: params["error"]
        val code = params["code"]
        when {
            error != null -> _loginError.value = "Inloggen is niet gelukt: $error"
            code == null -> _loginError.value =
                "Inloggen is niet gelukt: geen inlogcode ontvangen (parameters: ${params.keys.joinToString().ifEmpty { "geen" }})."
            else -> scope.launch {
                try {
                    client.auth.exchangeCodeForSession(code)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    _loginError.value = "Inloggen is niet gelukt: ${e.message ?: e::class.simpleName}"
                }
            }
        }
    }
}

/**
 * Eén rij in day_entries. [activityLog] en [metricScores] zijn de echte gegevens; de kolommen
 * activities, lab_* en scores vullen we ook, zodat oudere app-versies blijven werken.
 */
@Serializable
data class EntryRow(
    val date: String,
    @SerialName("day_part") val dayPart: DayPart? = null,
    val hours: Double? = null,
    @SerialName("activity_log") val activityLog: List<ActivityLog> = emptyList(),
    @SerialName("metric_scores") val metricScores: Map<TimeOfDay, Map<String, Int>> = emptyMap(),
    val note: String = "",
    @SerialName("rest_hours") val restHours: Double = 0.0,
    @SerialName("updated_at_ms") val updatedAtMs: Long,
    val deleted: Boolean = false,
    // Oude kolommen, voor oudere app-versies.
    val activities: List<String> = emptyList(),
    @SerialName("lab_work") val labWork: Boolean = false,
    @SerialName("lab_hours") val labHours: Double = 0.0,
    @SerialName("lab_description") val labDescription: String = "",
    val scores: Map<TimeOfDay, LegacyScores> = emptyMap(),
)

@Serializable
data class SettingsRow(
    val data: Settings,
    @SerialName("updated_at_ms") val updatedAtMs: Long,
)

private fun DayEntry.toRow(): EntryRow {
    val legacy = Legacy.fieldsOf(this)
    return EntryRow(
        date = date,
        dayPart = dayPart,
        hours = hours,
        activityLog = activities,
        metricScores = scores,
        note = note,
        restHours = restHours,
        updatedAtMs = updatedAt,
        deleted = false,
        activities = legacy.activities,
        labWork = legacy.labWork,
        labHours = legacy.labHours,
        labDescription = legacy.labDescription,
        scores = legacy.scores,
    )
}

private fun EntryRow.toEntry(): DayEntry? {
    // De servermigratie (en de trigger voor oudere app-versies) vult de nieuwe kolommen; valt dat
    // ooit weg, dan halen we de gegevens uit de oude kolommen.
    val hasLegacyActivities = activities.isNotEmpty() || labWork
    return DayEntry(
        date = date,
        dayPart = dayPart ?: return null,
        hours = hours ?: 0.0,
        activities = if (activityLog.isEmpty() && hasLegacyActivities) {
            Legacy.activities(activities, labWork, labHours, labDescription)
        } else {
            activityLog
        },
        note = note,
        restHours = restHours,
        scores = if (metricScores.isEmpty()) Legacy.scores(scores) else metricScores,
        updatedAt = updatedAtMs,
    )
}

/**
 * Tweerichtingssynchronisatie: per dag wint de nieuwste wijziging (op basis van updatedAt).
 * De dataset is klein (één rij per dag), dus we halen telkens alles op.
 */
object CloudSync {
    private const val ENTRIES = "day_entries"
    private const val SETTINGS = "user_settings"
    private const val ENTRY_COLUMNS =
        "date,day_part,hours,activity_log,metric_scores,note,rest_hours,updated_at_ms,deleted," +
            "activities,lab_work,lab_hours,lab_description,scores"

    private fun localRow(date: String, entries: Map<String, DayEntry>, tombstones: Map<String, Long>): EntryRow? {
        val entry = entries[date]
        val deletedAt = tombstones[date]
        return when {
            entry != null && (deletedAt == null || entry.updatedAt >= deletedAt) -> entry.toRow()
            deletedAt != null -> EntryRow(date = date, updatedAtMs = deletedAt, deleted = true)
            else -> null
        }
    }

    private fun localTime(date: String, entries: Map<String, DayEntry>, tombstones: Map<String, Long>): Long =
        maxOf(entries[date]?.updatedAt ?: -1L, tombstones[date] ?: -1L)

    /**
     * @return true als er lokaal iets veranderd is. Gooit een exception bij netwerk-/serverfouten, en
     *   [AccountMismatchException] (zonder iets te synchroniseren) als de gegevens op dit apparaat bij
     *   een ander account horen.
     */
    suspend fun sync(client: SupabaseClient, repo: Repository): Boolean {
        // 0. Horen de gegevens op dit apparaat bij het ingelogde account?
        val user = client.auth.currentUserOrNull() ?: throw IllegalStateException("Niet ingelogd")
        when (val decision = AccountBinding.decide(repo.accountOwner(), user.id, repo.hasLocalData())) {
            AccountBinding.Decision.Sync -> Unit
            AccountBinding.Decision.Adopt -> repo.setAccountOwner(AccountOwner(user.id, user.email))
            is AccountBinding.Decision.Conflict -> throw AccountMismatchException(decision.otherEmail)
        }

        // 1. Momentopname van lokaal en ophalen van de server.
        val entries = repo.loadEntries()
        val tombstones = repo.loadTombstones()
        val settings = repo.loadSettings()

        val remoteRows = client.from(ENTRIES).select(Columns.raw(ENTRY_COLUMNS)).decodeList<EntryRow>()
        val remoteByDate = remoteRows.associateBy { it.date }
        val remoteSettings = client.from(SETTINGS).select(Columns.raw("data,updated_at_ms"))
            .decodeList<SettingsRow>().firstOrNull()

        // 2. Lokale wijzigingen die nieuwer zijn dan de server: uploaden.
        val uploads = (entries.keys + tombstones.keys).mapNotNull { date ->
            val local = localRow(date, entries, tombstones) ?: return@mapNotNull null
            val remote = remoteByDate[date]
            local.takeIf { remote == null || it.updatedAtMs > remote.updatedAtMs }
        }
        if (uploads.isNotEmpty()) {
            client.from(ENTRIES).upsert(uploads) { onConflict = "user_id,date" }
        }
        if (remoteSettings == null || settings.updatedAt > remoteSettings.updatedAtMs) {
            client.from(SETTINGS).upsert(SettingsRow(settings, settings.updatedAt)) { onConflict = "user_id" }
        }

        // 3. Serverwijzigingen die nieuwer zijn: lokaal toepassen. Opnieuw inlezen, zodat een
        //    wijziging die tijdens het netwerkverkeer is opgeslagen niet verloren gaat.
        val freshEntries = repo.loadEntries().toMutableMap()
        val freshTombstones = repo.loadTombstones().toMutableMap()
        var changed = false
        for (row in remoteRows) {
            if (row.updatedAtMs <= localTime(row.date, freshEntries, freshTombstones)) continue
            if (row.deleted) {
                freshEntries.remove(row.date)
                freshTombstones[row.date] = row.updatedAtMs
                changed = true
            } else {
                val entry = row.toEntry() ?: continue
                freshEntries[row.date] = entry
                freshTombstones.remove(row.date)
                changed = true
            }
        }
        if (changed) {
            repo.saveEntries(freshEntries.values)
            repo.saveTombstones(freshTombstones)
        }

        val freshSettings = repo.loadSettings()
        if (remoteSettings != null && remoteSettings.updatedAtMs > freshSettings.updatedAt) {
            repo.saveSettings(remoteSettings.data.normalized().copy(updatedAt = remoteSettings.updatedAtMs))
            changed = true
        }
        return changed
    }
}
