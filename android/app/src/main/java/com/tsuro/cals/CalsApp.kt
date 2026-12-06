package com.tsuro.cals

import android.app.Application
import com.tsuro.cals.data.CalsRepository
import com.tsuro.cals.data.LocalThumbnailStore
import com.tsuro.cals.data.local.CalsDatabase
import com.tsuro.cals.data.remote.SessionStore
import com.tsuro.cals.data.remote.SupabaseClient
import com.tsuro.cals.domain.UsdaNutrientCatalog
import com.tsuro.cals.health.HealthConnectManager
import com.tsuro.cals.notifications.HydrationReminderScheduler

class AppContainer(app: Application) {
    val catalog: UsdaNutrientCatalog by lazy { UsdaNutrientCatalog.load() }
    val sessionStore: SessionStore by lazy { SessionStore(app) }
    val supabaseClient: SupabaseClient by lazy { SupabaseClient(sessionStore) }
    val database: CalsDatabase by lazy { CalsDatabase.get(app) }
    val thumbnailStore: LocalThumbnailStore by lazy { LocalThumbnailStore(app) }
    val healthConnect: HealthConnectManager by lazy { HealthConnectManager(app) }
    val repository: CalsRepository by lazy {
        CalsRepository(
            appContext = app,
            dao = database.dao(),
            supabase = supabaseClient,
            sessionStore = sessionStore,
            thumbnailStore = thumbnailStore,
            healthConnect = healthConnect,
            catalog = catalog,
        )
    }
}

class CalsApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        HydrationReminderScheduler.ensureChannel(this)
    }
}
