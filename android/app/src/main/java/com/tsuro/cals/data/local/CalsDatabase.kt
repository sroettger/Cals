package com.tsuro.cals.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProfileEntity::class,
        MealEntity::class,
        DailyCheckinEntity::class,
        FavoriteMealEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class CalsDatabase : RoomDatabase() {
    abstract fun dao(): CalsDao

    companion object {
        @Volatile private var instance: CalsDatabase? = null

        fun get(context: Context): CalsDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CalsDatabase::class.java,
                    "cals_offline.db",
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
