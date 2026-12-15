package nl.theeuwesit.stapje.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay
import nl.theeuwesit.stapje.reminder.ReminderController

/** Privacyverklaring op de website (composeApp/src/wasmJsMain/resources/privacy.html). */
const val PRIVACY_URL = "https://theeuwes-it.github.io/stapje/privacy.html"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    reminders: ReminderController,
    isWeb: Boolean,
    onChange: (Settings) -> Unit,
    onBack: () -> Unit,
    accountSection: (@Composable () -> Unit)? = null,
) {
    var editingTime by remember { mutableStateOf<TimeOfDay?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Instellingen") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Terug") } },
            )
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
                accountSection?.invoke()

                Section("Herinneringen") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Herinneringen per dagdeel", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Alleen op werkdagen, en alleen als je dat dagdeel nog niet hebt ingevuld",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.reminderEnabled,
                            onCheckedChange = { onChange(settings.copy(reminderEnabled = it)) },
                        )
                    }

                    if (settings.reminderEnabled) {
                        TimeOfDay.entries.forEach { time ->
                            val reminder = settings.reminderFor(time)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(time.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                OutlinedButton(onClick = { editingTime = time }, enabled = reminder.enabled) {
                                    Text(formatTime(reminder.hour, reminder.minute))
                                }
                                Switch(
                                    checked = reminder.enabled,
                                    onCheckedChange = { onChange(settings.withReminder(time, reminder.copy(enabled = it))) },
                                )
                            }
                        }

                        Text("Werkdagen", style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            (1..7).forEach { day ->
                                val selected = day in settings.workdays
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val days = if (selected) settings.workdays - day else (settings.workdays + day).sorted()
                                        onChange(settings.copy(workdays = days))
                                    },
                                    label = { Text(DAY_SHORT[day - 1]) },
                                )
                            }
                        }

                        if (!reminders.permissionGranted) {
                            Text(
                                reminders.permissionNote ?: "Meldingen zijn nog niet toegestaan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            if (reminders.canRequestPermission) {
                                OutlinedButton(onClick = reminders::requestPermission) { Text("Meldingen toestaan") }
                            }
                        }

                        if (isWeb) {
                            Text(
                                "Let op: in de browser komen herinneringen alleen als deze pagina open staat " +
                                    "(bijvoorbeeld in een vastgezet tabblad). De Android-app herinnert je altijd.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Section("Werkdag", subtitle = "Wordt ingevuld als je 'Hele dag' kiest; een dagdeel is de helft") {
                    HoursStepper(
                        value = settings.fullDayHours,
                        onChange = { onChange(settings.copy(fullDayHours = it)) },
                        min = 1.0,
                        max = 12.0,
                    )
                }

                MetricsSection(settings, onChange)

                ActivitiesSection(settings, onChange)

                val uriHandler = LocalUriHandler.current
                Section("Privacy", subtitle = "Wat Stapje bewaart, waar, en wat je rechten zijn") {
                    OutlinedButton(onClick = { uriHandler.openUri(PRIVACY_URL) }) { Text("Privacyverklaring") }
                }
            }
        }
    }

    editingTime?.let { time ->
        val reminder = settings.reminderFor(time)
        val pickerState = rememberTimePickerState(
            initialHour = reminder.hour,
            initialMinute = reminder.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { editingTime = null },
            title = { Text("Herinnering ${time.label.lowercase()}") },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                TextButton(onClick = {
                    onChange(settings.withReminder(time, reminder.copy(hour = pickerState.hour, minute = pickerState.minute)))
                    editingTime = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { editingTime = null }) { Text("Annuleren") } },
        )
    }
}
