package dev.bastienluben.studysuite

import android.content.Context
import androidx.core.content.edit
import dev.bastienluben.studysuite.pill.Pill
import dev.bastienluben.studysuite.pill.SyncWorker

/**
 * The signed-in account, kept in app-private storage.
 *
 * [token] is the api's JWT. [userJson] is the user DTO from /api/auth/me, stored
 * as the raw JSON so it can be handed to the web app's localStorage unchanged.
 */
class Session(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    val token: String? get() = prefs.getString(KEY_TOKEN, null)
    val userJson: String? get() = prefs.getString(KEY_USER, null)

    fun save(token: String, userJson: String) = prefs.edit {
        putString(KEY_TOKEN, token)
        putString(KEY_USER, userJson)
    }

    /** A token the web app refreshed. [userJson] null keeps the stored user. */
    fun update(token: String, userJson: String?) = prefs.edit {
        putString(KEY_TOKEN, token)
        if (userJson != null) putString(KEY_USER, userJson)
    }

    fun clear() = prefs.edit { clear() }

    private companion object {
        const val KEY_TOKEN = "token"
        const val KEY_USER = "user"
    }
}

/** Everything signing out drops: the session, the pill, its alarm, cache and sync. */
fun signOut(context: Context) {
    Session(context).clear()
    Pill.reset(context)
    SyncWorker.cancel(context)
}
