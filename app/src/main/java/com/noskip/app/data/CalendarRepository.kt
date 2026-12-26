package com.noskip.app.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

data class CalendarEvent(
    val id: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val calendarId: Long,
    val calendarName: String
)

/**
 * Reads local synced calendars via CalendarContract only. No OAuth or network calls.
 *
 * Rules:
 *  - Uses expanded Instances (so recurring events resolve correctly).
 *  - Ignores all-day events, declined events, cancelled events, hidden calendars.
 *  - Ignores holiday / birthday / anniversary calendars based on calendar metadata.
 */
class CalendarRepository(private val context: Context) {

    suspend fun getEventsToday(): List<CalendarEvent> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        return getEventsBetween(
            today.atStartOfDay(zone).toInstant().toEpochMilli(),
            today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    suspend fun getEventsBetween(startMillis: Long, endMillis: Long): List<CalendarEvent> =
        withContext(Dispatchers.IO) {
            if (!hasCalendarPermission()) return@withContext emptyList()

            val excludedIds = try {
                getExcludedCalendarIds()
            } catch (e: Exception) {
                Log.w(TAG, "Could not read calendar list", e)
                emptySet()
            }

            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.ALL_DAY,
                CalendarContract.Events.CALENDAR_ID,
                CalendarContract.Events.SELF_ATTENDEE_STATUS,
                CalendarContract.Events.STATUS
            )

            val events = mutableListOf<CalendarEvent>()
            try {
                context.contentResolver.query(
                    CalendarContract.Instances.CONTENT_URI.buildUpon()
                        .appendPath(startMillis.toString())
                        .appendPath(endMillis.toString())
                        .build(),
                    projection,
                    null,
                    null,
                    "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                    val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                    val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                    val titleIdx = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                    val allDayIdx = cursor.getColumnIndex(CalendarContract.Events.ALL_DAY)
                    val calIdIdx = cursor.getColumnIndex(CalendarContract.Events.CALENDAR_ID)
                    val attendeeIdx = cursor.getColumnIndex(CalendarContract.Events.SELF_ATTENDEE_STATUS)
                    val statusIdx = cursor.getColumnIndex(CalendarContract.Events.STATUS)

                    while (cursor.moveToNext()) {
                        val allDay = if (allDayIdx >= 0) cursor.getInt(allDayIdx) else 0
                        if (allDay != 0) continue

                        val selfStatus = if (attendeeIdx >= 0) cursor.getInt(attendeeIdx) else 0
                        if (selfStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue

                        val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else 0
                        if (status == CalendarContract.Events.STATUS_CANCELED) continue

                        val calendarId = if (calIdIdx >= 0) cursor.getLong(calIdIdx) else 0L
                        if (calendarId in excludedIds) continue

                        val begin = if (beginIdx >= 0) cursor.getLong(beginIdx) else 0L
                        val end = if (endIdx >= 0) cursor.getLong(endIdx) else begin
                        if (begin <= 0L) continue

                        val title = if (titleIdx >= 0) cursor.getString(titleIdx) else null
                        events += CalendarEvent(
                            id = if (idIdx >= 0) cursor.getLong(idIdx) else 0L,
                            title = title?.takeIf { it.isNotBlank() } ?: "(Untitled event)",
                            startMillis = begin,
                            endMillis = end,
                            calendarId = calendarId,
                            calendarName = calendarNameFor(calendarId)
                        )
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Calendar permission missing", e)
                return@withContext emptyList()
            } catch (e: Exception) {
                Log.w(TAG, "Calendar query failed", e)
                return@withContext emptyList()
            }

            events.sortBy { it.startMillis }
            // Instances.query returns every instance overlapping the range, including events
            // that started on a previous day. "First event of the day" only counts events
            // whose start time falls inside the queried day.
            events.filter { it.startMillis >= startMillis && it.startMillis < endMillis }
        }

    private fun hasCalendarPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    private fun getExcludedCalendarIds(): Set<Long> {
        val excluded = mutableSetOf<Long>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.VISIBLE
        )
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            null,
            null,
            null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(CalendarContract.Calendars._ID)
            val displayIdx = cursor.getColumnIndex(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
            val nameIdx = cursor.getColumnIndex(CalendarContract.Calendars.NAME)
            val accountIdx = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_NAME)
            val visibleIdx = cursor.getColumnIndex(CalendarContract.Calendars.VISIBLE)
            while (cursor.moveToNext()) {
                val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                val displayName = if (displayIdx >= 0) cursor.getString(displayIdx) else null
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                val account = if (accountIdx >= 0) cursor.getString(accountIdx) else null
                val visible = if (visibleIdx >= 0) cursor.getInt(visibleIdx) else 1

                val haystack = listOfNotNull(displayName, name, account)
                    .joinToString(" ")
                    .lowercase(Locale.ROOT)
                val isExcludedType = EXCLUDED_PATTERNS.any { haystack.contains(it) }
                if (visible == 0 || isExcludedType) {
                    excluded += id
                }
            }
        }
        return excluded
    }

    private fun calendarNameFor(calendarId: Long): String {
        val uri = ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, calendarId)
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) ?: "" else ""
            } ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    companion object {
        private const val TAG = "NoSkipCalendar"

        private val EXCLUDED_PATTERNS = listOf(
            "holiday",
            "birthday",
            "anniversary"
        )
    }
}
