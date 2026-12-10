package fr.hybridcoach.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.hybridcoach.data.*
import fr.hybridcoach.domain.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

fun dateLabel(date: String) =
    date.asDate().format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH))

@Composable
fun PageTitle(title: String, subtitle: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        subtitle?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SectionTitle(title: String, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            action?.invoke()
        }
        HorizontalDivider()
    }
}

@Composable
fun EmptyState(title: String, body: String, action: (@Composable () -> Unit)? = null) {
    PistePanel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PisteTile(Icons.Default.Spa, MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                action?.invoke()
            }
        }
    }
}

@Composable
fun WorkoutCard(w: PlannedWorkout, modifier: Modifier = Modifier, click: () -> Unit) {
    val details = remember(w.planJson) { workoutPlanSummary(w.planJson) }
    Surface(
        onClick = click,
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PisteTile(w.sport.icon, w.sport.ink())
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(w.name, style = MaterialTheme.typography.titleMedium)
                if (w.source == "GARMIN")
                    Text(
                        "GARMIN CONNECT",
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                if (details.isNotBlank()) {
                    Text(details, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
            Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    change: (String) -> Unit,
    numeric: Boolean = false,
    modifier: Modifier = Modifier,
    lines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = change,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        singleLine = lines == 1,
        minLines = lines,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text
            ),
        shape = MaterialTheme.shapes.small,
    )
}

@Composable
fun <T> Choice(
    label: String,
    value: T,
    values: List<T>,
    text: (T) -> String = { it.toString() },
    change: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label : ${text(value)}", Modifier.weight(1f))
            Icon(Icons.Default.ExpandMore, null)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 350.dp),
        ) {
            values.forEach { item ->
                DropdownMenuItem(
                    text = { Text(text(item)) },
                    onClick = {
                        change(item)
                        open = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, change: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { show = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.CalendarMonth, null)
        Spacer(Modifier.width(8.dp))
        Text("$label · ${value.asDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))}")
    }
    if (show) {
        val dateState =
            rememberDatePickerState(
                initialSelectedDateMillis =
                    value.asDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            )
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dateState.selectedDateMillis?.let {
                            change(
                                Instant.ofEpochMilli(it)
                                    .atZone(ZoneOffset.UTC)
                                    .toLocalDate()
                                    .toString()
                            )
                        }
                        show = false
                    }
                ) {
                    Text("Choisir")
                }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Annuler") } },
        ) {
            DatePicker(state = dateState, showModeToggle = true)
        }
    }
}

@Composable
fun CheckLine(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { change(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = change)
        Text(label, Modifier.weight(1f))
    }
}

@Composable
fun FormDialog(
    title: String,
    dismiss: () -> Unit,
    confirm: () -> Unit,
    confirmText: String = "Enregistrer",
    confirmEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = dismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(.92f),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Column(
                    Modifier.fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = dismiss) { Text("Annuler") }
                    TextButton(onClick = confirm, enabled = confirmEnabled) { Text(confirmText) }
                }
            }
        }
    }
}

@Composable
fun ErrorText(error: String?) {
    error?.let {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ) {
            Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

fun Double.pretty() = "%.1f".format(Locale.FRENCH, this)

/** Secondary content is composed only when requested; form values remain owned by the screen. */
@Composable
fun Disclosure(
    title: String,
    summary: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Column(Modifier.fillMaxWidth()) {
        DisclosureHeader(title, expanded, { expanded = !expanded }, summary)
        if (expanded)
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
    }
}

@Composable
fun DisclosureHeader(
    title: String,
    expanded: Boolean,
    toggle: () -> Unit,
    summary: String? = null,
) {
    Surface(
        onClick = toggle,
        modifier =
            Modifier.fillMaxWidth().semantics {
                stateDescription = if (expanded) "Déplié" else "Replié"
            },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.padding(12.dp).heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (!expanded && !summary.isNullOrBlank())
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
    }
}

data class MenuAction(val label: String, val run: () -> Unit)

@Composable
fun ActionsMenu(actions: List<MenuAction>, label: String = "Plus") {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreHoriz, null)
            Text(label, Modifier.padding(start = 4.dp))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        expanded = false
                        action.run()
                    },
                )
            }
        }
    }
}

@Composable
fun InfoButton(title: String, text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(title) }
    if (open)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Fermer") } },
        )
}

fun workoutPlanSummary(raw: String): String {
    val plan = parsePlan(raw)
    val meters = SportMath.plannedMeters(plan.running)
    val seconds = SportMath.plannedSeconds(plan.running)
    return buildList {
            if (meters > 0) add("${(meters / 1000).pretty()} km")
            if (seconds > 0) add(SportMath.durationLabel(seconds.toLong()))
            if (plan.strength.isNotEmpty()) add("${plan.strength.size} exercices")
            if (isEmpty() && plan.running.isNotEmpty()) add("${plan.running.size} étapes")
        }
        .joinToString(" · ")
}
