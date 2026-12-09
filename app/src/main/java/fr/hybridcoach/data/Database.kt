package fr.hybridcoach.data

import androidx.room.*
import fr.hybridcoach.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "exercises")
data class Exercise(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val muscle: String,
    val secondary: String = "",
    val equipment: String = "",
    val movement: String = "",
    val custom: Boolean = false,
)

@Serializable
@Entity(tableName = "templates")
data class WorkoutTemplate(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val sport: Sport,
    val description: String = "",
    val planJson: String,
)

@Serializable
@Entity(tableName = "goals")
data class TrainingGoal(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val raceDate: String,
    val distanceKm: Double? = null,
    val targetSeconds: Int? = null,
    val priority: String = "",
    val notes: String = "",
)

@Serializable
@Entity(
    tableName = "preparations",
    foreignKeys =
        [
            ForeignKey(
                entity = TrainingGoal::class,
                parentColumns = ["id"],
                childColumns = ["goalId"],
                onDelete = ForeignKey.RESTRICT,
            )
        ],
    indices = [Index("goalId")],
)
data class TrainingPreparation(
    @PrimaryKey val id: String = newId(),
    val goalId: String,
    val name: String,
    val start: String,
    val end: String,
    val archived: Boolean = false,
)

@Serializable
@Entity(
    tableName = "workouts",
    foreignKeys =
        [
            ForeignKey(
                entity = TrainingPreparation::class,
                parentColumns = ["id"],
                childColumns = ["preparationId"],
                onDelete = ForeignKey.SET_NULL,
            )
        ],
    indices = [Index("preparationId"), Index("date"), Index("seriesId")],
)
data class PlannedWorkout(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val date: String,
    val sport: Sport,
    val description: String = "",
    val priority: String = "",
    val notes: String = "",
    val status: Status = Status.PLANNED,
    val preparationId: String? = null,
    val planJson: String,
    val seriesId: String? = null,
)

