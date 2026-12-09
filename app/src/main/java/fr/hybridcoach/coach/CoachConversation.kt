package fr.hybridcoach.coach

import fr.hybridcoach.data.CoachState
import fr.hybridcoach.data.PlannedWorkout
import fr.hybridcoach.data.PreparationSubGoal
import fr.hybridcoach.data.TrainingGoal
import fr.hybridcoach.data.TrainingPreparation
import fr.hybridcoach.domain.*
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class CoachMemory(
    val id: String = newId(),
    val text: String,
    val expires: String? = null,
    val recorded: String = LocalDate.now().toString(),
    val followUpOn: String? = null,
) {
    fun active(today: LocalDate) = expires == null || LocalDate.parse(expires) >= today
}

internal data class CoachMemoryChange(val entry: CoachMemory, val remove: Boolean = false)

@Serializable
internal data class CoachMessage(val user: Boolean, val text: String)

@Serializable
internal data class CoachReply(
    val answer: String,
    val sessions: List<ProposedSession> = emptyList(),
    val preparation: ProposedPreparation? = null,
    val memory: String? = null,
    val memoryUntil: String? = null,
    val followUpOn: String? = null,
    val memoryId: String? = null,
    val forgetMemory: Boolean = false,
)

@Serializable
internal data class ProposedPreparation(
    val name: String,
    val raceDate: String,
    val distanceKm: Double? = null,
    val end: String? = null,
    val phases: List<ProposedPhase> = emptyList(),
)

@Serializable
internal data class ProposedPhase(val name: String, val start: String, val end: String)

@Serializable
internal data class ProposedSession(
    val date: String,
    val name: String,
    val sport: Sport,
    val description: String = "",
    val editId: String? = null,
    val running: List<ProposedStep> = emptyList(),
    val strength: List<ProposedExercise> = emptyList(),
)

@Serializable
internal data class ProposedExercise(val exerciseId: String, val sets: Int, val reps: String, val restSeconds: Int)

@Serializable
internal data class ProposedStep(
    val kind: StepKind,
    val durationKind: DurationKind = DurationKind.TIME,
    val amount: Double? = null,
    val targetKind: TargetKind = TargetKind.NONE,
    val target: Double? = null,
    val targetMax: Double? = null,
    val reference: String = "",
    val repetitions: Int = 1,
    val children: List<ProposedStep> = emptyList(),
    val recovery: ProposedStep? = null,
) {
    fun resolve(depth: Int = 0): RunningStep {
        require(depth <= 5 && children.size <= 50)
        require(targetMax == null || targetMax.isFinite())
        if (targetKind == TargetKind.REFERENCE) {
            require(reference in listOf("5 km", "10 km", "Seuil", "Semi", "Marathon"))
        }
        return RunningStep(
            kind = kind, durationKind = durationKind, amount = amount,
            targetKind = targetKind, target = target, targetMax = targetMax, reference = reference,
            repetitions = repetitions, children = children.map { it.resolve(depth + 1) },
            recovery = recovery?.resolve(depth + 1),
        )
    }
}

internal const val coachHorizonDays = 182L
internal val coachProtocol = Json { encodeDefaults = false }

internal fun CoachReply.toDraft(today: LocalDate, state: CoachState, profile: AthleteProfile): CoachDraft? {
    if (sessions.isEmpty()) return null
    require(sessions.size <= 120 && answer.length in 1..16000)
    val horizon = today.plusDays(coachHorizonDays - 1)
    val byId = state.workouts.associateBy { it.id }
    val start = sessions.minOf { LocalDate.parse(it.date) }
    val race = preparation?.let { LocalDate.parse(it.raceDate) }
    val lastSession = sessions.maxOf { LocalDate.parse(it.date) }
    val end = preparation?.end?.let(LocalDate::parse) ?: maxOf(lastSession, race ?: lastSession)
    require(start >= today && end in lastSession..horizon && (race == null || race in start..end))
    val goal = preparation?.let {
        require(it.name.isNotBlank() && (it.distanceKm == null || it.distanceKm in 0.1..500.0))
        TrainingGoal(name = it.name.take(120), raceDate = requireNotNull(race).toString(), distanceKm = it.distanceKm)
    }
    val prep = goal?.let {
        TrainingPreparation(goalId = it.id, name = it.name, start = start.toString(), end = end.toString())
    }
    val occupied = state.workouts.filter { it.status != Status.CANCELLED }.groupBy { it.date }
    val editIds = sessions.mapNotNull { it.editId }
    require(editIds.size == editIds.toSet().size)
    val existingEdits = editIds.map { id ->
        requireNotNull(byId[id]).also {
            require(it.date.asDate() in today..horizon && it.status in setOf(Status.PLANNED, Status.POSTPONED))
            require(it.id !in state.results)
        }
    }
    val exercises = state.exercises.associateBy { it.id }
    val generated = sessions.map { s ->
        val old = s.editId?.let(byId::get)
        require(s.name.isNotBlank() && s.running.size <= 70 && s.strength.size <= 30)
        require(old == null || (prep == null && old.sport == s.sport))
        require(occupied[s.date].orEmpty().none { it.id !in editIds } || old?.date == s.date) {
            "Une séance existe déjà à cette date. Demandez un autre créneau."
        }
        require(sessions.count { it.date == s.date } == 1) { "Deux propositions visent le même jour." }
        val plan = if (old != null && s.running.isEmpty() && s.strength.isEmpty()) parsePlan(old.planJson) else WorkoutPlan(
            running = s.running.map { SportMath.snapshot(it.resolve(), profile) },
            strength = s.strength.map { exercise ->
                val item = requireNotNull(exercises[exercise.exerciseId])
                StrengthExercise(exerciseId = item.id, name = item.name, muscle = item.muscle,
                    sets = exercise.sets, reps = exercise.reps, restSeconds = exercise.restSeconds)
            },
        )
        when (s.sport) {
            Sport.RUN, Sport.RACE -> require(plan.running.isNotEmpty() && plan.strength.isEmpty())
            Sport.STRENGTH -> require(plan.strength.isNotEmpty())
            Sport.REST -> require(plan.running.isEmpty() && plan.strength.isEmpty())
            Sport.OTHER -> require(plan.running.isNotEmpty())
        }
        validatePlan(plan)
        val base = old ?: PlannedWorkout(name = s.name, date = s.date, sport = s.sport, planJson = "", preparationId = prep?.id)
        base.copy(name = s.name.take(120), date = s.date, description = s.description.ifBlank { old?.description.orEmpty() }.take(1000), planJson = codec.encodeToString(plan))
    }
    val phases = preparation?.phases.orEmpty().also { require(it.size <= 16) }.map {
        val phaseStart = LocalDate.parse(it.start)
        val phaseEnd = LocalDate.parse(it.end)
        require(it.name.isNotBlank() && phaseStart in start..end && phaseEnd in phaseStart..end)
        PreparationSubGoal(preparationId = requireNotNull(prep).id, name = it.name.take(120), start = it.start, end = it.end)
    }
    val first = minOf(start, existingEdits.minOfOrNull { it.date.asDate() } ?: start)
    val last = maxOf(end, existingEdits.maxOfOrNull { it.date.asDate() } ?: end)
    return CoachDraft(
        newId(), first.toString(), last.toString(),
        calendarSnapshot(state.workouts.filter { it.date.asDate() in first..last }),
        generated.filterIndexed { index, _ -> sessions[index].editId == null },
        generated.filterIndexed { index, _ -> sessions[index].editId != null },
        goal, prep, phases,
    )
}
