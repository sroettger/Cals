package com.tsuro.cals.data.remote

import com.tsuro.cals.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

class SupabaseClient(
    private val sessionStore: SessionStore,
    baseUrl: String = BuildConfig.SUPABASE_URL,
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY,
    httpClient: OkHttpClient? = null,
) {
    private val baseUrl = baseUrl.trimEnd('/')
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val refreshMutex = Mutex()
    private val secureRandom = SecureRandom()

    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val postgrestWriteJson = Json(json) {
        explicitNulls = true
        encodeDefaults = true
    }

    private val fallbackDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            try {
                return Dns.SYSTEM.lookup(hostname)
            } catch (sysErr: UnknownHostException) {
                val resolved = runCatching { resolveViaCloudflareDoh(hostname) }.getOrNull().orEmpty()
                if (resolved.isNotEmpty()) return resolved
                throw sysErr
            }
        }

        private fun resolveViaCloudflareDoh(hostname: String): List<InetAddress> {
            val encodedHost = URLEncoder.encode(hostname, StandardCharsets.UTF_8.name())
            val conn = (URL("https://1.1.1.1/dns-query?name=$encodedHost&type=A")
                .openConnection() as HttpsURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("Accept", "application/dns-json")
            }
            return try {
                if (conn.responseCode !in 200..299) return emptyList()
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val root = json.parseToJsonElement(raw).jsonObject
                val answers = root["Answer"]?.jsonArray ?: return emptyList()
                answers.mapNotNull { item ->
                    val obj = item.jsonObject
                    val type = obj["type"]?.jsonPrimitive?.content?.toIntOrNull()
                    val ip = obj["data"]?.jsonPrimitive?.content
                    if (type == 1 && !ip.isNullOrBlank()) InetAddress.getByName(ip) else null
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private val http: OkHttpClient = httpClient ?: OkHttpClient.Builder()
        .dns(fallbackDns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    // ---- Authentication ------------------------------------------------------------------------

    fun buildGoogleOAuthUrl(): String {
        val verifierBytes = ByteArray(32)
        secureRandom.nextBytes(verifierBytes)
        val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(verifierBytes)
        sessionStore.savePkceVerifier(verifier)

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(StandardCharsets.US_ASCII))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)

        return "$baseUrl/auth/v1/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("provider", "google")
            .addQueryParameter("redirect_to", "cals://auth-callback")
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .build()
            .toString()
    }

    suspend fun handleOAuthRedirect(urlString: String): Result<AuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = urlString.trim()
                .replaceFirst(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://"), "https://")
            val parsedUrl = normalized.toHttpUrlOrNull()
                ?: error("Invalid OAuth callback URL")

            val fragmentParams = parseFormParams(parsedUrl.encodedFragment)
            val errDesc = parsedUrl.queryParameter("error_description")
                ?: fragmentParams["error_description"]
            val errCode = parsedUrl.queryParameter("error")
                ?: fragmentParams["error"]
            if (!errDesc.isNullOrBlank() || !errCode.isNullOrBlank()) {
                sessionStore.consumePkceVerifier()
                error(errDesc ?: errCode ?: "OAuth sign-in failed")
            }

            val code = parsedUrl.queryParameter("code")
            if (!code.isNullOrBlank()) {
                val verifier = sessionStore.consumePkceVerifier()
                    ?: error("Missing OAuth PKCE verifier. Please try signing in again.")
                val payload = buildJsonObject {
                    put("auth_code", code)
                    put("code_verifier", verifier)
                }.toString()
                val req = Request.Builder()
                    .url("$baseUrl/auth/v1/token?grant_type=pkce")
                    .header("apikey", anonKey)
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                return@runCatching http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val parsed = runCatching { json.decodeFromString<AuthTokenResponseDto>(raw) }.getOrNull()
                    if (!resp.isSuccessful || parsed?.accessToken == null || parsed.user == null) {
                        error(
                            parsed?.errorDescription
                                ?: parsed?.msg
                                ?: parsed?.error
                                ?: "OAuth token exchange failed (${resp.code})"
                        )
                    }
                    val session = AuthSession(
                        userId = parsed.user.id,
                        email = parsed.user.email,
                        accessToken = parsed.accessToken,
                        refreshToken = parsed.refreshToken.orEmpty(),
                        expiresAtEpochSec = System.currentTimeMillis() / 1000L + parsed.expiresIn,
                    )
                    sessionStore.saveSession(session)
                    session
                }
            }

            sessionStore.consumePkceVerifier()
            val access = fragmentParams["access_token"]
                ?: error("OAuth callback did not contain an authorization code or access token.")
            val refresh = fragmentParams["refresh_token"].orEmpty()
            val expiresIn = fragmentParams["expires_in"]?.toLongOrNull() ?: 3600L

            val userReq = Request.Builder()
                .url("$baseUrl/auth/v1/user")
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $access")
                .get()
                .build()

            http.newCall(userReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("Failed to verify OAuth session (${resp.code})")
                }
                val user = json.decodeFromString<AuthUserDto>(body)
                val session = AuthSession(
                    userId = user.id,
                    email = user.email,
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtEpochSec = System.currentTimeMillis() / 1000L + expiresIn,
                )
                sessionStore.saveSession(session)
                session
            }
        }
    }

    private fun parseFormParams(encoded: String?): Map<String, String> {
        if (encoded.isNullOrBlank()) return emptyMap()
        return encoded.split("&").mapNotNull { part ->
            val idx = part.indexOf("=")
            if (idx <= 0) null
            else {
                val k = URLDecoder.decode(part.substring(0, idx), StandardCharsets.UTF_8.name())
                val v = URLDecoder.decode(part.substring(idx + 1), StandardCharsets.UTF_8.name())
                k to v
            }
        }.toMap()
    }

    suspend fun signInWithEmail(email: String, password: String): Result<AuthSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = buildJsonObject {
                    put("email", email.trim())
                    put("password", password)
                }.toString()

                val req = Request.Builder()
                    .url("$baseUrl/auth/v1/token?grant_type=password")
                    .header("apikey", anonKey)
                    .post(payload.toRequestBody(jsonMedia))
                    .build()

                http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val parsed = runCatching { json.decodeFromString<AuthTokenResponseDto>(raw) }.getOrNull()
                    if (!resp.isSuccessful || parsed?.accessToken == null || parsed.user == null) {
                        error(
                            parsed?.errorDescription
                                ?: parsed?.msg
                                ?: parsed?.error
                                ?: "Sign-in failed (${resp.code})"
                        )
                    }
                    val session = AuthSession(
                        userId = parsed.user.id,
                        email = parsed.user.email ?: email.trim(),
                        accessToken = parsed.accessToken,
                        refreshToken = parsed.refreshToken.orEmpty(),
                        expiresAtEpochSec = System.currentTimeMillis() / 1000L + parsed.expiresIn,
                    )
                    sessionStore.saveSession(session)
                    session
                }
            }
        }

    suspend fun signUpWithEmail(email: String, password: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanedEmail = email.trim()
                val domain = cleanedEmail.substringAfterLast('@', "").lowercase()
                if (!domain.contains('.') ||
                    domain in setOf("example.com", "example.org", "example.net", "test.com", "localhost", "invalid") ||
                    domain.endsWith(".invalid") ||
                    domain.endsWith(".test") ||
                    domain.endsWith(".example")
                ) {
                    error("Please enter a valid personal email address.")
                }

                val payload = buildJsonObject {
                    put("email", cleanedEmail)
                    put("password", password)
                }.toString()

                val req = Request.Builder()
                    .url("$baseUrl/auth/v1/signup")
                    .header("apikey", anonKey)
                    .post(payload.toRequestBody(jsonMedia))
                    .build()

                http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val parsed = runCatching { json.decodeFromString<AuthTokenResponseDto>(raw) }.getOrNull()
                    if (!resp.isSuccessful) {
                        error(
                            parsed?.errorDescription
                                ?: parsed?.msg
                                ?: parsed?.error
                                ?: "Sign-up failed (${resp.code})"
                        )
                    }
                    if (parsed?.accessToken != null && parsed.user != null) {
                        sessionStore.saveSession(
                            AuthSession(
                                userId = parsed.user.id,
                                email = parsed.user.email ?: cleanedEmail,
                                accessToken = parsed.accessToken,
                                refreshToken = parsed.refreshToken.orEmpty(),
                                expiresAtEpochSec = System.currentTimeMillis() / 1000L + parsed.expiresIn,
                            )
                        )
                        true
                    } else {
                        false
                    }
                }
            }
        }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val token = sessionStore.session.value?.accessToken
        if (!token.isNullOrBlank()) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/auth/v1/logout")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .post("{}".toRequestBody(jsonMedia))
                    .build()
                http.newCall(req).execute().close()
            }
        }
        sessionStore.clear()
    }

    /**
     * Calls the `delete-account` Edge Function. Only clears session AFTER server-side deletion
     * succeeds (mandatory Play Store Data Deletion policy).
     */
    suspend fun deleteAccount(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            executeAuthenticated { token ->
                Request.Builder()
                    .url("$baseUrl/functions/v1/delete-account")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .post("{}".toRequestBody(jsonMedia))
                    .build()
            }.use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching { json.decodeFromString<EdgeErrorDto>(raw) }.getOrNull()
                    error(err?.error ?: err?.message ?: "Account deletion failed (${resp.code})")
                }
            }
            sessionStore.clear()
        }
    }

    private suspend fun validToken(force: Boolean = false): String? {
        val current = sessionStore.session.value ?: return null
        val nowSec = System.currentTimeMillis() / 1000L
        if (!force && current.expiresAtEpochSec - nowSec > 90L) {
            return current.accessToken
        }
        if (current.refreshToken.isBlank()) {
            return if (force || current.expiresAtEpochSec <= nowSec) null else current.accessToken
        }
        return refreshMutex.withLock {
            val freshCheck = sessionStore.session.value ?: return@withLock null
            val freshNow = System.currentTimeMillis() / 1000L
            if (!force && freshCheck.expiresAtEpochSec - freshNow > 90L) {
                return@withLock freshCheck.accessToken
            }
            if (force && freshCheck.accessToken != current.accessToken &&
                freshCheck.expiresAtEpochSec - freshNow > 90L
            ) {
                return@withLock freshCheck.accessToken
            }
            if (freshCheck.refreshToken.isBlank()) {
                return@withLock null
            }
            withContext(Dispatchers.IO) {
                val payload = buildJsonObject {
                    put("refresh_token", freshCheck.refreshToken)
                }.toString()
                val req = Request.Builder()
                    .url("$baseUrl/auth/v1/token?grant_type=refresh_token")
                    .header("apikey", anonKey)
                    .post(payload.toRequestBody(jsonMedia))
                    .build()
                try {
                    http.newCall(req).execute().use { resp ->
                        if (resp.code == 400 || resp.code == 401) {
                            sessionStore.clear()
                            return@use null
                        }
                        if (!resp.isSuccessful) {
                            return@use if (!force && freshCheck.expiresAtEpochSec > System.currentTimeMillis() / 1000L) {
                                freshCheck.accessToken
                            } else {
                                null
                            }
                        }
                        val raw = resp.body?.string().orEmpty()
                        val parsed = json.decodeFromString<AuthTokenResponseDto>(raw)
                        val newAccess = parsed.accessToken ?: return@use null
                        val latest = sessionStore.session.value
                        if (latest == null || latest.userId != freshCheck.userId) {
                            return@use null
                        }
                        val updated = latest.copy(
                            accessToken = newAccess,
                            refreshToken = parsed.refreshToken?.takeIf { it.isNotBlank() } ?: latest.refreshToken,
                            expiresAtEpochSec = System.currentTimeMillis() / 1000L + parsed.expiresIn,
                        )
                        sessionStore.saveSession(updated)
                        updated.accessToken
                    }
                } catch (_: IOException) {
                    if (!force && freshCheck.expiresAtEpochSec > System.currentTimeMillis() / 1000L) {
                        freshCheck.accessToken
                    } else {
                        null
                    }
                }
            }
        }
    }

    private suspend fun executeAuthenticated(buildRequest: (token: String) -> Request): Response {
        val token = validToken(force = false) ?: throw IOException("Not signed in")
        val first = http.newCall(buildRequest(token)).execute()
        if (first.code != 401) return first
        first.close()
        val refreshed = validToken(force = true) ?: throw IOException("Session expired (401)")
        return http.newCall(buildRequest(refreshed)).execute()
    }

    // ---- PostgREST Sync ------------------------------------------------------------------------

    suspend fun fetchProfile(userId: String): UserProfileDto? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/rest/v1/user_profiles".toHttpUrl().newBuilder()
            .addQueryParameter("user_id", "eq.$userId")
            .addQueryParameter("select", "*")
            .build()
        executeAuthenticated { token ->
            Request.Builder()
                .url(url)
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $token")
                .get()
                .build()
        }.use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("fetchProfile failed (${resp.code})")
            json.decodeFromString<List<UserProfileDto>>(raw).firstOrNull()
        }
    }

    suspend fun upsertProfile(dto: UserProfileDto): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = postgrestWriteJson.encodeToString(dto)
            executeAuthenticated { token ->
                Request.Builder()
                    .url("$baseUrl/rest/v1/user_profiles?on_conflict=user_id")
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .header("Prefer", "resolution=merge-duplicates,return=minimal")
                    .post(body.toRequestBody(jsonMedia))
                    .build()
            }.use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun fetchMealsSince(userId: String, sinceIso: String?): List<MealLogDto> =
        fetchPaginated("meal_logs", userId, sinceIso) { raw ->
            json.decodeFromString(raw)
        }

    suspend fun upsertMeals(rows: List<MealLogDto>): Boolean = withContext(Dispatchers.IO) {
        if (rows.isEmpty()) return@withContext true
        runCatching {
            for (batch in rows.chunked(100)) {
                val body = postgrestWriteJson.encodeToString(batch)
                val ok = executeAuthenticated { token ->
                    Request.Builder()
                        .url("$baseUrl/rest/v1/meal_logs?on_conflict=id")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .header("Prefer", "resolution=merge-duplicates,return=minimal")
                        .post(body.toRequestBody(jsonMedia))
                        .build()
                }.use { it.isSuccessful }
                if (!ok) return@runCatching false
            }
            true
        }.getOrDefault(false)
    }

    suspend fun fetchCheckinsSince(userId: String, sinceIso: String?): List<DailyCheckinDto> =
        fetchPaginated("daily_checkins", userId, sinceIso) { raw ->
            json.decodeFromString(raw)
        }

    suspend fun upsertCheckins(rows: List<DailyCheckinDto>): Boolean = withContext(Dispatchers.IO) {
        if (rows.isEmpty()) return@withContext true
        runCatching {
            for (batch in rows.chunked(100)) {
                val body = postgrestWriteJson.encodeToString(batch)
                val ok = executeAuthenticated { token ->
                    Request.Builder()
                        .url("$baseUrl/rest/v1/daily_checkins?on_conflict=user_id,date_key")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .header("Prefer", "resolution=merge-duplicates,return=minimal")
                        .post(body.toRequestBody(jsonMedia))
                        .build()
                }.use { it.isSuccessful }
                if (!ok) return@runCatching false
            }
            true
        }.getOrDefault(false)
    }

    suspend fun fetchFavoritesSince(userId: String, sinceIso: String?): List<FavoriteMealDto> =
        fetchPaginated("favorite_meals", userId, sinceIso) { raw ->
            json.decodeFromString(raw)
        }

    suspend fun upsertFavorites(rows: List<FavoriteMealDto>): Boolean = withContext(Dispatchers.IO) {
        if (rows.isEmpty()) return@withContext true
        runCatching {
            for (batch in rows.chunked(100)) {
                val body = postgrestWriteJson.encodeToString(batch)
                val ok = executeAuthenticated { token ->
                    Request.Builder()
                        .url("$baseUrl/rest/v1/favorite_meals?on_conflict=id")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .header("Prefer", "resolution=merge-duplicates,return=minimal")
                        .post(body.toRequestBody(jsonMedia))
                        .build()
                }.use { it.isSuccessful }
                if (!ok) return@runCatching false
            }
            true
        }.getOrDefault(false)
    }

    private suspend fun <T> fetchPaginated(
        table: String,
        userId: String,
        sinceIso: String?,
        decode: (String) -> List<T>,
    ): List<T> = withContext(Dispatchers.IO) {
        val all = ArrayList<T>()
        var offset = 0
        while (true) {
            val builder = "$baseUrl/rest/v1/$table".toHttpUrl().newBuilder()
                .addQueryParameter("user_id", "eq.$userId")
                .addQueryParameter("select", "*")
                .addQueryParameter("order", "updated_at.asc")
                .addQueryParameter("limit", PAGE_SIZE.toString())
                .addQueryParameter("offset", offset.toString())
            if (!sinceIso.isNullOrBlank()) {
                builder.addQueryParameter("updated_at", "gte.$sinceIso")
            }
            val page = executeAuthenticated { token ->
                Request.Builder()
                    .url(builder.build())
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            }.use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Fetch $table failed (${resp.code})")
                decode(raw)
            }
            all += page
            if (page.size < PAGE_SIZE) break
            offset += PAGE_SIZE
        }
        all
    }

    // ---- Edge Functions (Gemini callers; images never logged or persisted) ---------------------

    suspend fun analyzeMeal(request: AnalyzeMealRequestDto): Result<AnalyzeMealResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                // Intentionally never log request JSON because it may carry image_base64.
                val body = json.encodeToString(request)
                executeAuthenticated { token ->
                    Request.Builder()
                        .url("$baseUrl/functions/v1/analyze-meal")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .post(body.toRequestBody(jsonMedia))
                        .build()
                }.use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = runCatching { json.decodeFromString<EdgeErrorDto>(raw) }.getOrNull()
                        error(err?.error ?: err?.message ?: "Meal analysis failed (${resp.code})")
                    }
                    json.decodeFromString<AnalyzeMealResponseDto>(raw)
                }
            }
        }

    suspend fun coachAdvise(request: CoachAdviseRequestDto): Result<CoachAdviseResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = json.encodeToString(request)
                executeAuthenticated { token ->
                    Request.Builder()
                        .url("$baseUrl/functions/v1/coach-advise")
                        .header("apikey", anonKey)
                        .header("Authorization", "Bearer $token")
                        .post(body.toRequestBody(jsonMedia))
                        .build()
                }.use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = runCatching { json.decodeFromString<EdgeErrorDto>(raw) }.getOrNull()
                        error(err?.error ?: err?.message ?: "Coach request failed (${resp.code})")
                    }
                    json.decodeFromString<CoachAdviseResponseDto>(raw)
                }
            }
        }

    companion object {
        private const val PAGE_SIZE = 500
    }
}
