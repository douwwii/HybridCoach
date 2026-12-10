package fr.hybridcoach.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.hybridcoach.coach.CoachDraft
import fr.hybridcoach.coach.buildCoachWeek
import fr.hybridcoach.data.CoachState
import fr.hybridcoach.domain.codec
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.serialization.encodeToString

private fun DayOfWeek.frenchName() = getDisplayName(TextStyle.FULL, Locale.FRENCH)
private fun LocalDate.coachLabel() = "${dayOfWeek.frenchName()} $dayOfMonth/$monthValue"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalCoachScreen(
    vm: CoachViewModel,
    state: CoachState,
    openCalendar: () -> Unit,
) {
    val preferred by vm.preferences.preferredLongRunDay.collectAsStateWithLifecycle(initialValue = null)
    val generating by vm.coachGenerating.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf("Conseils") }
    var useMemory by rememberSaveable { mutableStateOf(true) }
    var advice by rememberSaveable { mutableStateOf<String?>(null) }
    var draftJson by rememberSaveable { mutableStateOf<String?>(null) }
    var receiptCount by rememberSaveable { mutableStateOf<Int?>(null) }
    val draft = remember(draftJson) { draftJson?.let { codec.decodeFromString<CoachDraft>(it) } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PageTitle("Mon coach")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Conseils", "Planifier", "Mémoire", "Dialogue").forEach { label ->
                FilterChip(
                    selected = section == label, onClick = { section = label },
                    label = { Text(if (label == "Dialogue") "Discuter avec le coach IA" else label) },
                )
            }
        }
        if (section == "Conseils" || section == "Planifier") {
            Text("Coach guidé sur cet appareil", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (section != "Mémoire") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(checked = useMemory, enabled = !generating, onCheckedChange = {
                    vm.resetCoachConversation()
                    useMemory = it
                    advice = null
                    draftJson = null
                })
                Text("Utiliser ma mémoire", Modifier.padding(top = 12.dp))
            }
        }
        val sections = rememberSaveableStateHolder()
        AnimatedContent(
            targetState = section,
            transitionSpec = { fadeIn(tween(PisteMotion.Enter)) togetherWith fadeOut(tween(PisteMotion.Exit)) },
            label = "Rubriques du coach",
        ) { visibleSection ->
            sections.SaveableStateProvider(visibleSection) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (visibleSection) {
                        "Dialogue" -> CoachDialogue(vm, useMemory, openCalendar)
                        "Conseils" -> {
                            Text("Sur quoi voulez-vous faire le point ?")
                            OutlinedButton(onClick = {
                                val day = preferred.takeIf { useMemory }
                                advice = if (day == null) {
                                    "Gardez le jour où vous avez le plus de temps et arrivez reposé. Choisissez un effort qui permet de parler."
                                } else {
                                    "Vous préférez le ${day.frenchName()} pour la sortie longue. Vérifiez le temps disponible et la séance de la veille. Gardez un effort qui permet de parler."
                                }
                            }) { Text("Préparer ma sortie d’endurance") }
                            OutlinedButton(onClick = {
                                advice = "Regardez les prochains créneaux libres. S’il faut rapprocher deux efforts exigeants pour récupérer la séance, privilégiez une sortie facile ou reprenez le programme à la séance suivante."
                            }) { Text("J’ai manqué une séance") }
                            OutlinedButton(onClick = {
                                advice = "Repérez d’abord le créneau que vous pouvez réellement tenir et le terrain accessible. Vous pouvez garder l’intention de la séance en suivant le temps et le ressenti."
                            }) { Text("Je pars en déplacement") }
                            advice?.let { PistePanel { Text(it) } }
                        }
                        "Planifier" -> {
                            val start = LocalDate.now()
                            CoachWeekForm(start) { days, minutes, comfortable ->
                                try {
                                    val generated = buildCoachWeek(start, days, minutes, comfortable, preferred.takeIf { useMemory }, state)
                                    draftJson = codec.encodeToString(generated)
                                    receiptCount = null
                                } catch (e: IllegalArgumentException) {
                                    draftJson = null
                                    vm.error.value = e.message
                                }
                            }
                            draft?.let { preview ->
                                HorizontalDivider()
                                Text("Aperçu de la semaine", style = MaterialTheme.typography.titleMedium)
                                preview.sessions.forEach {
                                    Text("${LocalDate.parse(it.date).coachLabel()} · ${it.name}\n${it.description}")
                                }
                                Button(enabled = pending == 0, onClick = {
                                    vm.action {
                                        val receipt = vm.repo.applyCoachDraft(preview)
                                        receiptCount = receipt.sessionCount
                                        draftJson = null
                                    }
                                }) { Text("Ajouter au calendrier") }
                            }
                            receiptCount?.let {
                                PistePanel(color = MaterialTheme.colorScheme.primaryContainer) {
                                    Text("$it séance(s) ajoutée(s).", color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    TextButton(onClick = openCalendar) { Text("Ouvrir le calendrier") }
                                }
                            }
                        }
                        "Mémoire" -> {
                            Text("Jour préféré pour la sortie d’endurance", style = MaterialTheme.typography.titleMedium)
                            Text(preferred?.let { "Jour retenu · ${it.frenchName()}" } ?: "Aucun jour enregistré.")
                            DayOfWeek.entries.forEach { day ->
                                FilterChip(
                                    selected = preferred == day,
                                    enabled = pending == 0 && !generating,
                                    onClick = {
                                        vm.resetCoachConversation()
                                        advice = null
                                        draftJson = null
                                        vm.action { vm.preferences.rememberLongRunDay(day) }
                                    },
                                    label = { Text(day.frenchName()) },
                                )
                            }
                            if (preferred != null) {
                                TextButton(enabled = pending == 0 && !generating, onClick = {
                                    vm.resetCoachConversation()
                                    advice = null
                                    draftJson = null
                                    vm.action { vm.preferences.rememberLongRunDay(null) }
                                }) { Text("Oublier ce jour") }
                            }
                            CoachMemoryList(vm)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoachWeekForm(
    start: LocalDate,
    generate: (Set<DayOfWeek>, Int, Int) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var minutes by rememberSaveable { mutableStateOf("") }
    var comfortable by rememberSaveable { mutableStateOf("") }
    Text("Sélectionnez vos créneaux pour les sept prochains jours. Les jours déjà occupés sont réservés.")
    (0L..6L).map(start::plusDays).chunked(3).forEach { dates ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            dates.forEach { date ->
                val key = date.dayOfWeek.name
                FilterChip(
                    selected = key in selected,
                    onClick = { selected = ArrayList(if (key in selected) selected - key else selected + key) },
                    label = { Text("${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.FRENCH)} ${date.dayOfMonth}") },
                )
            }
        }
    }
    OutlinedTextField(
        value = minutes,
        onValueChange = { minutes = it.take(3) },
        label = { Text("Minutes disponibles par sortie") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    OutlinedTextField(
        value = comfortable,
        onValueChange = { comfortable = it.take(3) },
        label = { Text("Durée confortable en minutes") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    Button(
        enabled = selected.isNotEmpty() && minutes.toIntOrNull() != null && comfortable.toIntOrNull() != null,
        onClick = { generate(selected.map(DayOfWeek::valueOf).toSet(), minutes.toInt(), comfortable.toInt()) },
    ) { Text("Préparer ma semaine") }
}
