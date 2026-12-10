package fr.hybridcoach

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.hybridcoach.data.CoachDatabase
import fr.hybridcoach.data.DATABASE_VERSION
import fr.hybridcoach.data.MIGRATION_3_5
import fr.hybridcoach.data.MIGRATION_4_5
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MergedSchemaMigrationTest {
    @Test
    fun coachDatabasesKeepHistoryWhenGarminIsAdded() = runBlocking {
        for (version in listOf(3, 4)) {
            val schema = requireNotNull(javaClass.getResourceAsStream("/legacy-piste/$version.json"))
                .bufferedReader().use { it.readText() }
            migrate("piste-$version", schema, version)
        }
    }

    @Test
    fun githubDatabaseKeepsGarminAndSettingsWhenCoachIsAdded() = runBlocking {
        val schema = File("schemas/fr.hybridcoach.data.CoachDatabase/4.json").readText()
        migrate("github-4", schema, 4)
    }

    private suspend fun migrate(name: String, raw: String, version: Int) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val filename = "migration-$name.db"
        val schema = JSONObject(raw).getJSONObject("database")
        val entities = schema.getJSONArray("entities")
        val tables = (0 until entities.length()).map { entities.getJSONObject(it) }
        val hasCoach = tables.any { it.getString("tableName") == "coachReceipts" }
        val hasUndo = tables.any { it.getString("tableName") == "coachUndo" }
        val file = context.getDatabasePath(filename)
        file.parentFile?.mkdirs()
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
                tables.forEach { entity ->
                    val table = entity.getString("tableName")
                    old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = entity.optJSONArray("indices") ?: JSONArray()
                    for (i in 0 until indices.length()) {
                        old.execSQL(indices.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) {
                    old.execSQL(setup.getString(i).replace("\${ROOM_MASTER_TABLE}", "room_master_table"))
                }
                if (hasCoach) {
                    old.execSQL("INSERT INTO coachReceipts (id, sessionCount) VALUES ('saved-coach', 2)")
                    if (hasUndo) old.execSQL("INSERT INTO coachUndo (id, payload) VALUES ('saved-coach', '{}')")
                } else {
                    old.execSQL("INSERT INTO garminSync (accountId, revision, syncedAt) VALUES ('saved-garmin', 7, 42)")
                    old.execSQL("INSERT INTO athleteSettings (id, profileJson, theme) VALUES (1, '{}', 'light')")
                }
                old.version = version
            }
            val merged = Room.databaseBuilder(context, CoachDatabase::class.java, filename)
                .addMigrations(MIGRATION_3_5, MIGRATION_4_5)
                .build()
            try {
                assertEquals(DATABASE_VERSION, merged.openHelper.writableDatabase.version)
                val dao = merged.dao()
                if (hasCoach) {
                    assertEquals(2, dao.coachReceipt("saved-coach")?.sessionCount)
                    assertTrue(dao.allGarminSync().isEmpty())
                    if (hasUndo) assertEquals("{}", dao.coachUndo("saved-coach")?.payload)
                } else {
                    assertEquals(7L, dao.allGarminSync().single().revision)
                    assertEquals("light", dao.settings()?.theme)
                    assertNull(dao.coachReceipt("saved-coach"))
                }
            } finally {
                merged.close()
            }
        } finally {
            context.deleteDatabase(filename)
        }
    }
}
