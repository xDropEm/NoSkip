# NoSkip

NoSkip is an Android app that reads your locally synced calendars, finds the **first timed event of the day**, and locks the phone at that event's exact start time. You unlock for the rest of the day only after taking a **live verification photo** (or using the hidden escape hatch).

- **Package:** `com.noskip.app`
- **Stack:** Kotlin + Jetpack Compose + CameraX + `CalendarContract` + `AlarmManager` + `AccessibilityService`
- **SDK:** `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`
- **No network / no OAuth:** calendars are read only from the device's local `CalendarContract` provider.

---

## What it does

### Calendar rules

- Reads events through `CalendarContract.Instances`, so recurring events expand correctly.
- Uses only the first timed event whose **start time falls inside the day**.
- Ignores:
  - all-day events,
  - declined events (`SELF_ATTENDEE_STATUS = DECLINED`),
  - cancelled events (`STATUS = CANCELED`),
  - hidden calendars,
  - holiday / birthday / anniversary calendars (matched by calendar name/display name/account).
- Schedules an exact `RTC_WAKEUP` alarm at the event's start time (`setExactAndAllowWhileIdle` when exact alarms are allowed).
- After a real lock is unlocked, the rest of that day is marked verified, so later events that day do not lock again. The next scheduled lock becomes the first event of the next day.

### Lockdown

- At the event start, a full-screen lock screen (`BlockerActivity`) is launched with a high-priority full-screen-intent notification as backup.
- While locked, the accessibility service sends any non-whitelisted foreground app back to the lock screen.
- **Whitelisted apps:** the phone dialer / telecom (including emergency calling) and Settings. System permission dialogs and the active keyboard are also allowed.
- **Alarm sound:** loops the device's alarm ringtone while locked. On by default; can be turned off from the home screen.
- **Verification:** press **Verify with Photo** to open a live CameraX preview, capture a photo, review it, then press **Verify & Unlock**. Only fresh camera captures are accepted — there is no gallery picker or file upload path. Photos live only in the app cache and are deleted when the lock ends.
- **Escape hatch:** hold the hidden **top-left corner for 15 seconds** (a progress ring fills), then enter the escape PIN. Default PIN: **1234** (change it from the home screen; 4–6 digits).
- Escape-hatch unlock and photo verification both lift the lock; a real lock marks the day verified. A **test lock** never consumes the daily verification.

---

## Build

Prerequisites:

- JDK 17
- Android SDK with platform 36 installed (set `sdk.dir` in `local.properties`, or set `ANDROID_HOME`)

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64   # wherever JDK 17 lives
./gradlew assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## Install on a device (USB / adb)

1. On the phone: **Settings → About phone → tap Build number 7 times** to enable Developer options.
2. Enable **USB debugging** and connect the phone to your computer.
3. Install/update the app:

```bash
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

4. Open **NoSkip** and work through the **Setup checklist** (8 items). Each row either requests the permission or opens the relevant system settings page.

| Checklist item | Why it is needed | Where to grant |
|---|---|---|
| Calendar | Read synced events via `CalendarContract` | In-app prompt → Allow |
| Camera | Live verification photo | In-app prompt → Allow |
| Notifications | Lockdown alert / full-screen intent (Android 13+) | In-app prompt → Allow |
| Exact alarms | Start the lock at the exact event time | Alarms & reminders → allow |
| Full-screen intent | Show the lock screen over other apps (Android 14+) | Full-screen notifications → allow |
| Display over other apps | Launch the blocker from the background | Allow display over other apps |
| Accessibility service | Block switching to non-whitelisted apps | See below |
| Ignore battery optimization | Keep alarms and lockdown reliable | Allow / Unrestricted |

Optional — grant everything from a computer with adb (handy for testing):

```bash
adb shell pm grant com.noskip.app android.permission.READ_CALENDAR
adb shell pm grant com.noskip.app android.permission.CAMERA
adb shell pm grant com.noskip.app android.permission.POST_NOTIFICATIONS
adb shell appops set com.noskip.app SCHEDULE_EXACT_ALARM allow
adb shell appops set com.noskip.app USE_FULL_SCREEN_INTENT allow
adb shell appops set com.noskip.app SYSTEM_ALERT_WINDOW allow
adb shell appops set com.noskip.app ACCESS_RESTRICTED_SETTINGS allow
adb shell dumpsys deviceidle whitelist +com.noskip.app

adb shell settings put secure enabled_accessibility_services \
  com.noskip.app/com.noskip.app.lock.NoSkipAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

---

## Enabling Accessibility and Restricted Settings

NoSkip needs its **NoSkip Lockdown** accessibility service to bounce you back from other apps during a lock. It is only active while a lock is running.

### Manual path

- **Pixel / stock Android 13–16:** Settings → Accessibility → **Downloaded apps** → **NoSkip Lockdown** → turn on.
- **Samsung (One UI 6+):** Settings → Accessibility → **Installed apps** → **NoSkip Lockdown** → turn on.

### If the setting is greyed out ("Restricted setting")

Android 13+ blocks accessibility access for apps sideloaded from outside the Play Store until you explicitly allow it:

- **Pixel / stock Android:** Settings → Apps → **NoSkip** → three-dot menu (⋮) → **Allow restricted settings** → confirm with your screen lock. Then return to Settings → Accessibility → Downloaded apps → NoSkip Lockdown and enable it.
- **Samsung One UI 6+:** Settings → Apps → **NoSkip** → three-dot menu (⋮) → **Allow restricted settings** → confirm. Then open Settings → Accessibility → Installed apps → NoSkip Lockdown.
- **Xiaomi / HyperOS / MIUI:** Settings → Apps → Manage apps → NoSkip → three-dot menu → Allow restricted settings. Also enable **Autostart** and set battery saver to **No restrictions** for NoSkip so the accessibility service and alarms survive.
- If you are installing with `adb install`, you can also allow it from a computer:

```bash
adb shell appops set com.noskip.app ACCESS_RESTRICTED_SETTINGS allow
```

Then enable the service in Settings → Accessibility. If the toggle is still unavailable, open the app once, return to the app's system info screen, and repeat the Restricted Settings step.

> On some OEM builds the three-dot menu only appears after you have tried to enable the service once. If you don't see "Allow restricted settings", update the system WebView/Settings app, or check Settings → Apps → Special app access.

### OEM battery notes

- **Samsung:** Settings → Battery → Background usage limits → make sure NoSkip is not in "Sleeping apps"; add it to **Never auto sleeping apps**.
- **Pixel:** the checklist's battery optimization step is sufficient.
- **Xiaomi/OnePlus/Oppo/Vivo:** allow autostart/background startup and set battery usage to unrestricted, otherwise alarms or the accessibility service can be killed.

---

## Using NoSkip

1. Open the app and check the **First event today** card. It also shows the **Next scheduled lock**.
2. **Test the whole flow before relying on it:** tap **Test Lock Now (10s)**, then press Home. After 10 seconds the lock screen should appear.
   - Press Home or open another app → you are returned to the lock screen.
   - **Emergency Call** and **Settings** should still open (press Home from them to return to the lock).
   - Tap **Verify with Photo** → **Capture Photo** → **Verify & Unlock**.
   - Or hold the faint dot in the top-left corner for 15 seconds and enter `1234`.
   - A test lock does **not** mark today as verified and does not affect today's real event.
3. To change the escape PIN, tap **Change PIN** under Lockdown controls (4–6 digits).
4. To turn the looping alarm tone off, use the **Alarm sound** switch.

When a real calendar event starts, the lock is triggered automatically and unlocking it marks the day verified. After unlocking, the app reschedules the next upcoming first-of-day event.

---

## How it works (code map)

| File | Purpose |
|---|---|
| `app/src/main/java/com/noskip/app/MainActivity.kt` | Compose home screen: setup checklist, first-event card, next lock, alarm toggle, test lock, change PIN. Also redirects back to the blocker if a lock is active. |
| `.../data/CalendarRepository.kt` | Queries `CalendarContract.Instances` / `Calendars`; applies all-day, declined, cancelled, hidden and holiday/birthday/anniversary filters. |
| `.../data/LockStore.kt` | SharedPreferences state: lock status, daily verification date, escape PIN, alarm toggle, next trigger. |
| `.../lock/LockScheduler.kt` | Finds the next first-of-day event and schedules the exact alarm; handles the 10-second test trigger. |
| `.../lock/LockAlarmReceiver.kt` | Receives the alarm, starts (or skips if already verified) the lock, reschedules the next day. |
| `.../lock/BootReceiver.kt` | Restores an active lock after reboot/app update and re-arms the alarm. |
| `.../lock/LockController.kt` | Starts/resumes lockdown, launches the blocker, clears state and reschedules after unlock. |
| `.../lock/LockNotifier.kt` | High-importance notification channel with full-screen intent as backup launch path. |
| `.../lock/NoSkipAccessibilityService.kt` | Enforces app blocking during lockdown; whitelists dialer, telecom, Settings, permission dialogs, system UI overlays and the active keyboard. |
| `.../ui/BlockerActivity.kt` | Fullscreen lock UI, alarm loop, hidden 15s escape corner + PIN dialog, photo verification host. |
| `.../ui/CameraVerification.kt` | CameraX preview + capture + review + verify screen. No gallery access exists. |
| `.../PermissionUtils.kt` | Permission checks and deep links to the right system settings screens. |

---

## Notes and limitations

- NoSkip uses only the local Android calendar provider. If you add/modify calendar events, reopen the app (or wait for the next alarm/boot) to refresh the schedule; the schedule is also recomputed after every trigger and unlock.
- Android does not allow an app to fully take over Settings or emergency calling; the dialer and Settings stay reachable by design. Escape PIN protects the override.
- The accessibility service can be disabled by the user in system settings at any time. The full-screen intent notification and exact alarm still try to surface the blocker, but app blocking requires accessibility to be enabled.
- The verification photo is saved only under the app's private cache directory and removed when the lock ends. There is no upload or gallery path.
- Default escape PIN is `1234`; change it before relying on the app.
