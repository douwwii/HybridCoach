package fr.hybridcoach.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import fr.hybridcoach.data.*
import fr.hybridcoach.domain.*
import java.time.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarScreen(
    vm: CoachViewModel,
    state: CoachState,
    open: (String) -> Unit,
    create: (String) -> Unit,
    planning: () -> Unit,
    initialDate: String = "",
) {
    var selected by rememberSaveable(initialDate) { mutableStateOf(initialDate.ifBlank { LocalDate.now().toString() }) }
    val week = selected.asDate().monday()
    var copy by remember { mutableStateOf(false) }
    var jump by remember { mutableStateOf(false) }
    var wholeWeek by rememberSaveable { mutableStateOf(false) }
    val schedule = remember(state.workouts) { state.workouts.groupBy { it.date.asDate() } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PageTitle("Calendrier", "Organisez vos journées d’entraînement.") }
        item {
            PistePanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selected = selected.asDate().minusWeeks(1).toString() }) {
                        Icon(Icons.Default.ChevronLeft, "Semaine précédente")
                    }
                    TextButton(onClick = { jump = true }, modifier = Modifier.weight(1f)) {
                        Text("${dateLabel(week.toString())} — ${dateLabel(week.plusDays(6).toString())}")
                    }
                    IconButton(onClick = { selected = selected.asDate().plusWeeks(1).toString() }) {
                        Icon(Icons.Default.ChevronRight, "Semaine suivante")
                    }
                }
                PisteWeekStrip(week, selected.asDate(), schedule) { selected = it.toString() }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { selected = LocalDate.now().toString() }) { Text("Aujourd’hui") }
                    TextButton(onClick = { copy = true }) { Text("Répéter la semaine") }
                    FilledTonalButton(onClick = planning, shape = MaterialTheme.shapes.small) {
                        Icon(Icons.Default.EditCalendar, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Mode Planification")
                    }
                }
            }
        }
        item {
            AnimatedContent(
                targetState = selected,
                transitionSpec = { fadeIn(tween(PisteMotion.Enter)) togetherWith fadeOut(tween(PisteMotion.Exit)) },
                label = "Date du calendrier",
            ) { rawDate ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle(dateLabel(rawDate)) {
                        IconButton(onClick = { create(rawDate) }) { Icon(Icons.Default.Add, "Planifier ce jour") }
                    }
                    val sessions = schedule[rawDate.asDate()].orEmpty()
                    if (sessions.isEmpty()) {
                        EmptyState("Journée libre", "Ajoutez une séance à cette journée.") {
                            TextButton(onClick = { create(rawDate) }) { Text("Ajouter une séance") }
                        }
                    } else sessions.forEach { workout -> WorkoutCard(workout) { open(workout.id) } }
                }
            }
        }
        item { DisclosureHeader("Toute la semaine", wholeWeek, { wholeWeek = !wholeWeek }) }
        if (wholeWeek) {
            repeat(7) { index ->
                val day = week.plusDays(index.toLong())
                val sessions = schedule[day].orEmpty()
                item {
                    Column(
                        Modifier.fillMaxWidth()
                            .clickable { selected = day.toString() }
                            .padding(vertical = 6.dp)
                    ) {
                        Text(
                            dateLabel(day.toString()),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            if (sessions.isEmpty()) "—" else sessions.joinToString(" · ") { it.name },
                            modifier = Modifier.padding(top = 5.dp),
                        )
                    }
                }
            }
        }
    }
    if (jump)
        FormDialog("Aller à une date", { jump = false }, { jump = false }, "Afficher") {
            DateField("Date", selected) { selected = it }
        }
    if (copy) {
        var target by rememberSaveable { mutableStateOf(week.plusWeeks(1).toString()) }
        var repeats by rememberSaveable { mutableStateOf("1") }
        var error by remember { mutableStateOf<String?>(null) }
        FormDialog(
            "Répéter cette semaine",
            { copy = false },
            {
                val n = repeats.toIntOrNull()
                if (n == null || n !in 1..104) error = "Choisissez 1 à 104 semaines."
                else {
                    vm.action {
                        vm.repo.copyWeek(week, target.asDate(), n)
                        vm.notice("Semaines copiées.")
                    }
                    copy = false
                }
            },
            "Créer les copies",
        ) {
            Text("Le contenu prévu est copié. Les performances restent dans la semaine d’origine.")
            DateField("Première semaine cible", target) { target = it }
            Field("Nombre de semaines", repeats, { repeats = it }, true)
            ErrorText(error)
        }
    }
}

