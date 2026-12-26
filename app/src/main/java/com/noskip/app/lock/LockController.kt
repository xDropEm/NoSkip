package com.noskip.app.lock

import android.content.Context
import android.content.Intent
import android.util.Log
import com.noskip.app.data.LockStore
import com.noskip.app.ui.BlockerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Coordinates lockdown state, notification, blocker launch, and unlock cleanup. */
object LockController {
    private const val TAG = "NoSkipController"

    fun startLock(context: Context, title: String, startMillis: Long, isTest: Boolean) {
        if (!isTest && LockStore.isVerifiedToday(context)) {
            Log.i(TAG, "Already verified today; ignoring lock trigger")
            return
        }
        LockStore.setLockInfo(context, title, startMillis, isTest)
        LockNotifier.showLockNotification(context, title)
        launchBlocker(context)
    }

    /** Re-surfaces an in-progress lock (e.g., after reboot or process death). */
    fun resumeActiveLock(context: Context) {
        if (!LockStore.isLockActive(context)) return
        LockNotifier.showLockNotification(context, LockStore.getLockTitle(context))
        launchBlocker(context)
    }

    fun launchBlocker(context: Context) {
        val intent = Intent(context, BlockerActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            )
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            // Background activity starts can be restricted; the full-screen intent notification remains.
            Log.w(TAG, "Direct blocker launch failed: ${e.message}")
        }
    }

    /**
     * Ends lockdown. Real locks mark today as verified so no lock repeats until tomorrow;
     * test locks never consume the daily verification.
     */
    fun completeUnlock(context: Context, isTest: Boolean) {
        val appContext = context.applicationContext
        LockStore.clearLock(appContext)
        if (!isTest) {
            LockStore.setVerifiedDate(appContext)
        }
        LockNotifier.cancel(appContext)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                LockScheduler.scheduleNext(appContext)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to reschedule after unlock", e)
            }
        }
    }
}
