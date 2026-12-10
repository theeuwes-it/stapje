package nl.theeuwesit.stapje.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import androidx.compose.ui.text.font.FontWeight
import nl.theeuwesit.stapje.model.ActivityLog
import nl.theeuwesit.stapje.model.DayEntry
import nl.theeuwesit.stapje.model.DayPart
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay
import kotlin.math.roundToInt

private fun defaultHoursFor(part: DayPart, settings: Settings): Double = when (part) {
    DayPart.HELE_DAG -> settings.fullDayHours
    DayPart.OCHTEND, DayPart.MIDDAG -> (settings.fullDayHours).roundToInt() / 2.0
    DayPart.NIET_GEWERKT -> 0.0
}

/** Uren die een activiteit krijgt als je hem aantikt (net als Labwerk vroeger). */
private const val DEFAULT_ACTIVITY_HOURS = 1.0

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EntryScreen(
    date: LocalDate,
    today: LocalDate,
    existing: DayEntry?,
    previous: DayEntry?,
    settings: Settings,
    onSave: (DayEntry) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    // Werkvelden worden voorgevuld met de vorige keer: meestal alleen bevestigen.
    var dayPart by remember(date) { mutableStateOf(existing?.dayPart ?: previous?.dayPart) }
    var hours by remember(date) {
        mutableStateOf(existing?.hours ?: previous?.hours ?: settings.fullDayHours)
    }
    // Gekozen activiteiten op id; elke activiteit heeft eigen uren en een omschrijving.
    var activities by remember(date) {
        mutableStateOf(existing?.activities.orEmpty().associateBy { it.activityId })
    }
    var note by remember(date) { mutableStateOf(existing?.note ?: "") }
    var restHours by remember(date) { mutableStateOf(existing?.restHours ?: 0.0) }

    // Scores per dagdeel terwijl je ze invult: metriek-id -> cijfer. Ook scores van verwijderde
    // vragen staan hierin; die blijven ongemoeid.
    val metrics = settings.activeMetrics
    val metricIds = metrics.map { it.id }
    var drafts by remember(date) {
        mutableStateOf(TimeOfDay.entries.associateWith { existing?.scores?.get(it).orEmpty() })
    }
    fun answered(t: TimeOfDay) = metricIds.count { it in drafts.getValue(t) }
    fun isEmpty(t: TimeOfDay) = answered(t) == 0
    fun isComplete(t: TimeOfDay) = metricIds.isNotEmpty() && answered(t) == metricIds.size
    // Een dagdeel dat al eerder zo is opgeslagen (bijv. van vóór een nieuwe vraag) mag zo blijven.
    fun isUnchanged(t: TimeOfDay) = existing?.scores?.get(t) == drafts.getValue(t)
    fun isPartial(t: TimeOfDay) = !isEmpty(t) && !isComplete(t) && !isUnchanged(t)

    // Begin bij het eerste dagdeel dat nog niet helemaal is ingevuld.
    var period by remember(date) {
        mutableStateOf(TimeOfDay.entries.firstOrNull { !isComplete(it) } ?: TimeOfDay.OCHTEND)
    }
    val draft = drafts.getValue(period)
    fun setScore(metricId: String, value: Int) {
        drafts = drafts + (period to (draft + (metricId to value)))
    }
    var confirmDelete by remember { mutableStateOf(false) }

    val worked = dayPart != null && dayPart != DayPart.NIET_GEWERKT
    // Elk dagdeel is leeg of helemaal ingevuld; minstens één dagdeel moet ingevuld zijn (als er vragen zijn).
    val partialMissing = TimeOfDay.entries.filter(::isPartial).sumOf { metricIds.size - answered(it) }
    fun countsAsFilled(t: TimeOfDay) = !isEmpty(t) || (isUnchanged(t) && existing?.scores?.get(t) != null)
    val noneStarted = metricIds.isNotEmpty() && TimeOfDay.entries.none(::countsAsFilled)
    val missing = (if (dayPart == null) 1 else 0) + partialMissing + (if (noneStarted) metricIds.size else 0)

    // Eerst de activiteiten uit de instellingen, dan gekozen activiteiten die daar niet (meer) in staan.
    val activeTypeIds = settings.activeActivityTypes.map { it.id }
    val choices: List<Pair<String, String>> =
        settings.activeActivityTypes.map { it.id to it.name } +
            activities.values.filter { it.activityId !in activeTypeIds }
                .map { it.activityId to (settings.activityName(it.activityId) ?: it.name) }

    fun toggleActivity(id: String, name: String) {
        activities = if (id in activities) {
            activities - id
        } else {
            activities + (id to ActivityLog(id, name, DEFAULT_ACTIVITY_HOURS.coerceAtMost(hours)))
        }
    }

    fun updateActivity(id: String, change: (ActivityLog) -> ActivityLog) {
        val current = activities[id] ?: return
        activities = activities + (id to change(current))
    }

    fun buildEntry(): DayEntry {
        val chosen = choices.mapNotNull { (id, name) ->
            activities[id]?.let { log ->
                log.copy(
                    name = name,
                    hours = log.hours?.coerceAtMost(hours),
                    description = log.description.trim(),
                )
            }
        }
        return DayEntry(
            date = date.toString(),
            dayPart = dayPart!!,
            hours = if (worked) hours else 0.0,
            activities = if (worked) chosen else emptyList(),
            note = note.trim(),
            restHours = restHours,
            scores = TimeOfDay.entries.mapNotNull { t ->
                val values = drafts.getValue(t)
                when {
                    isComplete(t) || isUnchanged(t) -> values
                    // Leeg voor de huidige vragen: alleen antwoorden op verwijderde vragen bewaren.
                    else -> values.filterKeys { it !in metricIds }
                }.takeIf { it.isNotEmpty() }?.let { t to it }
            }.toMap(),
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(relativeLabel(date, today))
                        if (date == today) {
                            Text(date.longLabel(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("Terug") } },
                actions = {
                    if (existing != null) TextButton(onClick = { confirmDelete = true }) { Text("Verwijderen") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Box(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Button(
                        onClick = { onSave(buildEntry()) },
                        enabled = missing == 0,
                        modifier = Modifier.widthIn(max = 608.dp).fillMaxWidth().height(56.dp),
                    ) {
                        Text(
                            when (missing) {
                                0 -> "Opslaan"
                                1 -> "Nog 1 vraag te beantwoorden"
                                else -> "Nog $missing vragen te beantwoorden"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 1. Gewerkt
                Section("Hoeveel heb je gewerkt?") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DayPart.entries.forEach { part ->
                            FilterChip(
                                selected = dayPart == part,
                                onClick = {
                                    if (dayPart != part) {
                                        dayPart = part
                                        hours = defaultHoursFor(part, settings)
                                    }
                                },
                                label = { Text(part.label) },
                            )
                        }
                    }
                    if (worked) {
                        HoursStepper(value = hours, onChange = { hours = it }, min = 0.5)
                    }
                }

                // 2. Wat gedaan
                if (worked) {
                    Section("Wat heb je gedaan?", subtitle = "Kies wat van toepassing is en hoe lang") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            choices.forEach { (id, name) ->
                                FilterChip(
                                    selected = id in activities,
                                    onClick = { toggleActivity(id, name) },
                                    label = { Text(name) },
                                )
                            }
                        }
                        choices.forEach { (id, name) ->
                            val log = activities[id] ?: return@forEach
                            ActivityDetails(
                                name = name,
                                log = log,
                                maxHours = hours,
                                onChange = { change -> updateActivity(id, change) },
                                onRemove = { activities = activities - id },
                            )
                        }
                        val total = activities.values.sumOf { it.hours?.coerceAtMost(hours) ?: 0.0 }
                        if (total > hours) {
                            Text(
                                "Samen ${formatHours(total)} uur: meer dan de ${formatHours(hours)} uur die je gewerkt hebt.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }

                // 3. Rust
                Section(
                    "Hoe lang heb je overdag gelegen of geslapen?",
                    subtitle = "Rust overdag, niet de nacht. Geen rust? Laat op 0 staan.",
                ) {
                    HoursStepper(value = restHours, onChange = { restHours = it }, min = 0.0, max = 16.0)
                }

                // 4. Hoe gaat het
                if (metrics.isNotEmpty()) {
                    Section(
                        "Hoe gaat het met je?",
                        subtitle = "Per dagdeel een cijfer van 0 tot 10. Later op de dag aanvullen kan ook.",
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TimeOfDay.entries.forEach { p ->
                                FilterChip(
                                    selected = period == p,
                                    onClick = { period = p },
                                    label = {
                                        Text(
                                            when {
                                                isComplete(p) -> "${p.label} ✓"
                                                isEmpty(p) -> p.label
                                                else -> "${p.label} ${answered(p)}/${metricIds.size}"
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        metrics.forEach { metric ->
                            ScoreQuestion(
                                title = metric.name,
                                lowLabel = metric.lowLabel,
                                highLabel = metric.highLabel,
                                value = draft[metric.id],
                                highIsGood = metric.highIsGood,
                            ) { v -> setScore(metric.id, v) }
                        }
                        if (!isEmpty(period)) {
                            TextButton(onClick = {
                                drafts = drafts + (period to draft.filterKeys { it !in metricIds })
                            }) { Text("${period.label} wissen") }
                        }
                    }
                }

                // 5. Notitie
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Notitie (optioneel)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Dag verwijderen?") },
            text = { Text("Alles wat je voor ${date.longLabel()} hebt ingevuld wordt verwijderd.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("Verwijderen") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuleren") } },
        )
    }
}

/** Uren en omschrijving van één gekozen activiteit. */
@Composable
private fun ActivityDetails(
    name: String,
    log: ActivityLog,
    maxHours: Double,
    onChange: ((ActivityLog) -> ActivityLog) -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onRemove) { Text("Weghalen") }
            }
            val hours = log.hours
            if (hours == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Uren niet ingevuld",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        onChange { it.copy(hours = DEFAULT_ACTIVITY_HOURS.coerceAtMost(maxHours)) }
                    }) { Text("Uren invullen") }
                }
            } else {
                HoursStepper(
                    value = hours.coerceAtMost(maxHours),
                    onChange = { v -> onChange { it.copy(hours = v) } },
                    min = 0.5,
                    max = maxHours.coerceAtLeast(0.5),
                )
            }
            OutlinedTextField(
                value = log.description,
                onValueChange = { v -> onChange { it.copy(description = v) } },
                label = { Text("Omschrijving (optioneel)") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
