package nl.theeuwesit.stapje.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.theeuwesit.stapje.sync.AccountConflict
import nl.theeuwesit.stapje.sync.SyncController

/** Kaart op het startscherm zolang je niet bent ingelogd. */
@Composable
fun SyncPromptCard(error: String?, onSignIn: () -> Unit, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Telefoon en website gelijk houden?", style = MaterialTheme.typography.titleSmall)
            Text(
                "Log in met Google, dan zie je overal dezelfde dagen. Andere gebruikers kunnen je gegevens niet zien.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onSignIn) { Text("Inloggen met Google") }
                TextButton(onClick = onDismiss) { Text("Niet nu") }
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Account-blok in de instellingen. */
@Composable
fun AccountSection(
    sync: SyncController,
    onSignIn: () -> Unit,
    /** Uitloggen; true = ook de gegevens op dit apparaat wissen. */
    onSignOut: (wipeLocal: Boolean) -> Unit,
    onSyncNow: () -> Unit,
    /** Account verwijderen; true = ook de gegevens op dit apparaat wissen. */
    onDeleteAccount: (wipeLocal: Boolean) -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    Section("Account en synchronisatie") {
        if (!sync.signedIn) {
            Text(
                "Log in met Google, dan blijven je telefoon en de website gelijk.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onSignIn) { Text("Inloggen met Google") }
        } else {
            Text(
                "Ingelogd als ${sync.email ?: "Google-account"}",
                style = MaterialTheme.typography.bodyMedium,
            )
            val last = sync.lastSynced
            Text(
                when {
                    sync.syncing -> "Bezig met synchroniseren..."
                    last != null -> "Laatst gesynchroniseerd om ${formatTime(last.hour, last.minute)}"
                    else -> "Nog niet gesynchroniseerd"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSyncNow, enabled = !sync.syncing) { Text("Nu synchroniseren") }
                TextButton(onClick = { confirmSignOut = true }, enabled = !sync.deleting && !sync.syncing) {
                    Text("Uitloggen")
                }
            }
            TextButton(
                onClick = { confirmDelete = true },
                enabled = !sync.deleting,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(if (sync.deleting) "Account wordt verwijderd..." else "Account verwijderen")
            }
        }
        sync.notice?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        sync.error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }

    if (confirmSignOut) {
        SignOutDialog(
            onConfirm = { wipeLocal ->
                confirmSignOut = false
                onSignOut(wipeLocal)
            },
            onDismiss = { confirmSignOut = false },
        )
    }

    if (confirmDelete) {
        DeleteAccountDialog(
            onConfirm = { wipeLocal ->
                confirmDelete = false
                onDeleteAccount(wipeLocal)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun DeleteAccountDialog(onConfirm: (wipeLocal: Boolean) -> Unit, onDismiss: () -> Unit) {
    var wipeLocal by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Account verwijderen?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Je account en alles wat op de server staat, worden definitief verwijderd. " +
                        "Dit kun je niet ongedaan maken.",
                )
                WipeLocalCheckbox(wipeLocal) { wipeLocal = it }
                if (!wipeLocal) {
                    Text(
                        "Zonder vinkje blijven je dagen op dit apparaat staan. Andere apparaten waar je " +
                            "was ingelogd, houden hun eigen kopie.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(wipeLocal) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Verwijderen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } },
    )
}

@Composable
private fun WipeLocalCheckbox(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, onValueChange = onChange, role = Role.Checkbox),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(
            "Ook alle dagen en instellingen op dit apparaat wissen",
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun SignOutDialog(onConfirm: (wipeLocal: Boolean) -> Unit, onDismiss: () -> Unit) {
    var wipeLocal by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Uitloggen?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Je gegevens blijven op de server staan. Log je later weer in, dan komen ze terug.")
                WipeLocalCheckbox(wipeLocal) { wipeLocal = it }
                Text(
                    if (wipeLocal) {
                        "Eerst gaan je laatste wijzigingen naar de server. Daarna is dit apparaat leeg. " +
                            "Handig als je het apparaat deelt met iemand anders."
                    } else {
                        "Zonder vinkje blijven je dagen op dit apparaat staan en kan iedereen die dit " +
                            "apparaat gebruikt ze zien."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(wipeLocal) }) { Text("Uitloggen") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } },
    )
}

/**
 * Er is ingelogd met een ander account dan waar de gegevens op dit apparaat bij horen. Er wordt
 * niets gesynchroniseerd tot de gebruiker kiest; daarom is deze dialoog niet weg te tikken.
 */
@Composable
fun AccountConflictDialog(
    conflict: AccountConflict,
    signedInAs: String?,
    onKeep: () -> Unit,
    onWipe: () -> Unit,
    onSignOut: () -> Unit,
) {
    var confirmWipe by remember { mutableStateOf(false) }
    val other = conflict.otherEmail ?: "een ander account"
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Gegevens van een ander account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Je bent ingelogd als ${signedInAs ?: "een ander Google-account"}, maar de dagen op dit " +
                        "apparaat horen bij $other. Wat wil je doen?",
                )
                if (confirmWipe) {
                    Text(
                        "Weet je het zeker? Wijzigingen van $other die nog niet op de server staan, ben je " +
                            "dan kwijt. Daarna haalt Stapje de gegevens van jouw account op.",
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Text(
                        "Toevoegen: de dagen op dit apparaat gaan naar jouw account. Kies dit alleen als het " +
                            "jouw eigen gegevens zijn.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (confirmWipe) {
                    TextButton(
                        onClick = onWipe,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Ja, dit apparaat wissen") }
                    TextButton(onClick = { confirmWipe = false }) { Text("Terug") }
                } else {
                    TextButton(onClick = onSignOut) { Text("Uitloggen") }
                    TextButton(
                        onClick = { confirmWipe = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Dit apparaat wissen") }
                    TextButton(onClick = onKeep) { Text("Toevoegen aan mijn account") }
                }
            }
        },
    )
}
