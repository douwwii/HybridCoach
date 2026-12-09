package fr.hybridcoach.coach

import fr.hybridcoach.data.CoachState
import fr.hybridcoach.data.PlannedWorkout
import fr.hybridcoach.data.TrainingGoal
import fr.hybridcoach.data.TrainingPreparation
import fr.hybridcoach.data.PreparationSubGoal
import fr.hybridcoach.domain.*
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal data class CoachDraft(
    val id: String,
    val start: String,
    val end: String,
    val calendar: String,
    val sessions: List<PlannedWorkout>,
    val edits: List<PlannedWorkout> = emptyList(),
    val goal: TrainingGoal? = null,
    val preparation: TrainingPreparation? = null,
    val phases: List<PreparationSubGoal> = emptyList(),
)

@Serializable
internal data class CoachUndoPayload(
    val created: List<String>,
    val previous: List<PlannedWorkout>,
    val appliedHash: String,
    val preparation: TrainingPreparation?,
    val goal: TrainingGoal?,
    val phases: List<PreparationSubGoal>,
    val links: Map<String, List<String>> = emptyMap(),
)

internal fun calendarSnapshot(workouts: List<PlannedWorkout>): String =
    MessageDigest.getInstance("SHA-256")
        .digest(codec.encodeToString(workouts.sortedBy { it.id }).encodeToByteArray())
        .joinToString("") { "%02x".format(it) }

internal fun buildCoachWeek(
    start: LocalDate,
    availableDays: Set<DayOfWeek>,
    availableMinutes: Int,
    comfortableMinutes: Int,
    preferredLongDay: DayOfWeek?,
    state: CoachState,
): CoachDraft {
    require(availableDays.isNotEmpty()) { "Choisissez au moins un jour disponible." }
    require(availableMinutes in 10..120 && comfortableMinutes in 10..120) {
        "Indiquez des durées de 10 à 120 minutes."
    }
    val end = start.plusDays(6)
    val existing = state.workouts.filter { it.date.asDate() in start..end }
    val busyDates = existing.filter { it.status != Status.CANCELLED }.map { it.date }.toSet()
    val candidates = (0L..6L).map(start::plusDays).filter {
        it.dayOfWeek in availableDays && it.toString() !in busyDates
    }
    val dates = (1 until (1 shl candidates.size))
        .asSequence()
        .map { mask -> candidates.filterIndexed { index, _ -> mask and (1 shl index) != 0 } }
        .filter { days -> days.size <= 3 && days.zipWithNext().none { (first, next) -> first.plusDays(1) == next } }
        .maxWithOrNull(compareBy<List<LocalDate>> { it.size }.thenBy {
            it.any { date -> date.dayOfWeek == preferredLongDay }
        })
    require(!dates.isNullOrEmpty()) { "Les créneaux choisis sont déjà occupés. Sélectionnez d’autres jours." }
    val longDay = dates.find { it.dayOfWeek == preferredLongDay } ?: dates.last()
    val recentFrom = start.minusDays(28)
    val recentMinutes = state.workouts
        .filter { it.sport in listOf(Sport.RUN, Sport.RACE) && it.status.isResult && it.date.asDate() in recentFrom..<start }
        .mapNotNull { state.results[it.id]?.durationSeconds?.decimal()?.takeIf { seconds -> seconds.isFinite() && seconds >= 600 } }
        .sorted()
    val observed = recentMinutes.takeIf { it.isNotEmpty() }?.let { it[it.lastIndex / 2] / 60 }
    val longest = minOf(availableMinutes, comfortableMinutes, observed?.toInt() ?: comfortableMinutes)
    val sessions = dates.map { date ->
        val minutes = if (date == longDay) longest else (longest * 4 / 5).coerceAtLeast(10)
        val easy = RunningStep(kind = StepKind.WORK, amount = (minutes - 8) * 60.0, targetKind = TargetKind.RPE, target = 3.0)
        val plan = WorkoutPlan(
            running = listOf(
                RunningStep(kind = StepKind.WARMUP, amount = 240.0),
                easy,
                RunningStep(kind = StepKind.COOLDOWN, amount = 240.0),
            ),
        )
        PlannedWorkout(
            name = if (date == longDay && dates.size > 1) "Sortie d’endurance" else "Footing facile",
            date = date.toString(),
            sport = Sport.RUN,
            description = "$minutes min. Gardez une allure qui permet de parler. Alternez marche et course si nécessaire.",
            planJson = codec.encodeToString(plan),
        )
    }
    return CoachDraft(newId(), start.toString(), end.toString(), calendarSnapshot(existing), sessions)
}
