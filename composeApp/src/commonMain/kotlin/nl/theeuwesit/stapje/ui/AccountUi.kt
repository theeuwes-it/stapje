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
    onSignOut: () -> Unit,
    onSyncNow: () -> Unit,
    /** Account verwijderen; true = ook de gegevens op dit apparaat wissen. */
    onDeleteAccount: (wipeLocal: Boolean) -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }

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
                TextButton(onClick = onSignOut, enabled = !sync.deleting) { Text("Uitloggen") }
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
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = wipeLocal,
                        onValueChange = { wipeLocal = it },
                        role = Role.Checkbox,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = wipeLocal, onCheckedChange = null)
                    Text(
                        "Ook alle dagen en instellingen op dit apparaat wissen",
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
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
