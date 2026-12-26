package com.noskip.app.data

import android.content.Context
import java.time.LocalDate

/** SharedPreferences-backed state for settings, lockdown state, and daily verification. */
object LockStore {
    private const val PREFS_NAME = "noskip_prefs"

    private const val KEY_ALARM_SOUND = "alarm_sound_enabled"
    private const val KEY_ESCAPE_PIN = "escape_pin"
    private const val KEY_LOCK_ACTIVE = "lock_active"
    private const val KEY_LOCK_IS_TEST = "lock_is_test"
    private const val KEY_LOCK_TITLE = "lock_title"
    private const val KEY_LOCK_START = "lock_start"
    private const val KEY_VERIFIED_DATE = "verified_date"
    private const val KEY_NEXT_TRIGGER = "next_trigger"
    private const val KEY_NEXT_TITLE = "next_title"

    const val DEFAULT_PIN = "1234"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAlarmSoundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ALARM_SOUND, true)

    fun setAlarmSoundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALARM_SOUND, enabled).apply()
    }

    fun getEscapePin(context: Context): String =
        prefs(context).getString(KEY_ESCAPE_PIN, DEFAULT_PIN) ?: DEFAULT_PIN

    fun setEscapePin(context: Context, pin: String) {
        prefs(context).edit().putString(KEY_ESCAPE_PIN, pin).apply()
    }

    fun isLockActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOCK_ACTIVE, false)

    fun isLockTest(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOCK_IS_TEST, false)

    fun setLockInfo(context: Context, title: String, startMillis: Long, isTest: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_LOCK_ACTIVE, true)
            .putBoolean(KEY_LOCK_IS_TEST, isTest)
            .putString(KEY_LOCK_TITLE, title)
            .putLong(KEY_LOCK_START, startMillis)
            .apply()
    }

    fun clearLock(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_LOCK_ACTIVE, false)
            .putBoolean(KEY_LOCK_IS_TEST, false)
            .remove(KEY_LOCK_TITLE)
            .remove(KEY_LOCK_START)
            .apply()
    }

    fun getLockTitle(context: Context): String =
        prefs(context).getString(KEY_LOCK_TITLE, null) ?: "Scheduled focus session"

    fun getLockStart(context: Context): Long =
        prefs(context).getLong(KEY_LOCK_START, 0L)

    fun getVerifiedDate(context: Context): String? =
        prefs(context).getString(KEY_VERIFIED_DATE, null)

    fun setVerifiedDate(context: Context, date: LocalDate = LocalDate.now()) {
        prefs(context).edit().putString(KEY_VERIFIED_DATE, date.toString()).apply()
    }

    fun isVerifiedToday(context: Context): Boolean =
        getVerifiedDate(context) == LocalDate.now().toString()

    fun setNextTrigger(context: Context, triggerMillis: Long?, title: String?) {
        val editor = prefs(context).edit()
        if (triggerMillis == null) {
            editor.remove(KEY_NEXT_TRIGGER).remove(KEY_NEXT_TITLE)
        } else {
            editor.putLong(KEY_NEXT_TRIGGER, triggerMillis)
                .putString(KEY_NEXT_TITLE, title ?: "Calendar event")
        }
        editor.apply()
    }

    fun getNextTrigger(context: Context): Long? {
        val value = prefs(context).getLong(KEY_NEXT_TRIGGER, -1L)
        return if (value > 0L) value else null
    }

    fun getNextTitle(context: Context): String? =
        prefs(context).getString(KEY_NEXT_TITLE, null)
}
