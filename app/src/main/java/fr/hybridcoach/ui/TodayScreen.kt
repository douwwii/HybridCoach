package fr.hybridcoach.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.hybridcoach.R
import fr.hybridcoach.data.CoachState
import fr.hybridcoach.data.PlannedWorkout
import fr.hybridcoach.data.TrainingPreparation
import fr.hybridcoach.domain.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
internal fun TodayScreen(
    state: CoachState,
    open: (String) -> Unit,
    create: (String) -> Unit,
    calendar: (LocalDate) -> Unit,
    preparation: (String) -> Unit,
) {
    val today = LocalDate.now()
    var selectedRaw by rememberSaveable { mutableStateOf(today.toString()) }
    val selected = selectedRaw.asDate()
    val schedule = remember(state.workouts) { state.workouts.groupBy { it.date.asDate() } }
    val week = today.monday()
    val future = remember(state.workouts, today) {
        state.workouts.filter { it.date > today.toString() && it.status in listOf(Status.PLANNED, Status.POSTPONED) }
            .sortedBy { it.date }
            .take(6)
    }
    val currentPreparation = state.preparations.firstOrNull {
        !it.archived && today in it.start.asDate()..it.end.asDate()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 820.dp
        val contentPadding = if (maxWidth >= 600.dp) 28.dp else 16.dp
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(contentPadding, 14.dp, contentPadding, 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        selected.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH))
                            .uppercase(Locale.FRENCH),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (selected == today) "AUJOURD’HUI" else selected.dayOfWeek
                            .getDisplayName(java.time.format.TextStyle.FULL, Locale.FRENCH).uppercase(Locale.FRENCH),
                        Modifier.semantics { heading() },
                        style = if (split) MaterialTheme.typography.displayLarge else MaterialTheme.typography.displayMedium,
                    )
                }
            }
            if (split) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1.7f)) {
                            TodayWorkouts(selected, today, schedule, state.workouts, open, create)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TodayWeek(week, selected, schedule, future, open, calendar) { selectedRaw = it.toString() }
                            currentPreparation?.let { TodayPreparation(it, today, state, preparation) }
                        }
                    }
                }
            } else {
                item { TodayWorkouts(selected, today, schedule, state.workouts, open, create) }
                item { TodayWeek(week, selected, schedule, future, open, calendar) { selectedRaw = it.toString() } }
                currentPreparation?.let { item { TodayPreparation(it, today, state, preparation) } }
            }
        }
    }
}

@Composable
private fun TodayWorkouts(
    selected: LocalDate,
    today: LocalDate,
    schedule: Map<LocalDate, List<PlannedWorkout>>,
    all: List<PlannedWorkout>,
    open: (String) -> Unit,
    create: (String) -> Unit,
) {
    AnimatedContent(
        targetState = selected,
        transitionSpec = {
            (fadeIn(tween(PisteMotion.Enter)) + slideInHorizontally(tween(PisteMotion.Enter)) { width ->
                (if (targetState > initialState) width else -width) / 18
            }) togetherWith fadeOut(tween(PisteMotion.Exit))
        },
        label = "Séances du jour",
    ) { date ->
        val day = schedule[date].orEmpty()
        val active = all.filter { it.status == Status.ACTIVE }
        val candidates = if (date == today) (active + day).distinctBy { it.id } else day
        val lead = candidates.firstOrNull { it.status == Status.ACTIVE }
            ?: candidates.firstOrNull { it.priority == "Haute" && it.status in listOf(Status.PLANNED, Status.POSTPONED) }
            ?: candidates.firstOrNull { it.status in listOf(Status.PLANNED, Status.POSTPONED) && it.sport != Sport.REST }
            ?: candidates.firstOrNull()
        val others = candidates.filter { it.id != lead?.id }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PisteSessionFeature(lead, { open(it) }, { create(date.toString()) })
            if (others.isNotEmpty()) {
                SectionTitle(if (date == today) "Aussi aujourd’hui" else "Autres séances")
                others.forEach { workout -> WorkoutCard(workout) { open(workout.id) } }
            }
        }
    }
}

