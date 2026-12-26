package com.noskip.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.noskip.app.data.CalendarEvent
import com.noskip.app.data.CalendarRepository
import com.noskip.app.data.LockStore
import com.noskip.app.lock.LockController
import com.noskip.app.lock.LockScheduler
import com.noskip.app.ui.theme.NoSkipSecondary
import com.noskip.app.ui.theme.NoSkipSuccess
import com.noskip.app.ui.theme.NoSkipSurface
import com.noskip.app.ui.theme.NoSkipSurfaceVariant
import com.noskip.app.ui.theme.NoSkipTextSecondary
import com.noskip.app.ui.theme.NoSkipTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (redirectToBlockerIfLocked()) return
        enableEdgeToEdge()
        setContent {
            NoSkipTheme {
                HomeScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        redirectToBlockerIfLocked()
    }

    /** Home must never be reachable while a lockdown is active (e.g., after app update). */
    private fun redirectToBlockerIfLocked(): Boolean {
        if (!LockStore.isLockActive(this)) return false
        LockController.launchBlocker(this)
        finish()
        return true
    }
}

@Composable
private fun HomeScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var lifecycleTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) lifecycleTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { lifecycleTick++ }

    val checks = remember(lifecycleTick) { PermissionUtils.check(context) }

    var firstEvent by remember { mutableStateOf<CalendarEvent?>(null) }
    var eventsLoaded by remember { mutableStateOf(false) }
    var nextTrigger by remember { mutableStateOf<Long?>(LockStore.getNextTrigger(context)) }
    var nextTitle by remember { mutableStateOf(LockStore.getNextTitle(context)) }
    var soundEnabled by remember { mutableStateOf(LockStore.isAlarmSoundEnabled(context)) }
    var showPinDialog by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleTick) {
        eventsLoaded = false
        firstEvent = if (checks.calendar) {
            CalendarRepository(context).getEventsToday().firstOrNull()
        } else {
            null
        }
        LockScheduler.scheduleNext(context)
        nextTrigger = LockStore.getNextTrigger(context)
        nextTitle = LockStore.getNextTitle(context)
        eventsLoaded = true
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column {
                    Text(
                        text = "NoSkip",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Lock in at your first event. Prove you showed up.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NoSkipTextSecondary
                    )
                }
            }

            item {
                PermissionChecklistCard(
                    checks = checks,
                    onRequestCalendar = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR))
                    },
                    onRequestCamera = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                    },
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                    },
                    onOpenExactAlarms = { PermissionUtils.openExactAlarmSettings(context) },
                    onOpenFullScreen = { PermissionUtils.openFullScreenIntentSettings(context) },
                    onOpenOverlay = { PermissionUtils.openOverlaySettings(context) },
                    onOpenAccessibility = { PermissionUtils.openAccessibilitySettings(context) },
                    onOpenBattery = { PermissionUtils.openBatteryOptimizationSettings(context) }
                )
            }

            item {
                CalendarCard(
                    calendarGranted = checks.calendar,
                    loaded = eventsLoaded,
                    firstEvent = firstEvent,
                    nextTrigger = nextTrigger,
                    nextTitle = nextTitle
                )
            }

            item {
                LockControlsCard(
                    soundEnabled = soundEnabled,
                    onSoundChanged = { enabled ->
                        soundEnabled = enabled
                        LockStore.setAlarmSoundEnabled(context, enabled)
                    },
                    onTestLock = {
                        LockScheduler.scheduleTest(context, 10_000L)
                        Toast.makeText(
                            context,
                            "Test lock fires in 10 seconds. Press Home to test app blocking.",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    onChangePin = { showPinDialog = true }
                )
            }
        }
    }

    if (showPinDialog) {
        EscapePinDialog(
            context = context,
            onDismiss = { showPinDialog = false }
        )
    }
}

