package nl.theeuwesit.stapje.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.theeuwesit.stapje.model.ActivityType
import nl.theeuwesit.stapje.model.InputLimits
import nl.theeuwesit.stapje.model.Metric
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.newId

private fun String.sameName(other: String) = trim().equals(other.trim(), ignoreCase = true)

/** Activiteiten toevoegen, hernoemen, verwijderen en terugzetten. */
@Composable
fun ActivitiesSection(settings: Settings, onChange: (Settings) -> Unit) {
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<ActivityType?>(null) }
    var showArchived by remember { mutableStateOf(false) }
    val active = settings.activeActivityTypes
    val archived = settings.allActivityTypes.filter { it.archived }

    fun update(types: List<ActivityType>) = onChange(settings.copy(activityTypes = types))
    fun replace(type: ActivityType) = update(settings.allActivityTypes.map { if (it.id == type.id) type else it })

    fun add() {
        val name = newName.trim()
        newName = ""
        if (name.isEmpty() || active.any { it.name.sameName(name) }) return
        val old = archived.firstOrNull { it.name.sameName(name) }
        if (old != null) replace(old.copy(archived = false)) else update(settings.allActivityTypes + ActivityType(newId(), name))
    }

    Section("Activiteiten", subtitle = "Deze keuzes zie je bij 'Wat heb je gedaan?'") {
        active.forEach { type ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(type.name, modifier = Modifier.weight(1f))
                TextButton(onClick = { renaming = type }) { Text("Wijzigen") }
                TextButton(onClick = { replace(type.copy(archived = true)) }) { Text("Verwijderen") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it.take(InputLimits.NAME) },
                label = { Text("Nieuwe activiteit") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = ::add, enabled = newName.isNotBlank()) { Text("Toevoegen") }
        }
        ArchivedList(
            title = "Verwijderde activiteiten",
            explanation = "Dagen waarop je ze hebt gekozen houden ze.",
            names = archived.map { it.id to it.name },
            expanded = showArchived,
            onToggle = { showArchived = !showArchived },
            onRestore = { id -> archived.firstOrNull { it.id == id }?.let { replace(it.copy(archived = false)) } },
        )
    }

    renaming?.let { type ->
        NameDialog(
            title = "Activiteit wijzigen",
            initial = type.name,
            isTaken = { name -> active.any { it.id != type.id && it.name.sameName(name) } },
            onDismiss = { renaming = null },
            onConfirm = { name ->
                replace(type.copy(name = name))
                renaming = null
            },
        )
    }
}

