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
     * Wist alle ingevulde dagen (ook de reservekopie van de oude opslag), zet de instellingen terug
     * naar de standaard en vergeet bij welk account de gegevens hoorden. Voor als je je account
     * verwijdert of uitlogt en dit apparaat leeg wilt hebben.
     */
    fun clearAll() {
        store.put(KEY_ENTRIES, "[]")
        store.put(KEY_ENTRIES_LEGACY, "[]")
        store.put(KEY_TOMBSTONES, "{}")
        saveSettings(Settings().normalized())
        setAccountOwner(null)
    }

    /** Staat er iets op dit apparaat dat bij iemand hoort: dagen, verwijderde dagen of eigen instellingen? */
    fun hasLocalData(): Boolean =
        loadEntries().isNotEmpty() || loadTombstones().isNotEmpty() || loadSettings().updatedAt > 0L

    /**
     * Het account waarmee de gegevens op dit apparaat zijn gesynchroniseerd, of null als ze nog bij
     * niemand horen (nooit gesynchroniseerd, of van vóór deze functie).
     */
    fun accountOwner(): AccountOwner? {
        val id = store.get(KEY_ACCOUNT_OWNER_ID)?.takeIf { it.isNotBlank() } ?: return null
        return AccountOwner(id, store.get(KEY_ACCOUNT_OWNER_EMAIL)?.takeIf { it.isNotBlank() })
    }

    fun setAccountOwner(owner: AccountOwner?) {
        store.put(KEY_ACCOUNT_OWNER_ID, owner?.userId.orEmpty())
        store.put(KEY_ACCOUNT_OWNER_EMAIL, owner?.email.orEmpty())
    }

    fun isSyncPromptDismissed(): Boolean = store.get(KEY_SYNC_PROMPT_DISMISSED) == "1"

    fun dismissSyncPrompt() = store.put(KEY_SYNC_PROMPT_DISMISSED, "1")

    fun lastInAppReminderDate(): String? = store.get(KEY_LAST_IN_APP_REMINDER)

    fun setLastInAppReminderDate(date: String) = store.put(KEY_LAST_IN_APP_REMINDER, date)

    private companion object {
        const val KEY_ENTRIES = "entries_v3"
        const val KEY_ENTRIES_LEGACY = "entries_v2"
        const val KEY_SETTINGS = "settings_v1"
        const val KEY_LAST_IN_APP_REMINDER = "last_in_app_reminder"
        const val KEY_TOMBSTONES = "tombstones_v1"
        const val KEY_SYNC_PROMPT_DISMISSED = "sync_prompt_dismissed"
        const val KEY_ACCOUNT_OWNER_ID = "account_owner_id"
        const val KEY_ACCOUNT_OWNER_EMAIL = "account_owner_email"
    }
}

/** Account (Supabase-gebruiker) waar de gegevens op dit apparaat bij horen. */
data class AccountOwner(val userId: String, val email: String?)
