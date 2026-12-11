package dev.bastienluben.studysuite.pill

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.bastienluben.studysuite.Session
import java.util.concurrent.TimeUnit

/**
 * Refreshes the cached timetable, then the pill. Periodic so moved or cancelled
 * courses show up; the cache covers the days the phone cannot sync.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (Session(applicationContext).token == null) return Result.success()
        val prefs = PillPrefs(applicationContext)
        return try {
            Timetable.sync(applicationContext)
            prefs.lastSyncAt = System.currentTimeMillis()
            prefs.lastSyncError = null
            Pill.refresh(applicationContext)
            Result.success()
        } catch (e: Exception) {
            prefs.lastSyncError = e.message ?: e.javaClass.simpleName
            // The pill keeps running on the previous cache meanwhile.
            Pill.refresh(applicationContext)
            Result.retry()
        }
    }

    companion object {
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Every 3 hours while signed in. KEEP: calling it again does not reset the period. */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "timetable-sync",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(3, TimeUnit.HOURS).setConstraints(network).build(),
            )
        }

        /** As soon as there is a network: app opened, hidden courses changed, boot. */
        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "timetable-sync-now",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network).build(),
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork("timetable-sync")
            WorkManager.getInstance(context).cancelUniqueWork("timetable-sync-now")
        }
    }
}
