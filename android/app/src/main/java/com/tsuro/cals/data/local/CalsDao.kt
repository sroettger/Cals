package com.tsuro.cals.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CalsDao {
    // ---- Profile -------------------------------------------------------------------------------
    @Query("SELECT * FROM user_profiles WHERE userId = :userId LIMIT 1")
    fun observeProfile(userId: String): Flow<ProfileEntity?>

    @Query("SELECT * FROM user_profiles WHERE userId = :userId LIMIT 1")
    suspend fun getProfile(userId: String): ProfileEntity?

    @Upsert
    suspend fun upsertProfile(profile: ProfileEntity)

    @Query("UPDATE user_profiles SET dirty = 0 WHERE userId = :userId AND mutationSeq = :mutationSeq")
    suspend fun markProfileClean(userId: String, mutationSeq: Long)

    // ---- Meals ---------------------------------------------------------------------------------
    @Query(
        """
        SELECT * FROM meal_logs
        WHERE userId = :userId AND dateKey = :dateKey AND deletedAtEpochMs IS NULL
        ORDER BY loggedAtEpochMs ASC
        """
    )
    fun observeMealsForDate(userId: String, dateKey: String): Flow<List<MealEntity>>

    @Query(
        """
        SELECT * FROM meal_logs
        WHERE userId = :userId AND dateKey >= :startDateKey AND dateKey <= :endDateKey AND deletedAtEpochMs IS NULL
        ORDER BY loggedAtEpochMs ASC
        """
    )
    fun observeMealsInRange(userId: String, startDateKey: String, endDateKey: String): Flow<List<MealEntity>>

    @Query(
        """
        SELECT * FROM meal_logs
        WHERE userId = :userId AND dateKey >= :startDateKey AND dateKey <= :endDateKey AND deletedAtEpochMs IS NULL
        ORDER BY loggedAtEpochMs ASC
        """
    )
    suspend fun getMealsInRange(userId: String, startDateKey: String, endDateKey: String): List<MealEntity>

    @Query("SELECT * FROM meal_logs WHERE id = :id LIMIT 1")
    suspend fun getMealById(id: String): MealEntity?

    @Query("SELECT * FROM meal_logs WHERE userId = :userId AND dirty = 1")
    suspend fun getDirtyMeals(userId: String): List<MealEntity>

    @Upsert
    suspend fun upsertMeals(meals: List<MealEntity>)

    @Upsert
    suspend fun upsertMeal(meal: MealEntity)

    @Query("UPDATE meal_logs SET dirty = 0 WHERE id = :id AND mutationSeq = :mutationSeq")
    suspend fun markMealClean(id: String, mutationSeq: Long)

    // ---- Daily Check-ins -----------------------------------------------------------------------
    @Query("SELECT * FROM daily_checkins WHERE userId = :userId AND dateKey = :dateKey LIMIT 1")
    fun observeCheckin(userId: String, dateKey: String): Flow<DailyCheckinEntity?>

    @Query(
        """
        SELECT * FROM daily_checkins
        WHERE userId = :userId AND dateKey >= :startDateKey AND dateKey <= :endDateKey
        ORDER BY dateKey ASC
        """
    )
    fun observeCheckinsInRange(userId: String, startDateKey: String, endDateKey: String): Flow<List<DailyCheckinEntity>>

    @Query("SELECT * FROM daily_checkins WHERE userId = :userId AND dateKey = :dateKey LIMIT 1")
    suspend fun getCheckin(userId: String, dateKey: String): DailyCheckinEntity?

    @Query("SELECT * FROM daily_checkins WHERE userId = :userId AND scaleWeightKg IS NOT NULL ORDER BY dateKey ASC")
    suspend fun getWeighedCheckins(userId: String): List<DailyCheckinEntity>

    @Query("SELECT * FROM daily_checkins WHERE userId = :userId AND dirty = 1")
    suspend fun getDirtyCheckins(userId: String): List<DailyCheckinEntity>

    @Upsert
    suspend fun upsertCheckin(checkin: DailyCheckinEntity)

    @Upsert
    suspend fun upsertCheckins(checkins: List<DailyCheckinEntity>)

    @Query("UPDATE daily_checkins SET dirty = 0 WHERE userId = :userId AND dateKey = :dateKey AND mutationSeq = :mutationSeq")
    suspend fun markCheckinClean(userId: String, dateKey: String, mutationSeq: Long)

    // ---- Favorites -----------------------------------------------------------------------------
    @Query(
        """
        SELECT * FROM favorite_meals
        WHERE userId = :userId AND deletedAtEpochMs IS NULL
        ORDER BY useCount DESC, updatedAtEpochMs DESC
        """
    )
    fun observeFavorites(userId: String): Flow<List<FavoriteMealEntity>>

    @Query("SELECT * FROM favorite_meals WHERE userId = :userId AND deletedAtEpochMs IS NULL")
    suspend fun getActiveFavorites(userId: String): List<FavoriteMealEntity>

    @Query("SELECT * FROM favorite_meals WHERE id = :id LIMIT 1")
    suspend fun getFavoriteById(id: String): FavoriteMealEntity?

    @Query("SELECT * FROM favorite_meals WHERE userId = :userId AND dirty = 1")
    suspend fun getDirtyFavorites(userId: String): List<FavoriteMealEntity>

    @Upsert
    suspend fun upsertFavorite(fav: FavoriteMealEntity)

    @Upsert
    suspend fun upsertFavorites(favs: List<FavoriteMealEntity>)

    @Query("UPDATE favorite_meals SET dirty = 0 WHERE id = :id AND mutationSeq = :mutationSeq")
    suspend fun markFavoriteClean(id: String, mutationSeq: Long)

    // ---- Account wipe --------------------------------------------------------------------------
    @Query("DELETE FROM user_profiles WHERE userId = :userId")
    suspend fun clearProfilesForUser(userId: String)

    @Query("DELETE FROM meal_logs WHERE userId = :userId")
    suspend fun clearMealsForUser(userId: String)

    @Query("DELETE FROM daily_checkins WHERE userId = :userId")
    suspend fun clearCheckinsForUser(userId: String)

    @Query("DELETE FROM favorite_meals WHERE userId = :userId")
    suspend fun clearFavoritesForUser(userId: String)
}
