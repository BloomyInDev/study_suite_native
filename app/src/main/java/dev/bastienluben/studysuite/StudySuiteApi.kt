package dev.bastienluben.studysuite

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

data class AuthProvider(val id: String, val label: String)

sealed interface MeResult {
    data class Ok(val token: String, val userJson: String) : MeResult
    /** The token is expired or revoked: sign in again. */
    data object Unauthorized : MeResult
    /** Network or server trouble: keep the session and try later. */
    data class Failed(val reason: String) : MeResult
}

/** The few api routes the native side needs. Everything else is the web app's. */
object StudySuiteApi {
    private val http = OkHttpClient()
    private val base = BuildConfig.BASE_URL

    /** Where the api sends the token at the end of a login (see the manifest's App Link). */
    val callbackUrl = "$base/app/callback"

    /** The login buttons this deployment offers (GET /api/config). */
    suspend fun providers(): List<AuthProvider> = withContext(Dispatchers.IO) {
        val body = get("$base/api/config", token = null).use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            res.body!!.string()
        }
        val list = JSONObject(body).getJSONObject("data").getJSONArray("providers")
        (0 until list.length()).map {
            val p = list.getJSONObject(it)
            AuthProvider(p.getString("id"), p.getString("label"))
        }
    }

    /** The page that starts a login with [provider] and ends on [callbackUrl]. */
    fun loginUrl(provider: AuthProvider): Uri =
        Uri.parse("$base/api/auth/${provider.id}").buildUpon()
            .appendQueryParameter("redirect_uri", callbackUrl)
            .build()

    /** Checks [token] and trades it for a fresh one plus the user (GET /api/auth/me). */
    suspend fun me(token: String): MeResult = withContext(Dispatchers.IO) {
        try {
            get("$base/api/auth/me", token).use { res ->
                when {
                    res.code == 401 || res.code == 404 -> MeResult.Unauthorized
                    !res.isSuccessful -> MeResult.Failed("HTTP ${res.code}")
                    else -> {
                        val json = JSONObject(res.body!!.string())
                        MeResult.Ok(json.getString("token"), json.getJSONObject("data").toString())
                    }
                }
            }
        } catch (e: IOException) {
            MeResult.Failed(e.message ?: "network error")
        }
    }

    private fun get(url: String, token: String?) = http.newCall(
        Request.Builder().url(url).apply {
            if (token != null) header("Authorization", "Bearer $token")
        }.build()
    ).execute()
}
