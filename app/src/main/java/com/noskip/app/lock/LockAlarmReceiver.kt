package com.noskip.app.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.noskip.app.data.LockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Entry point for both real event alarms and the 10-second test trigger. */
class LockAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val isTest = intent.getBooleanExtra(LockScheduler.EXTRA_IS_TEST, false)
        val title = intent.getStringExtra(LockScheduler.EXTRA_TITLE) ?: "Scheduled focus session"
        val start = intent.getLongExtra(LockScheduler.EXTRA_START, System.currentTimeMillis())
        Log.i(TAG, "Alarm received: isTest=$isTest title=$title start=$start")

        if (!isTest && LockStore.isVerifiedToday(context)) {
            Log.i(TAG, "Today already verified; skipping lockdown")
        } else {
            LockController.startLock(context, title, start, isTest)
        }

        if (!isTest) {
            rescheduleAsync(context)
        }
    }

    private fun rescheduleAsync(context: Context) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                LockScheduler.scheduleNext(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "NoSkipAlarm"
    }
}
