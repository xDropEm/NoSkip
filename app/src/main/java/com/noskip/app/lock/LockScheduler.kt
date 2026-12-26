package com.noskip.app.lock

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.noskip.app.data.CalendarEvent
import com.noskip.app.data.CalendarRepository
import com.noskip.app.data.LockStore
import java.time.LocalDate
import java.time.ZoneId

/**
 * Schedules the next exact alarm for the first event of an upcoming day.
 * The alarm is re-armed after each trigger and on boot / app resume.
 */
object LockScheduler {
    const val ACTION_REAL_TRIGGER = "com.noskip.app.action.REAL_LOCK_TRIGGER"
    const val ACTION_TEST_TRIGGER = "com.noskip.app.action.TEST_LOCK_TRIGGER"
    const val EXTRA_IS_TEST = "is_test"
    const val EXTRA_TITLE = "title"
    const val EXTRA_START = "start"

    private const val REQ_REAL = 1001
    private const val REQ_TEST = 1002
    private const val LOOKAHEAD_DAYS = 8L
    private const val TRIGGER_TOLERANCE_MS = 750L
    private const val TAG = "NoSkipScheduler"

    fun hasCalendarPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Queries upcoming days and schedules the earliest future first-of-day event.
     * Returns the scheduled event, or null if none was found / permission missing.
     */
    suspend fun scheduleNext(context: Context): CalendarEvent? {
        if (!hasCalendarPermission(context)) {
            clearSchedule(context)
            return null
        }

        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val repository = CalendarRepository(context)

        var candidate: CalendarEvent? = null
        for (offset in 0..LOOKAHEAD_DAYS) {
            val day = today.plusDays(offset)
            val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val events = repository.getEventsBetween(dayStart, dayEnd)
            val first = events.firstOrNull() ?: continue
            if (first.startMillis <= now + TRIGGER_TOLERANCE_MS) {
                // Never schedule an event start that is already in the past (avoids alarm loops).
                continue
            }
            candidate = first
            break
        }

        if (candidate == null) {
            Log.i(TAG, "No upcoming first-of-day event found")
            clearSchedule(context)
            return null
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, LockAlarmReceiver::class.java).apply {
            action = ACTION_REAL_TRIGGER
            putExtra(EXTRA_IS_TEST, false)
            putExtra(EXTRA_TITLE, candidate.title)
            putExtra(EXTRA_START, candidate.startMillis)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_REAL,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        scheduleAlarm(alarmManager, candidate.startMillis, pendingIntent)
        LockStore.setNextTrigger(context, candidate.startMillis, candidate.title)
        Log.i(TAG, "Scheduled next lock: '${candidate.title}' at ${candidate.startMillis}")
        return candidate
    }

    /** Arms a one-shot test trigger after [delayMillis]. Uses the same receiver path as real alarms. */
    fun scheduleTest(context: Context, delayMillis: Long = 10_000L): Long {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAtElapsed = SystemClock.elapsedRealtime() + delayMillis
        val intent = Intent(context, LockAlarmReceiver::class.java).apply {
            action = ACTION_TEST_TRIGGER
            putExtra(EXTRA_IS_TEST, true)
            putExtra(EXTRA_TITLE, "Test lockdown")
            putExtra(EXTRA_START, System.currentTimeMillis())
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_TEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (canScheduleExact(alarmManager)) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAtElapsed,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAtElapsed,
                    pendingIntent
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm rejected, falling back to inexact", e)
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsed,
                pendingIntent
            )
        }
        Log.i(TAG, "Test lock scheduled in ${delayMillis}ms")
        return System.currentTimeMillis() + delayMillis
    }

    fun clearSchedule(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, LockAlarmReceiver::class.java).apply {
            action = ACTION_REAL_TRIGGER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQ_REAL,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        LockStore.setNextTrigger(context, null, null)
    }

    private fun scheduleAlarm(alarmManager: AlarmManager, triggerAtMillis: Long, pendingIntent: PendingIntent) {
        try {
            if (canScheduleExact(alarmManager)) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm not permitted, scheduling inexact", e)
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun canScheduleExact(alarmManager: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
}
