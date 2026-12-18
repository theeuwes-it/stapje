package nl.theeuwesit.stapje

import nl.theeuwesit.stapje.data.AccountOwner
import nl.theeuwesit.stapje.data.KeyValueStore
import nl.theeuwesit.stapje.data.Repository
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPart
import nl.theeuwesit.stapje.sync.AccountBinding
import nl.theeuwesit.stapje.sync.AccountBinding.Decision
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class AccountTestStore : KeyValueStore {
    val map = mutableMapOf<String, String>()
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String) {
        map[key] = value
    }
}

class AccountBindingTest {
    private val alice = AccountOwner("uid-alice", "alice@example.com")

    @Test
    fun sameAccountSyncs() {
        assertEquals(Decision.Sync, AccountBinding.decide(alice, "uid-alice", hasLocalData = true))
    }

    @Test
    fun unownedDataIsAdopted() {
        // Offline gebruikt, of gesynchroniseerd met een app-versie van vóór deze controle.
        assertEquals(Decision.Adopt, AccountBinding.decide(null, "uid-bob", hasLocalData = true))
        assertEquals(Decision.Adopt, AccountBinding.decide(null, "uid-bob", hasLocalData = false))
    }

    @Test
    fun otherAccountsDataIsAConflict() {
        assertEquals(
            Decision.Conflict("alice@example.com"),
            AccountBinding.decide(alice, "uid-bob", hasLocalData = true),
        )
    }

    @Test
    fun emptyDeviceOfOtherAccountIsAdopted() {
        assertEquals(Decision.Adopt, AccountBinding.decide(alice, "uid-bob", hasLocalData = false))
    }

    @Test
    fun repositoryStoresAndClearsOwner() {
        val repo = Repository(AccountTestStore())
        assertNull(repo.accountOwner())
        repo.setAccountOwner(alice)
        assertEquals(alice, repo.accountOwner())
        repo.setAccountOwner(AccountOwner("uid-bob", null))
        assertEquals(AccountOwner("uid-bob", null), repo.accountOwner())
        repo.setAccountOwner(null)
        assertNull(repo.accountOwner())
    }

    @Test
    fun clearAllForgetsOwnerAndData() {
        val repo = Repository(AccountTestStore())
        assertFalse(repo.hasLocalData())
        repo.saveEntries(listOf(DayEntry(date = "2026-12-01", dayPart = DayPart.HELE_DAG, hours = 8.0, updatedAt = 1)))
        repo.setAccountOwner(alice)
        assertTrue(repo.hasLocalData())

        repo.clearAll()
        assertFalse(repo.hasLocalData())
        assertNull(repo.accountOwner())
    }

    @Test
    fun tombstonesAndChangedSettingsCountAsLocalData() {
        val withTombstone = Repository(AccountTestStore())
        withTombstone.saveTombstones(mapOf("2026-12-01" to 5L))
        assertTrue(withTombstone.hasLocalData())

        val withSettings = Repository(AccountTestStore())
        withSettings.saveSettings(withSettings.loadSettings().copy(updatedAt = 5L))
        assertTrue(withSettings.hasLocalData())
    }
}