@Serializable
@Entity(
    tableName = "subGoals",
    foreignKeys =
        [
            ForeignKey(
                entity = TrainingPreparation::class,
                parentColumns = ["id"],
                childColumns = ["preparationId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
    indices = [Index("preparationId")],
)
data class PreparationSubGoal(
    @PrimaryKey val id: String = newId(),
    val preparationId: String,
    val name: String,
    val start: String,
    val end: String,
    val color: Int = 0,
)

@Serializable
@Entity(
    tableName = "workoutSubGoals",
    primaryKeys = ["workoutId", "subGoalId"],
    foreignKeys =
        [
            ForeignKey(
                entity = PlannedWorkout::class,
                parentColumns = ["id"],
                childColumns = ["workoutId"],
                onDelete = ForeignKey.CASCADE,
            ),
            ForeignKey(
                entity = PreparationSubGoal::class,
                parentColumns = ["id"],
                childColumns = ["subGoalId"],
                onDelete = ForeignKey.CASCADE,
            ),
        ],
    indices = [Index("subGoalId")],
)
data class WorkoutSubGoal(val workoutId: String, val subGoalId: String)

@Serializable
@Entity(
    tableName = "results",
    foreignKeys =
        [
            ForeignKey(
                entity = PlannedWorkout::class,
                parentColumns = ["id"],
                childColumns = ["workoutId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
)
data class ResultEntity(@PrimaryKey val workoutId: String, val payload: String)

class Converters {
    @TypeConverter fun sport(value: String): Sport = Sport.valueOf(value)

    @TypeConverter fun sport(value: Sport): String = value.name

    @TypeConverter fun status(value: String): Status = Status.valueOf(value)

    @TypeConverter fun status(value: Status): String = value.name
}

@Entity(tableName = "coachReceipts")
data class CoachReceipt(@PrimaryKey val id: String, val sessionCount: Int)

@Entity(tableName = "coachUndo")
data class CoachUndo(@PrimaryKey val id: String, val payload: String)

@Dao
interface CoachDao {
    @Query("SELECT * FROM exercises ORDER BY name COLLATE NOCASE")
    fun exercises(): Flow<List<Exercise>>

    @Query("SELECT * FROM workouts ORDER BY date, name") fun workouts(): Flow<List<PlannedWorkout>>

    @Query("SELECT * FROM templates ORDER BY name") fun templates(): Flow<List<WorkoutTemplate>>

    @Query("SELECT * FROM goals ORDER BY raceDate") fun goals(): Flow<List<TrainingGoal>>

    @Query("SELECT * FROM preparations ORDER BY start DESC")
    fun preparations(): Flow<List<TrainingPreparation>>

    @Query("SELECT * FROM results") fun results(): Flow<List<ResultEntity>>

    @Query("SELECT * FROM workouts WHERE id=:id") suspend fun workout(id: String): PlannedWorkout?

    @Query("SELECT * FROM results WHERE workoutId=:id")
    suspend fun result(id: String): ResultEntity?

    @Query("SELECT * FROM workouts WHERE date BETWEEN :start AND :end")
    suspend fun week(start: String, end: String): List<PlannedWorkout>

    @Query(
        "SELECT * FROM workouts WHERE seriesId=:series AND date>=:date AND status IN ('PLANNED','POSTPONED')"
    )
    suspend fun future(series: String, date: String): List<PlannedWorkout>

    @Query("SELECT * FROM subGoals ORDER BY start, name")
    fun subGoals(): Flow<List<PreparationSubGoal>>

    @Query("SELECT * FROM workoutSubGoals") fun workoutSubGoals(): Flow<List<WorkoutSubGoal>>

    @Query("SELECT * FROM subGoals WHERE id=:id")
    suspend fun subGoal(id: String): PreparationSubGoal?

    @Query("SELECT * FROM preparations WHERE id=:id")
    suspend fun preparation(id: String): TrainingPreparation?

    @Query("SELECT subGoalId FROM workoutSubGoals WHERE workoutId=:id")
    suspend fun subGoalIds(id: String): List<String>

    @Upsert suspend fun putSubGoal(value: PreparationSubGoal)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun putLinks(value: List<WorkoutSubGoal>)

    @Query("DELETE FROM workoutSubGoals WHERE workoutId=:id") suspend fun clearLinks(id: String)

    @Query("DELETE FROM subGoals WHERE id=:id") suspend fun deleteSubGoal(id: String)

    @Upsert suspend fun putExercise(value: Exercise)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun seedExercises(values: List<Exercise>)

    @Query("SELECT * FROM coachReceipts WHERE id=:id")
    suspend fun coachReceipt(id: String): CoachReceipt?

    @Insert suspend fun insertCoachReceipt(value: CoachReceipt)

    @Insert suspend fun insertCoachUndo(value: CoachUndo)

    @Query("SELECT * FROM coachUndo WHERE payload != '' ORDER BY rowid DESC LIMIT 1")
    fun latestCoachUndo(): Flow<CoachUndo?>

    @Query("SELECT * FROM coachUndo WHERE id=:id")
    suspend fun coachUndo(id: String): CoachUndo?

    @Query("UPDATE coachUndo SET payload = '' WHERE id=:id")
    suspend fun markCoachUndoComplete(id: String)

    @Query("SELECT * FROM goals WHERE id=:id") suspend fun goal(id: String): TrainingGoal?

    @Query("SELECT * FROM preparations WHERE goalId=:goalId")
    suspend fun preparationsForGoal(goalId: String): List<TrainingPreparation>

    @Query("SELECT * FROM subGoals WHERE preparationId=:id")
    suspend fun phasesForPreparation(id: String): List<PreparationSubGoal>

    @Query("SELECT * FROM workouts WHERE preparationId=:id")
    suspend fun workoutsForPreparation(id: String): List<PlannedWorkout>

    @Query("DELETE FROM preparations WHERE id=:id")
    suspend fun deleteCoachPreparation(id: String)

    @Query("DELETE FROM goals WHERE id=:id")
    suspend fun deleteCoachGoal(id: String)

    @Upsert suspend fun putWorkout(value: PlannedWorkout)

    @Upsert suspend fun putWorkouts(values: List<PlannedWorkout>)

    @Upsert suspend fun putTemplate(value: WorkoutTemplate)

    @Upsert suspend fun putGoal(value: TrainingGoal)

    @Upsert suspend fun putPreparation(value: TrainingPreparation)

    @Upsert suspend fun putResult(value: ResultEntity)

    @Query("DELETE FROM workouts WHERE id=:id") suspend fun deleteWorkout(id: String)

    @Query("DELETE FROM templates WHERE id=:id") suspend fun deleteTemplate(id: String)
}

@Database(
    entities =
        [
            Exercise::class,
            WorkoutTemplate::class,
            TrainingGoal::class,
            TrainingPreparation::class,
            PlannedWorkout::class,
            ResultEntity::class,
            PreparationSubGoal::class,
            WorkoutSubGoal::class,
            CoachReceipt::class,
            CoachUndo::class,
        ],
    version = 4,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class CoachDatabase : RoomDatabase() {
    abstract fun dao(): CoachDao
}

// Additive migration: existing workouts, structured plans and results are untouched.
val MIGRATION_1_2 =
    object : androidx.room.migration.Migration(1, 2) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS subGoals (id TEXT NOT NULL, preparationId TEXT NOT NULL, name TEXT NOT NULL, start TEXT NOT NULL, end TEXT NOT NULL, color INTEGER NOT NULL, PRIMARY KEY(id), FOREIGN KEY(preparationId) REFERENCES preparations(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_subGoals_preparationId ON subGoals(preparationId)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS workoutSubGoals (workoutId TEXT NOT NULL, subGoalId TEXT NOT NULL, PRIMARY KEY(workoutId, subGoalId), FOREIGN KEY(workoutId) REFERENCES workouts(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(subGoalId) REFERENCES subGoals(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_workoutSubGoals_subGoalId ON workoutSubGoals(subGoalId)"
            )
        }
    }


val MIGRATION_2_3 =
    object : androidx.room.migration.Migration(2, 3) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS coachReceipts (id TEXT NOT NULL, sessionCount INTEGER NOT NULL, PRIMARY KEY(id))"
            )
        }
    }


val MIGRATION_3_4 =
    object : androidx.room.migration.Migration(3, 4) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS coachUndo (id TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(id))")
        }
    }
