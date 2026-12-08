package com.tsuro.cals.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProfileEntity::class,
        MealEntity::class,
        DailyCheckinEntity::class,
        FavoriteMealEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class CalsDatabase : RoomDatabase() {
    abstract fun dao(): CalsDao

    companion object {
        @Volatile private var instance: CalsDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_checkins ADD COLUMN workoutsJson TEXT NOT NULL DEFAULT '[]'")
            }
        }

        fun get(context: Context): CalsDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CalsDatabase::class.java,
                    "cals_offline.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
