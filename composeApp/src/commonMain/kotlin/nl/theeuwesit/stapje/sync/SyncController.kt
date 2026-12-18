package nl.theeuwesit.stapje.sync

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDateTime
import nl.theeuwesit.stapje.data.AccountOwner
import nl.theeuwesit.stapje.data.Repository

/** Inlogstatus en synchronisatie, als Compose-state voor de schermen. */
class SyncController(
    private val client: SupabaseClient,
    private val repo: Repository,
    /** Waar Google na het inloggen naar terugstuurt; null = standaard (Android-deeplink). */
    private val redirectUrl: String?,
    private val now: () -> LocalDateTime,
) {
    var signedIn by mutableStateOf(false)
        private set
    var email by mutableStateOf<String?>(null)
        private set
    var syncing by mutableStateOf(false)
        private set
    var lastSynced by mutableStateOf<LocalDateTime?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var deleting by mutableStateOf(false)
        private set

    /** Korte bevestiging voor de gebruiker, bijv. na het verwijderen van de account. */
    var notice by mutableStateOf<String?>(null)
        private set

    /**
     * Niet null: de gegevens op dit apparaat horen bij een ander account (met dit e-mailadres, als
     * dat bekend is). Er wordt niet gesynchroniseerd tot de gebruiker heeft gekozen; zie
     * [keepLocalDataForThisAccount], [continueAfterLocalDataWiped] en [signOut].
     */
    var accountConflict by mutableStateOf<AccountConflict?>(null)
        private set

    private val mutex = Mutex()

    /** Blijft lopen; roept [onSignedIn] aan zodra er (opnieuw) een sessie is. */
    suspend fun observeSession(onSignedIn: suspend () -> Unit) {
        client.auth.sessionStatus.collect { status ->
            when (status) {
                is SessionStatus.Authenticated -> {
                    val wasSignedIn = signedIn
                    signedIn = true
                    Cloud.clearLoginError()
                    error = null
                    email = status.session.user?.email
                    if (!wasSignedIn) onSignedIn()
                }

                is SessionStatus.NotAuthenticated -> {
                    signedIn = false
                    email = null
                    accountConflict = null
                }

                else -> Unit
            }
        }
    }

    /** Blijft lopen; toont fouten bij de terugkeer na inloggen. */
    suspend fun observeLoginErrors() {
        Cloud.loginError.collect { message -> if (message != null) error = message }
    }

    suspend fun signIn() {
        error = null
        notice = null
        Cloud.clearLoginError()
        try {
            val url = redirectUrl
            if (url != null) client.auth.signInWith(Google, redirectUrl = url) else client.auth.signInWith(Google)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = "Inloggen is niet gelukt: ${e.message ?: e::class.simpleName}"
        }
    }

    /**
     * Uitloggen. Met [syncFirst] worden eerst de laatste wijzigingen naar de server gestuurd, zodat
     * de aanroeper daarna de gegevens op dit apparaat kan wissen zonder iets kwijt te raken. Lukt dat
     * niet, dan blijft de gebruiker ingelogd en staat de reden in [error].
     * @return true als er is uitgelogd.
     */
    suspend fun signOut(syncFirst: Boolean = false): Boolean {
        if (syncFirst && signedIn && accountConflict == null) {
            val outcome = mutex.withLock { runSync() }
            if (outcome !is Outcome.Done) {
                error = "Uitloggen is gestopt: je laatste wijzigingen konden niet naar de server. Probeer het " +
                    "opnieuw met internet, of log uit zonder de gegevens op dit apparaat te wissen."
                return false
            }
        }
        signOutQuietly()
        return true
    }

    private suspend fun signOutQuietly() {
        try {
            client.auth.signOut()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Lokaal is de sessie toch weg; niets aan te doen.
        }
        signedIn = false
        email = null
        lastSynced = null
        accountConflict = null
    }

    /**
     * Keuze bij [accountConflict]: de gegevens op dit apparaat horen voortaan bij het ingelogde
     * account en gaan bij de volgende synchronisatie mee naar de server.
     * @return true als er lokaal gegevens zijn veranderd.
     */
    suspend fun keepLocalDataForThisAccount(): Boolean {
        val user = client.auth.currentUserOrNull() ?: return false
        repo.setAccountOwner(AccountOwner(user.id, user.email))
        accountConflict = null
        return syncNow()
    }

    /**
     * Keuze bij [accountConflict], nadat de aanroeper de gegevens op dit apparaat heeft gewist
     * (die horen dan bij niemand meer): haal de gegevens van het ingelogde account op.
     * @return true als er lokaal gegevens zijn veranderd.
     */
    suspend fun continueAfterLocalDataWiped(): Boolean {
        accountConflict = null
        return syncNow()
    }

    /**
     * Verwijdert de account en alle gegevens op de server (zie de migratie delete_my_account) en
     * logt daarna uit. Gegevens op dit apparaat blijven staan.
     * @return true als het gelukt is; anders staat de reden in [error].
     */
    suspend fun deleteAccount(): Boolean {
        if (!signedIn) return false
        // Via de mutex, zodat er niet tegelijk een synchronisatie bezig is die gegevens terugzet.
        return mutex.withLock {
            deleting = true
            error = null
            notice = null
            try {
                client.postgrest.rpc("delete_my_account")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = "Account verwijderen is niet gelukt. Controleer je internetverbinding en probeer het opnieuw."
                return@withLock false
            } finally {
                deleting = false
            }
            signOutQuietly()
            notice = "Je account en de gegevens op de server zijn verwijderd."
            true
        }
    }

    /** @return true als er lokaal gegevens zijn veranderd (scherm moet herladen). */
    suspend fun syncNow(): Boolean {
        if (!signedIn || accountConflict != null) return false
        return mutex.withLock { (runSync() as? Outcome.Done)?.changed ?: false }
    }

    private sealed interface Outcome {
        data class Done(val changed: Boolean) : Outcome
        data object Failed : Outcome
        data object Conflict : Outcome
    }

    /** Eén synchronisatie; alleen aanroepen met [mutex] in handen. */
    private suspend fun runSync(): Outcome {
        syncing = true
        return try {
            val changed = CloudSync.sync(client, repo)
            lastSynced = now()
            error = null
            Outcome.Done(changed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AccountMismatchException) {
            accountConflict = AccountConflict(e.otherEmail)
            Outcome.Conflict
        } catch (e: Throwable) {
            error = syncErrorMessage(e)
            Outcome.Failed
        } finally {
            syncing = false
        }
    }

    private fun syncErrorMessage(e: Throwable): String {
        // Geweigerd door de controles in de database (te groot of ongeldig), niet door het netwerk.
        val code = (e as? PostgrestRestException)?.code
        return if (code == "23514") {
            "Synchroniseren is niet gelukt: de server weigert een deel van je gegevens (te groot of ongeldig)."
        } else {
            "Synchroniseren is niet gelukt. Controleer je internetverbinding."
        }
    }
}

/** De gegevens op dit apparaat horen bij een ander account; [otherEmail] als dat bekend is. */
data class AccountConflict(val otherEmail: String?)
