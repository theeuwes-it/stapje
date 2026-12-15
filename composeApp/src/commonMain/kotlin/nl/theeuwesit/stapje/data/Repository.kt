package nl.theeuwesit.stapje.data

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.LegacyDayEntry
import nl.theeuwesit.stapje.model.Settings

/** Simpele sleutel/waarde-opslag; per platform geïmplementeerd. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

class Repository(private val store: KeyValueStore) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val entryListSerializer = ListSerializer(DayEntry.serializer())
    private val legacyEntryListSerializer = ListSerializer(LegacyDayEntry.serializer())
    private val tombstoneSerializer = MapSerializer(String.serializer(), Long.serializer())

    fun loadEntries(): Map<String, DayEntry> {
        val raw = store.get(KEY_ENTRIES) ?: return migrateLegacyEntries()
        return runCatching { json.decodeFromString(entryListSerializer, raw) }
            .getOrDefault(emptyList())
            .associateBy { it.date }
    }

    /**
     * Eenmalig: dagen uit de vorige opslag (vaste scores, Labwerk apart) omzetten naar het nieuwe
     * formaat. De oude sleutel blijft ongewijzigd staan als reservekopie.
     */
    private fun migrateLegacyEntries(): Map<String, DayEntry> {
        val raw = store.get(KEY_ENTRIES_LEGACY) ?: return emptyMap()
        val legacy = runCatching { json.decodeFromString(legacyEntryListSerializer, raw) }.getOrNull()
            ?: return emptyMap() // Onleesbaar: niets overschrijven, zodat de oude gegevens bewaard blijven.
        val migrated = legacy.map { it.migrate() }
        saveEntries(migrated)
        return migrated.associateBy { it.date }
    }

    fun saveEntries(entries: Collection<DayEntry>) {
        store.put(KEY_ENTRIES, json.encodeToString(entryListSerializer, entries.sortedBy { it.date }))
    }

    fun loadSettings(): Settings {
        val raw = store.get(KEY_SETTINGS) ?: return Settings().normalized()
        return runCatching { json.decodeFromString(Settings.serializer(), raw) }.getOrDefault(Settings()).normalized()
    }

    fun saveSettings(settings: Settings) {
        store.put(KEY_SETTINGS, json.encodeToString(Settings.serializer(), settings))
    }

    /** Verwijderde dagen: datum -> tijdstip van verwijderen (ms). */
    fun loadTombstones(): Map<String, Long> {
        val raw = store.get(KEY_TOMBSTONES) ?: return emptyMap()
        return runCatching { json.decodeFromString(tombstoneSerializer, raw) }.getOrDefault(emptyMap())
    }

    fun saveTombstones(tombstones: Map<String, Long>) {
        store.put(KEY_TOMBSTONES, json.encodeToString(tombstoneSerializer, tombstones))
    }

    /**
     * Wist alle ingevulde dagen (ook de reservekopie van de oude opslag) en zet de instellingen terug
     * naar de standaard. Voor als je je account verwijdert en ook dit apparaat leeg wilt hebben.
     */
    fun clearAll() {
        store.put(KEY_ENTRIES, "[]")
        store.put(KEY_ENTRIES_LEGACY, "[]")
        store.put(KEY_TOMBSTONES, "{}")
        saveSettings(Settings().normalized())
    }

    fun isSyncPromptDismissed(): Boolean = store.get(KEY_SYNC_PROMPT_DISMISSED) == "1"

    fun dismissSyncPrompt() = store.put(KEY_SYNC_PROMPT_DISMISSED, "1")

    /** Laatst getoonde melding op web, als "datum:DAGDEEL" (oudere versies: alleen de datum). */
    fun lastInAppReminderKey(): String? = store.get(KEY_LAST_IN_APP_REMINDER)

    fun setLastInAppReminderKey(key: String) = store.put(KEY_LAST_IN_APP_REMINDER, key)

    private companion object {
        const val KEY_ENTRIES = "entries_v3"
        const val KEY_ENTRIES_LEGACY = "entries_v2"
        const val KEY_SETTINGS = "settings_v1"
        const val KEY_LAST_IN_APP_REMINDER = "last_in_app_reminder"
        const val KEY_TOMBSTONES = "tombstones_v1"
        const val KEY_SYNC_PROMPT_DISMISSED = "sync_prompt_dismissed"
    }
}
