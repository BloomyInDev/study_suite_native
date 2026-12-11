package dev.bastienluben.studysuite.pill

import android.content.Context
import android.net.Uri
import dev.bastienluben.studysuite.BuildConfig
import dev.bastienluben.studysuite.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

data class Course(
    val id: String,
    val title: String,
    val start: Long, // epoch ms
    val end: Long,
    val rooms: List<String>,
)

/**
 * The next days of the account's timetable, cached in a file so the pill keeps
 * working offline and at alarm time never waits on the network.
 */
object Timetable {
    /** How far ahead a sync reaches: a phone that stays offline a week still gets its pills. */
    private val HORIZON: Duration = Duration.ofDays(8)
    private val http = OkHttpClient()

    private fun file(context: Context) = File(context.filesDir, "timetable.json")

    fun cached(context: Context): List<Course> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return try {
            parse(JSONArray(f.readText()))
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clear(context: Context) {
        file(context).delete()
    }

    /**
     * Fetches the account's courses from now to [HORIZON] and replaces the cache.
     * A student's class (the api adds its ancestors), or a teacher's own courses.
     * Throws on network or server errors, leaving the previous cache in place.
     */
    suspend fun sync(context: Context): Int = withContext(Dispatchers.IO) {
        val session = Session(context)
        val token = session.token ?: throw IOException("signed out")
        val user = JSONObject(session.userJson ?: throw IOException("signed out"))
        val teacherId = user.optString("teacherId").takeUnless { user.isNull("teacherId") }
        val groupId = user.optString("studentGroupId").takeUnless { user.isNull("studentGroupId") }

        val now = Instant.now()
        val url = Uri.parse("${BuildConfig.BASE_URL}/api/events").buildUpon()
            // From the start of the course in progress, if any.
            .appendQueryParameter("from", now.minus(Duration.ofHours(12)).toString())
            .appendQueryParameter("to", now.plus(HORIZON).toString())
        when {
            user.optString("role") == "teacher" && teacherId != null ->
                url.appendQueryParameter("teacherId", teacherId)
            groupId != null -> {
                url.appendQueryParameter("groupId", groupId)
                PillPrefs(context).hiddenTitles.forEach { url.appendQueryParameter("excludeTitle", it) }
            }
            else -> {
                // No class on the account yet: nothing to show, not an error.
                file(context).writeText("[]")
                return@withContext 0
            }
        }

        val body = http.newCall(
            Request.Builder().url(url.build().toString()).header("Authorization", "Bearer $token").build()
        ).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            res.body!!.string()
        }
        val courses = parse(JSONObject(body).getJSONArray("data"))
        val out = JSONArray(courses.map {
            JSONObject()
                .put("id", it.id).put("title", it.title)
                .put("startDate", Instant.ofEpochMilli(it.start).toString())
                .put("endDate", Instant.ofEpochMilli(it.end).toString())
                .put("rooms", JSONArray(it.rooms.map { r -> JSONObject().put("name", r) }))
        })
        // Write then rename, so an alarm never reads a half-written file.
        val tmp = File(context.filesDir, "timetable.json.tmp")
        tmp.writeText(out.toString())
        tmp.renameTo(file(context))
        courses.size
    }

    /** Reads the api's event DTO, which is also the cache's format. */
    private fun parse(array: JSONArray): List<Course> = List(array.length()) { i ->
        val e = array.getJSONObject(i)
        val rooms = e.optJSONArray("rooms") ?: JSONArray()
        Course(
            id = e.getString("id"),
            title = e.getString("title"),
            start = Instant.parse(e.getString("startDate")).toEpochMilli(),
            end = Instant.parse(e.getString("endDate")).toEpochMilli(),
            rooms = List(rooms.length()) { rooms.getJSONObject(it).getString("name") },
        )
    }.sortedBy { it.start }
}