@Composable
fun HistoryScreen(state: CoachState, open: (String) -> Unit) {
    var sport by rememberSaveable { mutableStateOf("Tous") }
    var prep by rememberSaveable { mutableStateOf("") }
    var period by rememberSaveable { mutableStateOf(90) }
    var filters by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    val list =
        state.workouts
            .filter {
                it.status.isResult &&
                    (sport == "Tous" || it.sport.label == sport) &&
                    (prep.isBlank() || it.preparationId == prep) &&
                    (period == 0 || it.date.asDate() >= today.minusDays(period.toLong()))
            }
            .sortedByDescending { it.date }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 100.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            PageTitle("Historique", "Séances terminées ou partiellement réalisées.")
            DisclosureHeader("Filtres", filters, { filters = !filters })
            if (filters) PistePanel {
                Choice("Sport", sport, listOf("Tous") + Sport.entries.map { it.label }, change = { sport = it })
                Choice("Période", period, listOf(7, 30, 90, 365, 0), text = { if (it == 0) "Tout" else "$it jours" }, change = { period = it })
                Choice(
                    "Préparation", prep, listOf("") + state.preparations.map { it.id },
                    text = { id -> state.preparations.find { it.id == id }?.name ?: "Toutes" },
                    change = { prep = it },
                )
            }
        }
        item { SectionTitle("Résultats · ${list.size}") }
        if (list.isEmpty())
            item {
                EmptyState(
                    "Le carnet attend vos séances",
                    "Vos séances terminées ou partiellement réalisées apparaîtront ici.",
                )
            }
        else items(list, key = { it.id }) { w -> WorkoutCard(w, Modifier.animateItem()) { open(w.id) } }
    }
}

@Composable
fun TemplatesScreen(
    vm: CoachViewModel,
    state: CoachState,
    schedule: (String) -> Unit,
    edit: (String) -> Unit,
) {
    var delete by remember { mutableStateOf<WorkoutTemplate?>(null) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            PageTitle("Modèles de séances", "Retrouvez vos séances réutilisables.")
            Button(onClick = { edit("new") }) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(6.dp))
                Text("Créer un modèle")
            }
        }
        if (state.templates.isEmpty())
            item {
                EmptyState(
                    "Votre bibliothèque de séances",
                    "Enregistrez une séance comme modèle ou créez-en un ici.",
                )
            }
        items(state.templates, key = { it.id }) { t ->
            PistePanel(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PisteTile(t.sport.icon, t.sport.ink())
                    Column {
                        Text(t.name, style = MaterialTheme.typography.titleMedium)
                        Text(t.sport.label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { schedule(t.id) }) { Text("Planifier") }
                    TextButton(onClick = { edit(t.id) }) { Text("Modifier") }
                    TextButton(
                        onClick = {
                            vm.action {
                                vm.repo.dao.putTemplate(
                                    t.copy(id = newId(), name = "${t.name} (copie)")
                                )
                            }
                        }
                    ) {
                        Text("Dupliquer")
                    }
                    TextButton(onClick = { delete = t }) { Text("Supprimer") }
                }
            }
        }
    }
    delete?.let { t ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("Supprimer ce modèle ?") },
            text = {
                Text("Les séances déjà planifiées sont indépendantes et conservent leur contenu.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.action { vm.repo.dao.deleteTemplate(t.id) }
                        delete = null
                    }
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Annuler") } },
        )
    }
}
