package nl.theeuwesit.stapje

import nl.theeuwesit.stapje.data.KeyValueStore
import nl.theeuwesit.stapje.data.Repository
import nl.theeuwesit.stapje.model.ActivityLog
import nl.theeuwesit.stapje.model.ActivityType
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPart
import nl.theeuwesit.stapje.model.DEFAULT_METRICS
import nl.theeuwesit.stapje.model.LAB_ACTIVITY_ID
import nl.theeuwesit.stapje.model.Legacy
import nl.theeuwesit.stapje.model.LegacyScores
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class MemoryStore(val map: MutableMap<String, String> = mutableMapOf()) : KeyValueStore {
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String) {
        map[key] = value
    }
}

class MigrationTest {
    // Zoals de vorige versie het in entries_v2 opsloeg.
    private val legacyJson = """
        [{"date":"2026-12-01","dayPart":"HELE_DAG","hours":8.0,"activities":["Bureauwerk","Overleg"],
          "labWork":true,"labHours":2.0,"labDescription":"pipetteren","note":"n1","restHours":1.5,
          "scores":{"OCHTEND":{"painOverall":3,"backPain":2,"energy":6,"mood":7}},"updatedAt":100},
         {"date":"2026-12-02","dayPart":"NIET_GEWERKT","hours":0.0,"activities":[],"labWork":false,
          "labHours":0.0,"labDescription":"","note":"","restHours":0.0,"scores":{},"updatedAt":200}]
    """.trimIndent()

    @Test
    fun migratesLegacyEntriesAndKeepsBackup() {
        val store = MemoryStore(mutableMapOf("entries_v2" to legacyJson))
        val entries = Repository(store).loadEntries()

        val day = entries.getValue("2026-12-01")
        assertEquals(
            listOf(
                ActivityLog("legacy:Bureauwerk", "Bureauwerk"),
                ActivityLog("legacy:Overleg", "Overleg"),
                ActivityLog(LAB_ACTIVITY_ID, "Labwerk", 2.0, "pipetteren"),
            ),
            day.activities,
        )
        assertEquals(mapOf(TimeOfDay.OCHTEND to mapOf("pain" to 3, "back" to 2, "energy" to 6, "mood" to 7)), day.scores)
        assertEquals("n1", day.note)
        assertEquals(1.5, day.restHours)
        assertEquals(100L, day.updatedAt)
        assertTrue(entries.getValue("2026-12-02").activities.isEmpty())

        // Opgeslagen in het nieuwe formaat; het oude blijft als reservekopie staan.
        assertEquals(legacyJson, store.map["entries_v2"])
        assertTrue(store.map.containsKey("entries_v3"))
        assertEquals(entries, Repository(store).loadEntries())
    }

    @Test
    fun clearAllRemovesEntriesBackupAndCustomSettings() {
        val store = MemoryStore(mutableMapOf("entries_v2" to legacyJson))
        val repo = Repository(store)
        repo.loadEntries() // migreert naar entries_v3
        repo.saveTombstones(mapOf("2026-11-30" to 50L))
        repo.saveSettings(repo.loadSettings().copy(reminderHour = 9, metrics = emptyList(), updatedAt = 300))

        repo.clearAll()

        assertTrue(repo.loadEntries().isEmpty())
        assertTrue(repo.loadTombstones().isEmpty())
        assertTrue(store.map.values.none { "pipetteren" in it }, "De reservekopie moet ook leeg zijn")
        assertEquals(Settings().normalized(), repo.loadSettings())
        // Ook na een herstart (nieuwe Repository) komt de oude opslag niet terug.
        assertTrue(Repository(store).loadEntries().isEmpty())
    }

    @Test
    fun normalizesLegacySettings() {
        val store = MemoryStore(
            mutableMapOf("settings_v1" to """{"activities":["Lezen","Overleg"],"fullDayHours":6.0,"updatedAt":5}"""),
        )
        val settings = Repository(store).loadSettings()
        assertEquals(
            listOf(
                ActivityType("legacy:Lezen", "Lezen"),
                ActivityType("legacy:Overleg", "Overleg"),
                ActivityType(LAB_ACTIVITY_ID, "Labwerk"),
            ),
            settings.activityTypes,
        )
        assertEquals(DEFAULT_METRICS, settings.metrics)
        assertEquals(6.0, settings.fullDayHours)
        assertEquals(5L, settings.updatedAt)
        // Oudere app-versies zien Labwerk niet als gewone activiteit.
        assertEquals(listOf("Lezen", "Overleg"), settings.activities)
    }

    @Test
    fun userAddedLabwerkMergesWithSwitch() {
        val logs = Legacy.activities(listOf("Labwerk", "Lezen"), labWork = true, labHours = 3.0, labDescription = "")
        assertEquals(
            listOf(ActivityLog("legacy:Lezen", "Lezen"), ActivityLog(LAB_ACTIVITY_ID, "Labwerk", 3.0, "")),
            logs,
        )
        val types = Settings(activities = listOf("Labwerk", "Lezen")).normalized().activityTypes
        assertEquals(listOf(LAB_ACTIVITY_ID, "legacy:Lezen"), types?.map { it.id })
    }

    @Test
    fun legacyFieldsForOlderAppVersions() {
        val entry = DayEntry(
            date = "2026-12-03",
            dayPart = DayPart.HELE_DAG,
            hours = 8.0,
            activities = listOf(
                ActivityLog("abc", "Tuin", 1.0, "wieden"),
                ActivityLog(LAB_ACTIVITY_ID, "Labwerk", 2.5, "x"),
            ),
            scores = mapOf(
                TimeOfDay.OCHTEND to mapOf("pain" to 1, "back" to 2, "energy" to 3, "mood" to 4, "sleep" to 9),
                TimeOfDay.MIDDAG to mapOf("pain" to 1, "sleep" to 5), // onvolledig voor oudere versies
            ),
        )
        val legacy = Legacy.fieldsOf(entry)
        assertEquals(listOf("Tuin"), legacy.activities)
        assertTrue(legacy.labWork)
        assertEquals(2.5, legacy.labHours)
        assertEquals("x", legacy.labDescription)
        assertEquals(mapOf(TimeOfDay.OCHTEND to LegacyScores(1, 2, 3, 4)), legacy.scores)
        assertNull(legacy.scores[TimeOfDay.MIDDAG])
    }
}