/** Vragen bij "Hoe gaat het met je?" toevoegen, wijzigen, verwijderen en terugzetten. */
@Composable
fun MetricsSection(settings: Settings, onChange: (Settings) -> Unit) {
    // null = dialoog dicht; een Metric zonder bestaande id = nieuwe vraag.
    var editing by remember { mutableStateOf<Metric?>(null) }
    var showArchived by remember { mutableStateOf(false) }
    val active = settings.activeMetrics
    val archived = settings.allMetrics.filter { it.archived }

    fun update(metrics: List<Metric>) = onChange(settings.copy(metrics = metrics))
    fun upsert(metric: Metric) = update(
        if (settings.allMetrics.any { it.id == metric.id }) settings.allMetrics.map { if (it.id == metric.id) metric else it }
        else settings.allMetrics + metric,
    )
    fun move(metric: Metric, delta: Int) {
        // Verschuift binnen de actieve vragen; verwijderde blijven achteraan staan.
        val order = active.toMutableList()
        val from = order.indexOf(metric)
        val to = from + delta
        if (from < 0 || to !in order.indices) return
        order.add(to, order.removeAt(from))
        update(order + archived)
    }

    Section(
        "Hoe gaat het: vragen",
        subtitle = "Per dagdeel een cijfer van 0 tot 10. Verwijder je een vraag, dan blijven oude antwoorden bewaard.",
    ) {
        active.forEachIndexed { index, metric ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(metric.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    metric.describe(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { move(metric, -1) }, enabled = index > 0) { Text("↑") }
                    TextButton(onClick = { move(metric, 1) }, enabled = index < active.lastIndex) { Text("↓") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { editing = metric }) { Text("Wijzigen") }
                    TextButton(onClick = { upsert(metric.copy(archived = true)) }) { Text("Verwijderen") }
                }
            }
        }
        if (active.isEmpty()) {
            Text(
                "Geen vragen: het formulier slaat 'Hoe gaat het met je?' dan over.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = { editing = Metric(id = "", name = "") }) { Text("Vraag toevoegen") }
        ArchivedList(
            title = "Verwijderde vragen",
            explanation = "Oude antwoorden blijven zichtbaar bij de dagen zelf.",
            names = archived.map { it.id to it.name },
            expanded = showArchived,
            onToggle = { showArchived = !showArchived },
            onRestore = { id -> archived.firstOrNull { it.id == id }?.let { upsert(it.copy(archived = false)) } },
        )
    }

    editing?.let { metric ->
        MetricDialog(
            initial = metric,
            isTaken = { name -> active.any { it.id != metric.id && it.name.sameName(name) } },
            onDismiss = { editing = null },
            onConfirm = { result ->
                upsert(if (result.id.isEmpty()) result.copy(id = newId()) else result)
                editing = null
            },
        )
    }
}

private fun Metric.describe(): String = buildList {
    if (lowLabel.isNotBlank()) add("0 = $lowLabel")
    if (highLabel.isNotBlank()) add("10 = $highLabel")
    add(if (highIsGood) "hoog is goed" else "hoog is slecht")
}.joinToString(" · ")

@Composable
private fun ArchivedList(
    title: String,
    explanation: String,
    names: List<Pair<String, String>>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRestore: (String) -> Unit,
) {
    if (names.isEmpty()) return
    TextButton(onClick = onToggle) { Text("$title (${names.size}) ${if (expanded) "verbergen" else "tonen"}") }
    if (!expanded) return
    Text(explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    names.forEach { (id, name) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onRestore(id) }) { Text("Terugzetten") }
        }
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    isTaken: (String) -> Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val taken = name.isNotBlank() && isTaken(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(InputLimits.NAME) },
                label = { Text("Naam") },
                singleLine = true,
                isError = taken,
                supportingText = if (taken) ({ Text("Deze naam bestaat al") }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank() && !taken) { Text("Opslaan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } },
    )
}

@Composable
private fun MetricDialog(
    initial: Metric,
    isTaken: (String) -> Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Metric) -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var low by remember { mutableStateOf(initial.lowLabel) }
    var high by remember { mutableStateOf(initial.highLabel) }
    var highIsGood by remember { mutableStateOf(initial.highIsGood) }
    val taken = name.isNotBlank() && isTaken(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id.isEmpty()) "Vraag toevoegen" else "Vraag wijzigen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(InputLimits.NAME) },
                    label = { Text("Naam, bijv. Slaap") },
                    singleLine = true,
                    isError = taken,
                    supportingText = if (taken) ({ Text("Deze vraag bestaat al") }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = low,
                    onValueChange = { low = it.take(InputLimits.LABEL) },
                    label = { Text("Tekst bij 0 (optioneel)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = high,
                    onValueChange = { high = it.take(InputLimits.LABEL) },
                    label = { Text("Tekst bij 10 (optioneel)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Hoog is goed", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (highIsGood) "10 is groen, 0 is rood (zoals energie)" else "10 is rood, 0 is groen (zoals pijn)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = highIsGood, onCheckedChange = { highIsGood = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        initial.copy(
                            name = name.trim(),
                            lowLabel = low.trim(),
                            highLabel = high.trim(),
                            highIsGood = highIsGood,
                        ),
                    )
                },
                enabled = name.isNotBlank() && !taken,
            ) { Text("Opslaan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } },
    )
}
