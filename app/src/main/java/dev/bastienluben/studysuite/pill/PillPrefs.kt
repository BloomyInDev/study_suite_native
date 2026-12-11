package dev.bastienluben.studysuite.pill

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray

/** The pill's settings and sync state, edited from SettingsActivity and the bridge. */
class PillPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("pill", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(value) = prefs.edit { putBoolean("enabled", value) }

    /** How long before a course the pill appears. */
    var leadMinutes: Int
        get() = prefs.getInt("leadMinutes", 15)
        set(value) = prefs.edit { putInt("leadMinutes", value) }

    /** The web app's hidden courses (`study_suite_hidden_courses`), by exact title. */
    var hiddenTitles: List<String>
        get() = JSONArray(prefs.getString("hiddenTitles", "[]")).let { a -> List(a.length()) { a.getString(it) } }
        set(value) = prefs.edit { putString("hiddenTitles", JSONArray(value).toString()) }

    /** What the status bar chip shows; see [ChipMode]. */
    var chipMode: ChipMode
        get() = runCatching { ChipMode.valueOf(prefs.getString("chipMode", null)!!) }.getOrDefault(ChipMode.AUTO)
        set(value) = prefs.edit { putString("chipMode", value.name) }

    /** [ChipMode.CUSTOM]'s template before the course. */
    var templateBefore: String
        get() = prefs.getString("templateBefore", DEFAULT_TEMPLATE_BEFORE)!!
        set(value) = prefs.edit { putString("templateBefore", value) }

    /** [ChipMode.CUSTOM]'s template during the course. */
    var templateDuring: String
        get() = prefs.getString("templateDuring", DEFAULT_TEMPLATE_DURING)!!
        set(value) = prefs.edit { putString("templateDuring", value) }

    /** The chip's short text for [course] with these settings, or null for none. */
    fun chipText(course: Course, ongoing: Boolean): String? =
        chipText(chipMode, ongoing, course, templateBefore, templateDuring)

    var lastSyncAt: Long
        get() = prefs.getLong("lastSyncAt", 0)
        set(value) = prefs.edit { putLong("lastSyncAt", value) }

    /** Why the last sync failed, or null when it worked. */
    var lastSyncError: String?
        get() = prefs.getString("lastSyncError", null)
        set(value) = prefs.edit { putString("lastSyncError", value) }

    fun clear() = prefs.edit { clear() }

    companion object {
        val LEAD_CHOICES = listOf(5, 10, 15, 30)
    }
}
