package dev.bastienluben.studysuite.pill

import android.os.Build
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the status bar chip shows, chosen in the settings. */
enum class ChipMode {
    /** [COUNTDOWN], except on phones whose chip cannot draw it ([chipDrawsCountdown]). */
    AUTO,

    /** The room before the course, the system countdown to its end during it. */
    COUNTDOWN,

    /** The user's templates, one per state; a blank one falls back to [COUNTDOWN]. */
    CUSTOM,
}

const val DEFAULT_TEMPLATE_BEFORE = "{room}"
const val DEFAULT_TEMPLATE_DURING = "{room} · {end}"

/** The placeholders [renderChip] knows, for the settings' help text. */
val CHIP_KEYS = listOf("{room}", "{title}", "{start}", "{end}")

/**
 * HyperOS (Xiaomi, Redmi, POCO) draws the promoted chip its own way: it ignores the
 * countdown and shows the notification title instead, so there the chip needs text.
 * AOSP and One UI draw the countdown.
 */
val chipDrawsCountdown: Boolean
    get() = Build.MANUFACTURER.orEmpty().lowercase() !in setOf("xiaomi", "redmi", "poco")

/** `}` escaped too: Android's ICU regex rejects a bare one, unlike the JVM's. */
private val placeholder = Regex("\\{(\\w+)\\}")

private val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Europe/Paris"))

/**
 * Fills [template]'s placeholders from [course]. An unknown `{key}` stays as typed,
 * so a typo shows in the preview. Separators left dangling by an empty value (a
 * course with no room) are trimmed off the ends.
 */
fun renderChip(template: String, course: Course): String {
    val values = mapOf(
        "room" to course.rooms.joinToString(", "),
        "title" to course.title,
        "start" to clock.format(Instant.ofEpochMilli(course.start)),
        "end" to clock.format(Instant.ofEpochMilli(course.end)),
    )
    return placeholder
        .replace(template) { values[it.groupValues[1]] ?: it.value }
        .trim { it.isWhitespace() || it == '·' || it == '-' || it == '|' }
}

/**
 * The chip's short text for [course], or null for none: during a course that means
 * the system countdown. Pure, with the device passed in, so it is unit tested.
 */
fun chipText(
    mode: ChipMode,
    ongoing: Boolean,
    course: Course,
    templateBefore: String,
    templateDuring: String,
    drawsCountdown: Boolean = chipDrawsCountdown,
): String? {
    val template = when (mode) {
        ChipMode.COUNTDOWN -> null
        ChipMode.AUTO -> if (drawsCountdown) null else if (ongoing) DEFAULT_TEMPLATE_DURING else DEFAULT_TEMPLATE_BEFORE
        ChipMode.CUSTOM -> (if (ongoing) templateDuring else templateBefore).takeIf { it.isNotBlank() }
    }
    val text = when {
        template != null -> renderChip(template, course)
        ongoing -> null
        else -> renderChip(DEFAULT_TEMPLATE_BEFORE, course)
    }
    return text?.takeIf { it.isNotEmpty() }
}