@Composable
private fun PermissionChecklistCard(
    checks: PermissionCheck,
    onRequestCalendar: () -> Unit,
    onRequestCamera: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenExactAlarms: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenBattery: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = NoSkipSurface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Setup checklist",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${checks.grantedCount} / 8 ready",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (checks.allGranted) NoSkipSuccess else NoSkipSecondary
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Grant each item to make lockdown reliable.",
                style = MaterialTheme.typography.bodySmall,
                color = NoSkipTextSecondary
            )
            Spacer(Modifier.height(10.dp))

            PermissionRow(
                title = "Calendar",
                description = "Read synced calendars via CalendarContract",
                granted = checks.calendar,
                actionLabel = "Allow",
                onClick = onRequestCalendar
            )
            PermissionRow(
                title = "Camera",
                description = "Live verification photo only; no gallery uploads",
                granted = checks.camera,
                actionLabel = "Allow",
                onClick = onRequestCamera
            )
            PermissionRow(
                title = "Notifications",
                description = "Full-screen lock alert on Android 13+",
                granted = checks.notifications,
                actionLabel = "Allow",
                onClick = onRequestNotifications
            )
            PermissionRow(
                title = "Exact alarms",
                description = "Start lockdown at the exact event time",
                granted = checks.exactAlarms,
                actionLabel = "Grant",
                onClick = onOpenExactAlarms
            )
            PermissionRow(
                title = "Full-screen intent",
                description = "Show the lock screen over other apps",
                granted = checks.fullScreenIntent,
                actionLabel = "Open",
                onClick = onOpenFullScreen
            )
            PermissionRow(
                title = "Display over other apps",
                description = "Allow launching lock screen from background",
                granted = checks.overlay,
                actionLabel = "Open",
                onClick = onOpenOverlay
            )
            PermissionRow(
                title = "Accessibility service",
                description = "Block switching to non-whitelisted apps",
                granted = checks.accessibility,
                actionLabel = "Enable",
                onClick = onOpenAccessibility
            )
            PermissionRow(
                title = "Ignore battery optimization",
                description = "Keep alarms and lockdown reliable",
                granted = checks.batteryOptimization,
                actionLabel = "Allow",
                onClick = onOpenBattery
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (granted) "✓" else "○",
            color = if (granted) NoSkipSuccess else NoSkipSecondary,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = NoSkipTextSecondary
            )
        }
        if (granted) {
            Text(
                text = "Ready",
                style = MaterialTheme.typography.labelMedium,
                color = NoSkipSuccess,
                modifier = Modifier.padding(start = 8.dp)
            )
        } else {
            TextButton(onClick = onClick) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun CalendarCard(
    calendarGranted: Boolean,
    loaded: Boolean,
    firstEvent: CalendarEvent?,
    nextTrigger: Long?,
    nextTitle: String?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = NoSkipSurface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "First event today",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))

            when {
                !calendarGranted -> {
                    Text(
                        text = "Calendar permission is required to read your events.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NoSkipSecondary
                    )
                }
                !loaded -> {
                    Text(
                        text = "Loading calendar…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NoSkipTextSecondary
                    )
                }
                firstEvent == null -> {
                    Text(
                        text = "No timed events today.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NoSkipTextSecondary
                    )
                }
                else -> {
                    Text(
                        text = firstEvent.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = formatTimeRange(firstEvent.startMillis, firstEvent.endMillis),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (firstEvent.calendarName.isNotBlank()) {
                        Text(
                            text = firstEvent.calendarName,
                            style = MaterialTheme.typography.bodySmall,
                            color = NoSkipTextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Next scheduled lock",
                style = MaterialTheme.typography.labelMedium,
                color = NoSkipTextSecondary
            )
            Spacer(Modifier.height(2.dp))
            if (nextTrigger != null) {
                Text(
                    text = formatDateTime(nextTrigger),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!nextTitle.isNullOrBlank()) {
                    Text(
                        text = nextTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = NoSkipTextSecondary
                    )
                }
            } else {
                Text(
                    text = "No upcoming first-of-day event found.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NoSkipTextSecondary
                )
            }
        }
    }
}

@Composable
private fun LockControlsCard(
    soundEnabled: Boolean,
    onSoundChanged: (Boolean) -> Unit,
    onTestLock: () -> Unit,
    onChangePin: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = NoSkipSurfaceVariant)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = "Lockdown controls",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Alarm sound",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Loop the alarm tone while locked",
                        style = MaterialTheme.typography.bodySmall,
                        color = NoSkipTextSecondary
                    )
                }
                Switch(checked = soundEnabled, onCheckedChange = onSoundChanged)
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onTestLock,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Test Lock Now (10s)")
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Escape hatch: hold hidden top-left corner 15s, then enter PIN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NoSkipTextSecondary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onChangePin) {
                    Text("Change PIN")
                }
            }
        }
    }
}

@Composable
private fun EscapePinDialog(
    context: android.content.Context,
    onDismiss: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change escape PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Choose a 4–6 digit PIN. The default PIN is ${LockStore.DEFAULT_PIN}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NoSkipTextSecondary
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        if (input.length <= 6 && input.all { it.isDigit() }) {
                            pin = input
                        }
                    },
                    label = { Text("New PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    LockStore.setEscapePin(context, pin)
                    Toast.makeText(context, "Escape PIN updated", Toast.LENGTH_SHORT).show()
                    onDismiss()
                },
                enabled = pin.length in 4..6
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun formatTime(millis: Long): String =
    Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))

private fun formatTimeRange(startMillis: Long, endMillis: Long): String =
    if (endMillis > startMillis) {
        "${formatTime(startMillis)} – ${formatTime(endMillis)}"
    } else {
        formatTime(startMillis)
    }

private fun formatDateTime(millis: Long): String =
    Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a", Locale.getDefault()))
