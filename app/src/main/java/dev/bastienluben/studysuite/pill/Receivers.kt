package dev.bastienluben.studysuite.pill

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** A course boundary: recompute the pill (reads the cache, no network). */
class PillAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Pill.refresh(context)
}

/**
 * Reboots and app updates drop every alarm; clock and timezone changes move them.
 * Recompute from the cache, and sync again since the phone may have been off a while.
 */
class SystemEventsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Pill.refresh(context)
        SyncWorker.schedule(context)
        SyncWorker.runNow(context)
    }
}
