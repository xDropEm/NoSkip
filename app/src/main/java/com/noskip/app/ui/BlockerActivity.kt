package com.noskip.app.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.noskip.app.MainActivity
import com.noskip.app.data.LockStore
import com.noskip.app.lock.LockController
import com.noskip.app.lock.LockNotifier
import com.noskip.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class BlockerActivity : ComponentActivity() {

    private var leavingToAllowedApp = false
    private var alarmPlayer: MediaPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var relaunchRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!LockStore.isLockActive(this)) {
            finish()
            return
        }

        configureLockedWindow()
        startAlarmIfEnabled()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Back is intentionally swallowed during lockdown.
            }
        })

        setContent {
            NoSkipTheme {
                BlockerContent(
                    onVerified = { finishUnlock() },
                    onEscapeVerified = { finishUnlock() },
                    onOpenDialer = { openDialer() },
                    onOpenSettings = { openSettings() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        leavingToAllowedApp = false
        relaunchRunnable?.let { mainHandler.removeCallbacks(it) }
        relaunchRunnable = null
        if (LockStore.isLockActive(this)) {
            // The blocker is now visible; clear the full-screen alert heads-up.
            LockNotifier.cancel(this)
            hideSystemBars()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && LockStore.isLockActive(this)) {
            hideSystemBars()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (LockStore.isLockActive(this) && !leavingToAllowedApp && !isFinishing) {
            // Re-arm the full-screen notification as a fallback in case background launch is blocked.
            LockNotifier.showLockNotification(this, LockStore.getLockTitle(this))
            scheduleRelaunch()
        }
    }

    override fun onDestroy() {
        relaunchRunnable?.let { mainHandler.removeCallbacks(it) }
        stopAlarm()
        super.onDestroy()
    }

    private fun configureLockedWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val keyguardManager = getSystemService(KeyguardManager::class.java)
            keyguardManager?.requestDismissKeyguard(this, null)
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun scheduleRelaunch() {
        val runnable = Runnable {
            if (LockStore.isLockActive(this) && !leavingToAllowedApp && !isFinishing) {
                LockController.launchBlocker(this)
            }
        }
        relaunchRunnable = runnable
        mainHandler.postDelayed(runnable, 180L)
    }

    private fun openDialer() {
        leavingToAllowedApp = true
        try {
            startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            leavingToAllowedApp = false
            Log.w(TAG, "Dialer unavailable", e)
        }
    }

    private fun openSettings() {
        leavingToAllowedApp = true
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            leavingToAllowedApp = false
            Log.w(TAG, "Settings unavailable", e)
        }
    }

    private fun finishUnlock() {
        val isTest = LockStore.isLockTest(this)
        LockController.completeUnlock(this, isTest)
        stopAlarm()
        // Do not keep verification selfies around after the lock is lifted.
        runCatching { File(cacheDir, "verification").deleteRecursively() }
        val homeIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        startActivity(homeIntent)
        finish()
    }

    private fun startAlarmIfEnabled() {
        if (!LockStore.isAlarmSoundEnabled(this)) return
        try {
            val uri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@BlockerActivity, uri)
                isLooping = true
                prepare()
                start()
            }
            alarmPlayer = player
        } catch (e: Exception) {
            Log.w(TAG, "Unable to start alarm sound", e)
        }
    }

    private fun stopAlarm() {
        val player = alarmPlayer ?: return
        alarmPlayer = null
        try {
            player.stop()
        } catch (_: Exception) {
        }
        try {
            player.release()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "NoSkipBlocker"
    }
}

@Composable
private fun BlockerContent(
    onVerified: () -> Unit,
    onEscapeVerified: () -> Unit,
    onOpenDialer: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val lockTitle = remember { LockStore.getLockTitle(context) }
    val lockStart = remember { LockStore.getLockStart(context) }
    val isTest = remember { LockStore.isLockTest(context) }

    var showCamera by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF10232B), NoSkipBackground, Color(0xFF070A0E))
                )
            )
    ) {
        if (showCamera) {
            CameraVerificationScreen(
                onVerified = onVerified,
                onCancel = { showCamera = false }
            )
        } else {
            LockHomeScreen(
                title = lockTitle,
                startMillis = lockStart,
                isTest = isTest,
                onVerify = { showCamera = true },
                onOpenDialer = onOpenDialer,
                onOpenSettings = onOpenSettings
            )
        }

        // Hidden emergency corner: invisible except for a faint dot / hold progress ring.
        EscapeCorner(
            modifier = Modifier.align(Alignment.TopStart),
            onTriggered = { showPinDialog = true }
        )
    }

    if (showPinDialog) {
        EscapePinDialog(
            context = context,
            onDismiss = { showPinDialog = false },
            onCorrect = {
                showPinDialog = false
                onEscapeVerified()
            }
        )
    }
}

