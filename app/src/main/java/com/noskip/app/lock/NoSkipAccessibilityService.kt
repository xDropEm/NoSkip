package com.noskip.app.lock

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import android.view.accessibility.AccessibilityEvent
import com.noskip.app.data.LockStore

/**
 * While a lockdown is active, any foreground package that is not NoSkip, the phone dialer,
 * or settings is immediately bounced back to BlockerActivity.
 */
class NoSkipAccessibilityService : AccessibilityService() {

    private var lastRedirectAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!LockStore.isLockActive(this)) return

        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || isWhitelisted(pkg)) return
        // SystemUI surfaces (status bar, volume/power dialogs, IME host chrome) are transient
        // overlays. Bouncing them would fight whitelisted apps like the dialer or Settings.
        if (pkg == SYSTEM_UI_PACKAGE) return
        // Never block the active keyboard, otherwise PIN entry in the escape dialog is impossible.
        if (pkg in inputMethodPackages()) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastRedirectAt < REDIRECT_THROTTLE_MS) return
        lastRedirectAt = now

        Log.i(TAG, "Blocking foreground package during lockdown: $pkg")
        LockController.launchBlocker(this)
    }

    private fun inputMethodPackages(): Set<String> {
        val result = mutableSetOf<String>()
        runCatching {
            val defaultIme = Settings.Secure.getString(
                contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            )
            ComponentName.unflattenFromString(defaultIme.orEmpty())?.packageName?.let { result += it }
        }
        runCatching {
            // ENABLED_INPUT_METHODS is a restricted setting on targetSdk 34+; use the public IME API.
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.enabledInputMethodList?.forEach { result += it.packageName }
        }
        return result
    }

    override fun onInterrupt() {
        // No-op: lockdown state is checked on each accessibility event.
    }

    companion object {
        private const val TAG = "NoSkipAccessibility"
        private const val REDIRECT_THROTTLE_MS = 350L
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

        private val WHITELISTED_PACKAGES = setOf(
            // Phone dialer / telecom
            "com.android.dialer",
            "com.google.android.dialer",
            "com.samsung.android.dialer",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.emergency",
            "com.samsung.android.incallui",
            // Settings
            "com.android.settings",
            "com.samsung.android.settings",
            // System permission dialogs (needed for camera permission prompt)
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.samsung.android.permissioncontroller",
            "android"
        )

        fun isWhitelisted(packageName: String): Boolean = packageName in WHITELISTED_PACKAGES
    }
}