@Composable
private fun PisteSessionFeature(workout: PlannedWorkout?, open: (String) -> Unit, create: () -> Unit) {
    val isRun = workout?.sport in listOf(Sport.RUN, Sport.RACE)
    val coverInk = Color(0xFFFFF6E9)
    val plan = remember(workout?.planJson) { workout?.let { parsePlan(it.planJson) } }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 270.dp)
            .clip(MaterialTheme.shapes.large)
            .background(Color(0xFF25291C))
            .clickable(role = Role.Button) { if (workout != null) open(workout.id) else create() },
        contentAlignment = Alignment.BottomStart,
    ) {
        if (isRun) {
            Image(
                painterResource(R.drawable.piste_track), null, Modifier.matchParentSize(),
                alignment = Alignment.CenterEnd, contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(
                    if (isRun) listOf(Color(0xEE100E0A), Color(0x8C120E08), Color(0x160D0D09))
                    else listOf(Color(0xFF191D14), Color(0xFF333B25))
                )
            ).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB80D0D09)))),
        )
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(workout?.sport?.icon ?: Icons.Default.Bedtime, null,
                    Modifier.size(16.dp), tint = workout?.sport?.color ?: Lime)
                Text(
                    workout?.let { "${it.sport.label} · ${it.status.label}" }?.uppercase(Locale.FRENCH) ?: "ENTRAÎNEMENT",
                    color = coverInk, style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(
                workout?.name ?: "Journée libre",
                color = coverInk, style = MaterialTheme.typography.displayMedium,
            )
            val detail = when {
                workout == null -> "Aucune séance prévue."
                plan != null && plan.running.isNotEmpty() -> plan.running.joinToString(" · ") { blockSummary(it) }
                plan != null && plan.strength.isNotEmpty() -> "${plan.strength.size} exercices"
                else -> workout.description
            }
            if (detail.isNotBlank()) {
                Text(detail, color = coverInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Surface(color = Lime, contentColor = Color(0xFF171A10), shape = MaterialTheme.shapes.small) {
                Row(
                    Modifier.heightIn(min = 45.dp).padding(horizontal = 16.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when {
                            workout == null -> "Planifier une séance"
                            workout.status == Status.ACTIVE -> "Reprendre la séance"
                            workout.status.isResult -> "Voir le résultat"
                            else -> "Ouvrir la séance"
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun TodayWeek(
    week: LocalDate,
    selected: LocalDate,
    workouts: Map<LocalDate, List<PlannedWorkout>>,
    future: List<PlannedWorkout>,
    open: (String) -> Unit,
    calendar: (LocalDate) -> Unit,
    select: (LocalDate) -> Unit,
) {
    PistePanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("La semaine", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = { calendar(selected) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Ouvrir le calendrier") }
        }
        PisteWeekStrip(week, selected, workouts, select)
        if (future.isNotEmpty()) {
            HorizontalDivider()
            Text("À venir", style = MaterialTheme.typography.titleMedium)
            future.forEach { workout -> WorkoutCard(workout) { open(workout.id) } }
        } else {
            Text("Aucune séance à venir.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TodayPreparation(
    preparation: TrainingPreparation,
    today: LocalDate,
    state: CoachState,
    open: (String) -> Unit,
) {
    val goal = state.goals.firstOrNull { it.id == preparation.goalId }
    val start = preparation.start.asDate()
    val end = preparation.end.asDate()
    val deadline = goal?.raceDate?.asDate() ?: end
    val days = ChronoUnit.DAYS.between(today, deadline)
    val progress = ChronoUnit.DAYS.between(start, today).toFloat() /
        ChronoUnit.DAYS.between(start, end).coerceAtLeast(1)
    val animated by androidx.compose.animation.core.animateFloatAsState(
        progress.coerceIn(0f, 1f), tween(PisteMotion.Enter), label = "Temps écoulé de la préparation",
    )
    PistePanel(color = MaterialTheme.colorScheme.primaryContainer) {
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("PRÉPARATION EN COURS", color = ink, style = MaterialTheme.typography.labelSmall)
            Text(if (days >= 0) "J−$days" else "J+${-days}", color = ink, style = MaterialTheme.typography.labelMedium)
        }
        Text(preparation.name, color = ink, style = MaterialTheme.typography.titleLarge)
        LinearProgressIndicator(
            progress = { animated }, modifier = Modifier.fillMaxWidth(), color = ink, trackColor = ink.copy(alpha = 0.21f),
        )
        TextButton(onClick = { open(preparation.id) }, colors = ButtonDefaults.textButtonColors(contentColor = ink)) {
            Text("Voir la préparation")
            Spacer(Modifier.width(7.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp))
        }
    }
}
