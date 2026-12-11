package dev.bastienluben.studysuite.pill

/** What the pill shows at one instant. */
sealed interface PillState {
    /** [course] starts within the lead time. Shown until it starts. */
    data class Upcoming(val course: Course) : PillState
    /** [course] is in progress. Shown until it ends. */
    data class Ongoing(val course: Course) : PillState
    data object Idle : PillState
}

/** The state at [now], and when it next changes (null: nothing left in the cache). */
data class PillPlan(val state: PillState, val nextChange: Long?)

/**
 * Pure: the same courses and instant always give the same plan, which is what lets
 * every trigger (alarm, boot, clock change, sync) just recompute it.
 *
 * A course in progress wins over the next one's lead time, so back-to-back courses
 * go Ongoing(A) -> Ongoing(B), and a short break goes Ongoing(A) -> Upcoming(B).
 * When two courses overlap, the earlier start is shown.
 */
fun planAt(courses: List<Course>, now: Long, leadMs: Long): PillPlan {
    val ongoing = courses.filter { it.start <= now && now < it.end }.minByOrNull { it.start }
    val upcoming = courses.filter { it.start - leadMs <= now && now < it.start }.minByOrNull { it.start }
    val state = when {
        ongoing != null -> PillState.Ongoing(ongoing)
        upcoming != null -> PillState.Upcoming(upcoming)
        else -> PillState.Idle
    }
    val nextChange = courses
        .flatMap { listOf(it.start - leadMs, it.start, it.end) }
        .filter { it > now }
        .minOrNull()
    return PillPlan(state, nextChange)
}