@Composable
private fun LockHomeScreen(
    title: String,
    startMillis: Long,
    isTest: Boolean,
    onVerify: () -> Unit,
    onOpenDialer: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = if (isTest) NoSkipSecondary.copy(alpha = 0.16f) else NoSkipPrimary.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, if (isTest) NoSkipSecondary else NoSkipPrimary)
        ) {
            Text(
                text = if (isTest) "TEST LOCKDOWN" else "LOCKED IN",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = if (isTest) NoSkipSecondary else NoSkipPrimary
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(text = "🔒", fontSize = 56.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = NoSkipTextPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Locked at ${formatLockTime(if (startMillis > 0L) startMillis else System.currentTimeMillis())}",
            style = MaterialTheme.typography.bodyMedium,
            color = NoSkipTextSecondary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Take a live verification photo to unlock for the rest of the day.",
            style = MaterialTheme.typography.bodyLarge,
            color = NoSkipTextPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onVerify,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                text = "Verify with Photo",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onOpenDialer,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                border = BorderStroke(1.dp, NoSkipPrimary.copy(alpha = 0.5f))
            ) {
                Text("Emergency Call")
            }
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                border = BorderStroke(1.dp, NoSkipPrimary.copy(alpha = 0.5f))
            ) {
                Text("Settings")
            }
        }
        Spacer(Modifier.height(22.dp))
        Text(
            text = "Escape hatch: hold the hidden top-left corner for 15 seconds, then enter your PIN.",
            style = MaterialTheme.typography.bodySmall,
            color = NoSkipTextSecondary.copy(alpha = 0.75f),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EscapeCorner(
    modifier: Modifier = Modifier,
    onTriggered: () -> Unit
) {
    var progress by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val currentOnTriggered by rememberUpdatedState(onTriggered)

    Box(
        modifier = modifier
            .size(64.dp)
            .zIndex(10f)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val job = scope.launch {
                            val totalSteps = 150
                            for (step in 1..totalSteps) {
                                progress = step / totalSteps.toFloat()
                                delay(100L)
                            }
                            progress = 0f
                            currentOnTriggered()
                        }
                        tryAwaitRelease()
                        job.cancel()
                        progress = 0f
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (progress > 0f) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp)
            ) {
                drawArc(
                    color = NoSkipPrimary,
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(NoSkipTextSecondary.copy(alpha = 0.15f))
            )
        }
    }
}

@Composable
private fun EscapePinDialog(
    context: Context,
    onDismiss: () -> Unit,
    onCorrect: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NoSkipSurface,
        title = { Text("Emergency override", color = NoSkipTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter your escape PIN to lift lockdown for today.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NoSkipTextSecondary
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        if (input.length <= 6 && input.all { it.isDigit() }) {
                            pin = input
                            error = false
                        }
                    },
                    label = { Text("Escape PIN") },
                    singleLine = true,
                    isError = error,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                if (error) {
                    Text(
                        text = "Incorrect PIN. Try again.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (pin == LockStore.getEscapePin(context)) {
                        onCorrect()
                    } else {
                        error = true
                        pin = ""
                    }
                }
            ) {
                Text("Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun formatLockTime(millis: Long): String =
    Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
