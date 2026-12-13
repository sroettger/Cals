package com.tsuro.cals.data

import com.tsuro.cals.data.remote.AnalyzeMealRequestDto
import com.tsuro.cals.data.remote.AuthSession
import com.tsuro.cals.data.remote.CoachContextDto
import com.tsuro.cals.data.remote.RemainingBudgetDto
import com.tsuro.cals.data.remote.SessionStore
import com.tsuro.cals.data.remote.SupabaseClient
import com.tsuro.cals.data.remote.TimestampUtil
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SyncAndClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun timestampUtilHandlesPostgresOffsetsAndSpaces() {
        val ms1 = TimestampUtil.parseEpochMillis("2026-12-06 14:30:00+00")
        val ms2 = TimestampUtil.parseEpochMillis("2026-12-06T14:30:00.000+00:00")
        val ms3 = TimestampUtil.parseEpochMillis("2026-12-06T14:30:00Z")
        assertEquals(ms3, ms1)
        assertEquals(ms3, ms2)
        assertEquals("2026-12-06T14:30:00Z", TimestampUtil.formatIsoUtc(ms1))
    }

    @Test
    fun supabaseSignUpBlocksInvalidTestDomains() = runTest {
        val store = SessionStore.inMemory()
        val client = SupabaseClient(store, server.url("/").toString(), "anon-key", OkHttpClient())

        val bad = client.signUpWithEmail("crawler@example.com", "secret123")
        assertTrue(bad.isFailure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun analyzeMealAndDeleteAccountObeyPlayStoreContract() = runTest {
        val initialSession = AuthSession(
            userId = "11111111-1111-1111-1111-111111111111",
            email = "athlete@gmail.com",
            accessToken = "valid-jwt",
            refreshToken = "refresh-jwt",
            expiresAtEpochSec = System.currentTimeMillis() / 1000L + 3600L,
        )
        val store = SessionStore.inMemory(initialSession)
        val client = SupabaseClient(store, server.url("/").toString(), "anon-key", OkHttpClient())

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "title": "Chicken & Rice",
                  "meal_type": "lunch",
                  "confidence": 0.88,
                  "items": [{"name":"Chicken breast","catalog_key":"chicken_breast","grams":180,"kcal":297,"protein_g":55.8,"carbs_g":0,"fat_g":6.5,"fiber_g":0}],
                  "chips": [{"id":"oil","question":"Cooking oil?","options":[{"label":"Spray","kcal_delta":0,"protein_delta":0,"carbs_delta":0,"fat_delta":0,"default":true},{"label":"1 tbsp olive oil","kcal_delta":119,"protein_delta":0,"carbs_delta":0,"fat_delta":13.5,"default":false}]}],
                  "drink": {"water_ml": 250, "caffeine_mg": 0},
                  "coach_note": "Solid high-protein post-workout meal."
                }
                """.trimIndent()
            )
        )

        val aiRes = client.analyzeMeal(
            AnalyzeMealRequestDto(
                mode = "text",
                text = "180g chicken breast and water",
                localTime = "2026-12-06T12:30:00",
                context = CoachContextDto(
                    physiqueMode = "cut",
                    remaining = RemainingBudgetDto(1400, 110, 140, 45, 22),
                ),
                catalogKeys = listOf("chicken_breast"),
            )
        )
        assertTrue(aiRes.isSuccess)
        assertEquals("Chicken & Rice", aiRes.getOrThrow().title)
        assertEquals(1, aiRes.getOrThrow().chips.size)

        // Server failure on delete-account MUST NOT clear local session
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"DB unavailable"}"""))
        val failedDel = client.deleteAccount()
        assertFalse(failedDel.isSuccess)
        assertNotNull("Session must remain intact if server delete fails", store.session.value)

        // Server success on delete-account clears local session
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        val okDel = client.deleteAccount()
        assertTrue(okDel.isSuccess)
        assertNull("Session must be cleared after server deletion succeeds", store.session.value)
    }

    @Test
    fun healthConnectWeightLookbackFallsBackFrom89dTo29dOn30DaySecurityException() = runTest {
        val attemptedWindows = mutableListOf<Long>()
        val (usedDays, result) = com.tsuro.cals.health.HealthConnectManager.runWithLookbackFallback { days ->
            attemptedWindows += days
            if (days > 30L) {
                throw SecurityException("Read time cannot be >30 days prior to permission grant without READ_HEALTH_DATA_HISTORY")
            }
            listOf(74.2, 74.0)
        }
        assertTrue(result.isSuccess)
        assertEquals(29L, usedDays)
        assertEquals(listOf(89L, 29L), attemptedWindows)
        assertEquals(listOf(74.2, 74.0), result.getOrThrow())
    }

    @Test
    fun healthConnectFriendlySourceLabelsRecognizeMajorSmartScales() {
        assertEquals("Withings", com.tsuro.cals.health.HealthConnectManager.friendlySourceLabel("com.withings.wiscale2"))
        assertEquals("Garmin Connect", com.tsuro.cals.health.HealthConnectManager.friendlySourceLabel("com.garmin.android.apps.connectmobile"))
        assertEquals("Fitbit", com.tsuro.cals.health.HealthConnectManager.friendlySourceLabel("com.fitbit.FitbitMobile"))
        assertEquals("Renpho", com.tsuro.cals.health.HealthConnectManager.friendlySourceLabel("com.renpho.health"))
        assertEquals("Customscale", com.tsuro.cals.health.HealthConnectManager.friendlySourceLabel("io.vendor.customscale"))
        assertNull(com.tsuro.cals.health.HealthConnectManager.friendlySourceLabel(null))
    }

    @Test
    fun analyzeMealSerializesMultiplePhotosUnderImagesBase64() = runTest {
        val initialSession = AuthSession(
            userId = "11111111-1111-1111-1111-111111111111",
            email = "athlete@gmail.com",
            accessToken = "valid-jwt",
            refreshToken = "refresh-jwt",
            expiresAtEpochSec = System.currentTimeMillis() / 1000L + 3600L,
        )
        val store = SessionStore.inMemory(initialSession)
        val client = SupabaseClient(store, server.url("/").toString(), "anon-key", OkHttpClient())

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"title":"Plate + Shake","meal_type":"lunch","confidence":0.9,"items":[],"chips":[],"drink":{"water_ml":300,"caffeine_mg":0},"coach_note":"Combined 2 photos."}"""
            )
        )

        val res = client.analyzeMeal(
            AnalyzeMealRequestDto(
                mode = "photo",
                imagesBase64 = listOf("/9j/PHOTO1=", "/9j/PHOTO2="),
                localTime = "2026-12-13T12:30:00",
                context = CoachContextDto(
                    physiqueMode = "maintain",
                    remaining = RemainingBudgetDto(1500, 100, 150, 50, 20),
                ),
                catalogKeys = listOf("chicken_breast"),
            )
        )
        assertTrue(res.isSuccess)
        val recordedBody = server.takeRequest().body.readUtf8()
        assertTrue(recordedBody.contains("\"images_base64\":[\"/9j/PHOTO1=\",\"/9j/PHOTO2=\"]"))
        assertFalse(recordedBody.contains("\"image_base64\":"))
    }
}
