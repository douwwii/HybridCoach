package fr.hybridcoach

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.hybridcoach.coach.*
import fr.hybridcoach.data.CoachDatabase
import fr.hybridcoach.data.CoachRepository
import fr.hybridcoach.data.CoachState
import fr.hybridcoach.data.PlannedWorkout
import fr.hybridcoach.domain.AthleteProfile
import fr.hybridcoach.domain.StepKind
import fr.hybridcoach.domain.Sport
import fr.hybridcoach.domain.SportMath
import fr.hybridcoach.domain.parsePlan
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PersonalCoachTest {
    private val start = LocalDate.of(2026, 12, 7)
    private val days = setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    private val strength = PlannedWorkout(name = "Force", date = "2026-12-10", sport = Sport.STRENGTH, planJson = "{}")

    @Test
    fun draftRespectsPreferenceAvailabilityAndDuration() {
        val draft = buildCoachWeek(start, days, 35, 30, DayOfWeek.SUNDAY, CoachState(workouts = listOf(strength)))
        assertEquals(listOf("2026-12-08", "2026-12-13"), draft.sessions.map { it.date })
        assertEquals(listOf(1440.0, 1800.0), draft.sessions.map { SportMath.plannedSeconds(parsePlan(it.planJson).running) })
    }

    @Test
    fun applyIsIdempotentAndRejectsAnOutdatedCalendar() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CoachDatabase::class.java).build()
        try {
            val repo = CoachRepository(db)
            val stale = buildCoachWeek(start, days, 35, 30, null, CoachState())
            repo.saveWorkout(strength, null, emptySet(), false)
            val conflict = runCatching { repo.applyCoachDraft(stale) }
            assertTrue(conflict.exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf(strength), db.dao().week(stale.start, stale.end))

            val current = buildCoachWeek(start, days, 35, 30, DayOfWeek.SUNDAY, CoachState(workouts = listOf(strength)))
            val receipt = repo.applyCoachDraft(current)
            assertEquals(receipt, repo.applyCoachDraft(current))
            assertEquals(current.sessions.size, receipt.sessionCount)
            assertEquals(current.sessions.size + 1, db.dao().week(current.start, current.end).size)
        } finally {
            db.close()
        }
    }

    @Test
    fun appliesACompletePreparationAndUndoesItWithoutReusingAnOperation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CoachDatabase::class.java).build()
        try {
            val repo = CoachRepository(db)
            val date = start.plusDays(2).toString()
            val phase = ProposedPhase("Endurance", date, start.plusWeeks(3).toString())
            val repeat = ProposedStep(StepKind.REPEAT, repetitions = 4,
                children = listOf(ProposedStep(StepKind.WORK, amount = 120.0)),
                recovery = ProposedStep(StepKind.RECOVERY, amount = 90.0))
            val session = ProposedSession(date, "Fractionné", Sport.RUN, running = listOf(
                ProposedStep(StepKind.WARMUP, amount = 600.0), repeat,
                ProposedStep(StepKind.COOLDOWN, amount = 480.0),
            ))
            val proposal = CoachReply("Préparation", listOf(session),
                ProposedPreparation("Premier 10 km", start.plusWeeks(3).toString(), 10.0, phases = listOf(phase)))
            val draft = requireNotNull(proposal.toDraft(start, CoachState(), AthleteProfile()))
            val saved = draft.sessions.single()
            assertEquals(1830.0, SportMath.plannedSeconds(parsePlan(saved.planJson).running), 0.1)
            val receipt = repo.applyCoachDraft(draft)
            assertEquals(1, receipt.sessionCount)
            assertEquals(draft.preparation, db.dao().preparation(saved.preparationId!!))
            assertEquals(draft.phases.map { it.id }, db.dao().subGoalIds(saved.id))
            repo.undoCoachDraft(draft.id)
            assertNull(db.dao().workout(saved.id))
            assertNull(db.dao().preparation(saved.preparationId))
            assertTrue(runCatching { repo.applyCoachDraft(draft) }.isFailure)
            assertNull(db.dao().workout(saved.id))
        } finally {
            db.close()
        }
    }

    @Test
    fun memoryExpiresAndCoachCannotEditCompletedWorkout() {
        assertTrue(CoachMemory(text = "Voyage", expires = start.toString()).active(start))
        assertFalse(CoachMemory(text = "Voyage", expires = start.toString()).active(start.plusDays(1)))
        val workout = strength.copy(status = fr.hybridcoach.domain.Status.DONE)
        val reply = CoachReply("Décalage", listOf(
            ProposedSession(start.plusDays(4).toString(), workout.name, workout.sport, editId = workout.id),
        ))
        assertTrue(runCatching {
            reply.toDraft(start, CoachState(workouts = listOf(workout)), AthleteProfile())
        }.isFailure)
    }

}
