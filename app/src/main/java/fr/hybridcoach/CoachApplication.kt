package fr.hybridcoach

import android.app.Application
import androidx.room.Room
import fr.hybridcoach.data.*

class CoachApplication : Application() {
    val repository by lazy {
        CoachRepository(
            Room.databaseBuilder(this, CoachDatabase::class.java, "hybrid-coach.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_3_5, MIGRATION_4_5)
                .build()
        )
    }
}
