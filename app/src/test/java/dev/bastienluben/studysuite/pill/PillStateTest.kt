package dev.bastienluben.studysuite.pill

import org.junit.Assert.assertEquals
import org.junit.Test

class PillStateTest {
    private val min = 60_000L
    private val lead = 15 * min
    private fun course(id: String, startMin: Long, endMin: Long) =
        Course(id, id, startMin * min, endMin * min, listOf("K041"))

    private val a = course("A", 60, 120)
    private val b = course("B", 135, 195) // 15 min break after A
    private val c = course("C", 195, 255) // straight after B

    @Test
    fun idleBeforeTheLeadTime() {
        assertEquals(PillPlan(PillState.Idle, 45 * min), planAt(listOf(a), 10 * min, lead))
    }

    @Test
    fun upcomingDuringTheLeadTime() {
        assertEquals(PillPlan(PillState.Upcoming(a), 60 * min), planAt(listOf(a), 45 * min, lead))
    }

    @Test
    fun ongoingFromTheStartUntilTheEnd() {
        assertEquals(PillPlan(PillState.Ongoing(a), 120 * min), planAt(listOf(a), 60 * min, lead))
    }

    @Test
    fun idleAfterTheLastCourse() {
        assertEquals(PillPlan(PillState.Idle, null), planAt(listOf(a), 120 * min, lead))
    }

    @Test
    fun ongoingWinsOverTheNextLeadTime() {
        // At 125 B's lead time has begun (120), but A's end at 120 already passed: B upcoming.
        assertEquals(PillPlan(PillState.Upcoming(b), 135 * min), planAt(listOf(a, b), 125 * min, lead))
        // Lead time of B starts exactly at A's end, so A shows until then.
        assertEquals(PillPlan(PillState.Ongoing(a), 120 * min), planAt(listOf(a, b), 119 * min, lead))
    }

    @Test
    fun backToBackGoesStraightToTheNextCourse() {
        assertEquals(PillPlan(PillState.Ongoing(b), 195 * min), planAt(listOf(b, c), 190 * min, lead))
        assertEquals(PillPlan(PillState.Ongoing(c), 255 * min), planAt(listOf(b, c), 195 * min, lead))
    }

    @Test
    fun aLateAlarmStillGivesTheRightState() {
        // The alarm for 60 fired at 75: the plan is computed from the clock, not the alarm.
        assertEquals(PillPlan(PillState.Ongoing(a), 120 * min), planAt(listOf(a), 75 * min, lead))
    }
}
