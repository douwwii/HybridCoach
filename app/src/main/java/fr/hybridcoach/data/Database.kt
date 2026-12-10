package fr.hybridcoach.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import fr.hybridcoach.domain.*
import fr.hybridcoach.garmin.*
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
    val plannedDate: String? = null,
    val plannedTime: String? = null,
    @ColumnInfo(defaultValue = "'MANUAL'") val source: String = "MANUAL",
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

@Entity(tableName = "athleteSettings")
data class AthleteSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val profileJson: String,
    val theme: String,
)

const val DATABASE_VERSION = 5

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
    @Query("SELECT * FROM athleteSettings WHERE id=1")
    fun settingsFlow(): Flow<AthleteSettingsEntity?>

    @Query("SELECT * FROM athleteSettings WHERE id=1")
    suspend fun settings(): AthleteSettingsEntity?

    @Upsert suspend fun putSettings(value: AthleteSettingsEntity)

    @Query("SELECT * FROM exercises ORDER BY id") suspend fun allExercises(): List<Exercise>

    @Query("SELECT * FROM templates ORDER BY id") suspend fun allTemplates(): List<WorkoutTemplate>

    @Query("SELECT * FROM goals ORDER BY id") suspend fun allGoals(): List<TrainingGoal>

    @Query("SELECT * FROM preparations ORDER BY id")
    suspend fun allPreparations(): List<TrainingPreparation>

    @Query("SELECT * FROM subGoals ORDER BY id") suspend fun allSubGoals(): List<PreparationSubGoal>

    @Query("SELECT * FROM workoutSubGoals ORDER BY workoutId,subGoalId")
    suspend fun allLinks(): List<WorkoutSubGoal>

    @Query("SELECT * FROM garminSync ORDER BY accountId")
    suspend fun allGarminSync(): List<GarminSyncEntity>

    @Query("DELETE FROM garminActivities") suspend fun clearGarminActivities()

    @Query("DELETE FROM garminSync") suspend fun clearGarminSync()

    @Query("DELETE FROM results") suspend fun clearResults()

    @Query("DELETE FROM workoutSubGoals") suspend fun clearAllLinks()

    @Query("DELETE FROM workouts") suspend fun clearWorkouts()

    @Query("DELETE FROM subGoals") suspend fun clearSubGoals()

    @Query("DELETE FROM preparations") suspend fun clearPreparations()

    @Query("DELETE FROM goals") suspend fun clearGoals()

    @Query("DELETE FROM templates") suspend fun clearTemplates()

    @Query("DELETE FROM exercises") suspend fun clearExercises()

    @Query("SELECT * FROM garminActivities ORDER BY remoteId DESC")
    fun garminActivities(): Flow<List<GarminActivityEntity>>

    @Query("SELECT * FROM garminSync") fun garminSync(): Flow<List<GarminSyncEntity>>

    @Query("SELECT * FROM garminActivities WHERE `key`=:key")
    suspend fun garminActivity(key: String): GarminActivityEntity?

    @Query("SELECT * FROM garminActivities WHERE workoutId=:id")
    suspend fun garminForWorkout(id: String): GarminActivityEntity?

    @Query("SELECT * FROM garminSync WHERE accountId=:id")
    suspend fun syncForAccount(id: String): GarminSyncEntity?

    @Query("SELECT * FROM workouts ORDER BY date,name")
    suspend fun allWorkouts(): List<PlannedWorkout>

    @Query("SELECT * FROM garminActivities") suspend fun allGarmin(): List<GarminActivityEntity>

    @Query("SELECT * FROM results") suspend fun allResults(): List<ResultEntity>

    @Query(
        "UPDATE garminActivities SET `key` = :newAccount || ':' || remoteId, accountId = :newAccount WHERE accountId = :oldAccount"
    )
    suspend fun moveGarminAccount(oldAccount: String, newAccount: String)

    @Query("DELETE FROM garminSync WHERE accountId = :account")
    suspend fun deleteGarminSync(account: String)

    @Upsert suspend fun putGarmin(value: GarminActivityEntity)

    @Upsert suspend fun putSync(value: GarminSyncEntity)

    @Query("DELETE FROM results WHERE workoutId=:id") suspend fun deleteResult(id: String)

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

    @Query("DELETE FROM coachReceipts") suspend fun clearCoachReceipts()

    @Query("DELETE FROM coachUndo") suspend fun clearCoachUndo()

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
            GarminActivityEntity::class,
            GarminSyncEntity::class,
            AthleteSettingsEntity::class,
            CoachReceipt::class,
            CoachUndo::class,
        ],
    version = DATABASE_VERSION,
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

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) = ensureGarminSchema(db, emptySet())
}

private fun ensureGarminSchema(db: SupportSQLiteDatabase, existingColumns: Set<String>) {
    if ("plannedDate" !in existingColumns) db.execSQL("ALTER TABLE workouts ADD COLUMN plannedDate TEXT")
    if ("plannedTime" !in existingColumns) db.execSQL("ALTER TABLE workouts ADD COLUMN plannedTime TEXT")
    if ("source" !in existingColumns) db.execSQL("ALTER TABLE workouts ADD COLUMN source TEXT NOT NULL DEFAULT 'MANUAL'")
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS garminActivities (`key` TEXT NOT NULL, accountId TEXT NOT NULL, remoteId TEXT NOT NULL, payload TEXT NOT NULL, fingerprint TEXT NOT NULL, workoutId TEXT, resolution TEXT NOT NULL, originalWorkout TEXT, originalResult TEXT, deleted INTEGER NOT NULL, PRIMARY KEY(`key`), FOREIGN KEY(workoutId) REFERENCES workouts(id) ON UPDATE NO ACTION ON DELETE SET NULL)"
    )
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS index_garminActivities_workoutId ON garminActivities(workoutId)"
    )
    db.execSQL(
        "CREATE INDEX IF NOT EXISTS index_garminActivities_accountId ON garminActivities(accountId)"
    )
    db.execSQL(
        "CREATE UNIQUE INDEX IF NOT EXISTS index_garminActivities_remoteId ON garminActivities(remoteId)"
    )
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS garminSync (accountId TEXT NOT NULL, revision INTEGER NOT NULL, syncedAt INTEGER NOT NULL, PRIMARY KEY(accountId))"
    )
}

/** Preferences join Room so restoring the complete carnet and profile is one atomic transaction. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) = ensureAthleteSettings(db)
}

private fun ensureAthleteSettings(db: SupportSQLiteDatabase) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS athleteSettings (id INTEGER NOT NULL, profileJson TEXT NOT NULL, theme TEXT NOT NULL, PRIMARY KEY(id))"
    )
}

// Version 3/4 existed in both branches. A direct migration keeps the data from either lineage.
val MIGRATION_3_5 = object : Migration(3, 5) {
    override fun migrate(db: SupportSQLiteDatabase) = mergeBranchSchemas(db)
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) = mergeBranchSchemas(db)
}

private fun mergeBranchSchemas(db: SupportSQLiteDatabase) {
    val columns = db.query("PRAGMA table_info(workouts)").use { cursor ->
        val name = cursor.getColumnIndexOrThrow("name")
        buildSet {
            while (cursor.moveToNext()) add(cursor.getString(name))
        }
    }
    ensureGarminSchema(db, columns)
    ensureAthleteSettings(db)
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS coachReceipts (id TEXT NOT NULL, sessionCount INTEGER NOT NULL, PRIMARY KEY(id))"
    )
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS coachUndo (id TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(id))"
    )
}
