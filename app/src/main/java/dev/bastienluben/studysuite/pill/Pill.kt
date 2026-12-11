package dev.bastienluben.studysuite.pill

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.net.Uri
import dev.bastienluben.studysuite.BuildConfig
import dev.bastienluben.studysuite.MainActivity
import dev.bastienluben.studysuite.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Shows the course pill and keeps it on time.
 *
 * [refresh] is the one entry point: it computes the plan for now from the cached
 * timetable, posts or removes the notification, and sets one alarm for the next
 * change. Every trigger calls it (the alarm itself, boot, app update, clock and
 * timezone changes, a sync, the app opening, a settings change), so a missed or
 * late alarm is repaired by the next trigger and never leaves a wrong pill:
 *
 * - The countdown is a system chronometer, drawn without the app running.
 * - `setTimeoutAfter` removes the notification when its state ends, even if the
 *   alarm that should replace it is late or killed by the phone's OEM.
 */
object Pill {
    private const val CHANNEL = "course"
    private const val NOTIFICATION_ID = 1

    /**
     * One UI (8.5) ignores a plain promoted notification: its own "live
     * notifications" pipeline only lets allowlisted apps into the status bar chip
     * and Now Bar, unless this undocumented extra is set. Found by decompiling
     * SystemUI, see tigerduck-app/tigerduck-app-android#126. It works only while
     * the notification passes AOSP's promotable checks (ongoing, not colorized, no
     * custom view). Do not also set `android.ongoingActivityNoti.style`: that sends
     * it down Samsung's private-card path and cancels this. Ignored elsewhere.
     */
    /** Notification.EXTRA_REQUEST_PROMOTED_ONGOING, whose constant is 36.1 only. */
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    private const val SAMSUNG_LIVE_NOTIFICATION = "android.ongoingActivityNoti.automation"
    private val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Europe/Paris"))
    private val day = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.of("Europe/Paris"))

    fun refresh(context: Context) {
        val prefs = PillPrefs(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!prefs.enabled) {
            manager.cancel(NOTIFICATION_ID)
            cancelAlarm(context)
            return
        }
        val now = System.currentTimeMillis()
        val plan = planAt(Timetable.cached(context), now, prefs.leadMinutes * 60_000L)
        when (val s = plan.state) {
            PillState.Idle -> manager.cancel(NOTIFICATION_ID)
            is PillState.Upcoming -> post(context, upcoming(context, s.course, now))
            is PillState.Ongoing -> post(context, ongoing(context, s.course, now))
        }
        if (plan.nextChange != null) setAlarm(context, plan.nextChange) else cancelAlarm(context)
    }

    /** Signed out: no pill, no alarm, no cached timetable. */
    fun reset(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        cancelAlarm(context)
        Timetable.clear(context)
        PillPrefs(context).clear()
    }

    /** A made-up course starting in 2 minutes, to check the pill on this phone. */
    fun test(context: Context) {
        val now = System.currentTimeMillis()
        val start = now + 2 * 60_000L
        val course = Course("test", "Cours de test", start, start + 60 * 60_000L, listOf("K041"))
        post(context, upcoming(context, course, now))
    }

    private fun upcoming(context: Context, c: Course, now: Long): Notification =
        builder(context, c, until = c.start, now = now)
            .setContentText(listOfNotNull("Commence à ${clock.format(Instant.ofEpochMilli(c.start))}", room(c)).joinToString(" · "))
            .chip(PillPrefs(context).chipText(c, ongoing = false))
            .build()

    private fun ongoing(context: Context, c: Course, now: Long): Notification =
        builder(context, c, until = c.end, now = now)
            .setContentText(listOfNotNull(room(c), "jusqu'à ${clock.format(Instant.ofEpochMilli(c.end))}").joinToString(" · "))
            .chip(PillPrefs(context).chipText(c, ongoing = true))
            .build()

    /** The chip's text; without one, it shows the countdown. See [ChipMode]. */
    private fun Notification.Builder.chip(text: String?): Notification.Builder = apply {
        if (Build.VERSION.SDK_INT >= 36 && text != null) setShortCriticalText(text)
    }

    private fun room(c: Course) = c.rooms.takeIf { it.isNotEmpty() }?.joinToString(", ")

    private fun builder(context: Context, c: Course, until: Long, now: Long): Notification.Builder {
        ensureChannel(context)
        // Opens the planning on that course's day with its dialog up (the web app's
        // ?date= and ?event=), through the same path as an App Link.
        val link = if (c.id == "test") "${BuildConfig.BASE_URL}/planning" else
            "${BuildConfig.BASE_URL}/planning?date=${day.format(Instant.ofEpochMilli(c.start))}&event=${Uri.encode(c.id)}"
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(Intent.ACTION_VIEW, Uri.parse(link), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_studysuite)
            .setContentTitle(c.title)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_EVENT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(true)
            .setWhen(until)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter((until - now).coerceAtLeast(1_000))
            .apply {
                if (Build.VERSION.SDK_INT >= 36) {
                    // What setRequestPromotedOngoing(true) sets, but that method only
                    // exists from 36.1 (Android 16 QPR2): on 36.0 it crashes, while
                    // the extra is read by both.
                    addExtras(Bundle().apply {
                        putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
                        putBoolean(SAMSUNG_LIVE_NOTIFICATION, true)
                    })
                }
            }
    }

    private fun post(context: Context, notification: Notification) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.notify(NOTIFICATION_ID, notification)
    }

    /** Silent and not a heads-up: it is a status, not an alert. Live Updates need at least DEFAULT. */
    private fun ensureChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, "Cours en cours et à venir", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "La pastille du cours actuel ou du prochain, avec la salle et un compte à rebours"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, PillAlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Exact and allowed in Doze when the phone lets us; otherwise the closest the
     * system offers. A late alarm only delays the change, see [refresh].
     */
    private fun setAlarm(context: Context, at: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = alarmIntent(context)
        val canExact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        try {
            if (canExact) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    private fun cancelAlarm(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context))
    }
}
