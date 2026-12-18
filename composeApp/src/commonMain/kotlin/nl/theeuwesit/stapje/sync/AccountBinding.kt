package nl.theeuwesit.stapje.sync

import nl.theeuwesit.stapje.data.AccountOwner

/**
 * Bij welk account horen de gegevens op dit apparaat? Zonder deze controle zou iemand die op een
 * gedeeld apparaat inlogt de dagen van de vorige gebruiker naar zijn eigen account uploaden, en
 * zijn eigen dagen op het apparaat achterlaten voor de volgende.
 */
object AccountBinding {
    sealed interface Decision {
        /** De gegevens horen bij dit account: gewoon synchroniseren. */
        data object Sync : Decision

        /** De gegevens horen nog bij niemand (of het apparaat is leeg): koppel ze aan dit account. */
        data object Adopt : Decision

        /** De gegevens horen bij een ander account: niet synchroniseren, eerst de gebruiker laten kiezen. */
        data class Conflict(val otherEmail: String?) : Decision
    }

    /**
     * @param owner het account waar de lokale gegevens bij horen, of null.
     * @param userId het account dat nu is ingelogd.
     * @param hasLocalData of er lokaal iets staat dat bij iemand hoort.
     */
    fun decide(owner: AccountOwner?, userId: String, hasLocalData: Boolean): Decision = when {
        owner?.userId == userId -> Decision.Sync
        // Nooit gesynchroniseerd, of van een app-versie van vóór deze controle: neem ze over.
        owner == null -> Decision.Adopt
        // Een leeg apparaat lekt niets, ook al hoorde het eerder bij een ander.
        !hasLocalData -> Decision.Adopt
        else -> Decision.Conflict(owner.email)
    }
}

/** De gegevens op dit apparaat horen bij een ander account dan het ingelogde; er is niets gesynchroniseerd. */
class AccountMismatchException(val otherEmail: String?) :
    IllegalStateException("De gegevens op dit apparaat horen bij een ander account")
