package dev.bastienluben.studysuite.pill

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChipTextTest {
    // 10:15 to 12:15 in Paris (UTC+1 in December).
    private val course = Course(
        "1", "Qualité de développement",
        Instant.parse("2026-12-11T09:15:00Z").toEpochMilli(),
        Instant.parse("2026-12-11T11:15:00Z").toEpochMilli(),
        listOf("K125"),
    )
    private val noRoom = course.copy(rooms = emptyList())

    @Test
    fun `renders every key in Paris time`() {
        assertEquals("K125 Qualité de développement 10:15 12:15", renderChip("{room} {title} {start} {end}", course))
    }

    @Test
    fun `keeps unknown keys as typed`() {
        assertEquals("K125 {salle}", renderChip("{room} {salle}", course))
    }

    @Test
    fun `trims separators left by an empty room`() {
        assertEquals("12:15", renderChip("{room} · {end}", noRoom))
    }

    @Test
    fun `joins several rooms`() {
        assertEquals("K125, K126", renderChip("{room}", course.copy(rooms = listOf("K125", "K126"))))
    }

    @Test
    fun `countdown mode shows the room before and the countdown during`() {
        assertEquals("K125", chipText(ChipMode.COUNTDOWN, false, course, "x", "x", drawsCountdown = false))
        assertNull(chipText(ChipMode.COUNTDOWN, true, course, "x", "x", drawsCountdown = false))
    }

    @Test
    fun `auto follows the device`() {
        assertNull(chipText(ChipMode.AUTO, true, course, "", "", drawsCountdown = true))
        assertEquals("K125 · 12:15", chipText(ChipMode.AUTO, true, course, "", "", drawsCountdown = false))
        assertEquals("K125", chipText(ChipMode.AUTO, false, course, "", "", drawsCountdown = false))
    }

    @Test
    fun `custom uses the template of the state`() {
        assertEquals("10:15", chipText(ChipMode.CUSTOM, false, course, "{start}", "{end}", drawsCountdown = true))
        assertEquals("12:15", chipText(ChipMode.CUSTOM, true, course, "{start}", "{end}", drawsCountdown = true))
    }

    @Test
    fun `blank custom template falls back to room then countdown`() {
        assertEquals("K125", chipText(ChipMode.CUSTOM, false, course, " ", " ", drawsCountdown = true))
        assertNull(chipText(ChipMode.CUSTOM, true, course, " ", " ", drawsCountdown = true))
    }

    @Test
    fun `empty result means no short text`() {
        assertNull(chipText(ChipMode.CUSTOM, false, noRoom, "{room}", "", drawsCountdown = true))
    }
}
