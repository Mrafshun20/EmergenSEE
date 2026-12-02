package com.example.mirror

import com.example.adb.AdbConnectionManager
import com.example.adb.AdbLogEntry
import com.example.adb.AdbStream
import com.example.adb.LogSeverity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class RemoteKey(val keyCode: Int, val label: String) {
    BACK(4, "BACK"),
    HOME(3, "HOME"),
    APP_SWITCH(187, "RECENTS"),
    POWER(26, "POWER"),
    WAKEUP(224, "WAKEUP"),
    VOLUME_UP(24, "VOL+"),
    VOLUME_DOWN(25, "VOL-"),
    ENTER(66, "ENTER"),
    DEL(67, "DEL"),
    DPAD_UP(19, "UP"),
    DPAD_DOWN(20, "DOWN"),
    DPAD_LEFT(21, "LEFT"),
    DPAD_RIGHT(22, "RIGHT"),
    DPAD_CENTER(23, "OK"),
    TAB(61, "TAB")
}

/**
 * Injects touch, drag/swipe, hardware keys, and text directly into the target device's
 * Android InputManager via rootless ADB shell (UID 2000 holds INJECT_EVENTS permission).
 * Uses a persistent shell stream for ultra-low-latency event forwarding without spawning
 * new processes per touch event.
 */
class RemoteInputController(
    private val adb: AdbConnectionManager,
    private val scope: CoroutineScope,
    private val onLog: (AdbLogEntry) -> Unit
) {
    private val sendMutex = Mutex()
    private var persistentShell: AdbStream? = null

    @Volatile
    private var lastMoveTimeMs: Long = 0L

    private suspend fun ensureShell(): AdbStream {
        val existing = persistentShell
        if (existing != null && !existing.isClosed) return existing
        val fresh = adb.openStream("shell:")
        persistentShell = fresh
        return fresh
    }

    private fun dispatchShellLine(command: String) {
        scope.launch(Dispatchers.IO) {
            sendMutex.withLock {
                try {
                    val shell = ensureShell()
                    shell.writeText("$command\n")
                } catch (e: Exception) {
                    persistentShell = null
                    // Fallback to one-shot exec if persistent shell dropped
                    runCatching { adb.execText(command, timeoutMs = 3_000) }
                        .onFailure {
                            onLog(AdbLogEntry(tag = "INPUT", message = "Input failed: ${it.message}", severity = LogSeverity.WARN))
                        }
                }
            }
        }
    }

    fun sendTap(x: Int, y: Int) {
        dispatchShellLine("input tap $x $y")
    }

    fun sendSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 220) {
        dispatchShellLine("input swipe $x1 $y1 $x2 $y2 ${durationMs.coerceIn(60, 2000)}")
    }

    fun sendMotionDown(x: Int, y: Int) {
        lastMoveTimeMs = System.currentTimeMillis()
        dispatchShellLine("input motionevent DOWN $x $y")
    }

    fun sendMotionMove(x: Int, y: Int) {
        val now = System.currentTimeMillis()
        if (now - lastMoveTimeMs < 28L) return // ~35Hz throttle keeps USB ADB queue lag-free
        lastMoveTimeMs = now
        dispatchShellLine("input motionevent MOVE $x $y")
    }

    fun sendMotionUp(x: Int, y: Int) {
        dispatchShellLine("input motionevent UP $x $y")
    }

    fun sendKey(key: RemoteKey) {
        dispatchShellLine("input keyevent ${key.keyCode}")
    }

    fun sendText(rawText: String) {
        if (rawText.isEmpty()) return
        // Escape shell metacharacters and encode spaces as %s per Android `input text` specification
        val safe = buildString {
            for (ch in rawText) {
                when (ch) {
                    ' ' -> append("%s")
                    '\'', '"', '\\', ';', '&', '|', '$', '`', '(', ')', '<', '>', '*', '?', '!' -> {
                        append('\\').append(ch)
                    }
                    else -> append(ch)
                }
            }
        }
        dispatchShellLine("input text $safe")
    }

    /**
     * Broken-LCD First-Boot Rescue sequence:
     * Wakes the target screen, swipes up to dismiss the keyguard curtain,
     * enters the PIN/passcode, and presses ENTER.
     */
    fun performRescueUnlock(pinOrPassword: String, screenWidth: Int, screenHeight: Int) {
        scope.launch(Dispatchers.IO) {
            onLog(AdbLogEntry(tag = "RESCUE", message = "Running Broken-LCD Wake + Swipe + Unlock sequence...", severity = LogSeverity.INFO))
            val cx = screenWidth / 2
            val startY = (screenHeight * 0.82f).toInt()
            val endY = (screenHeight * 0.25f).toInt()
            sendKey(RemoteKey.WAKEUP)
            delay(350)
            sendSwipe(cx, startY, cx, endY, durationMs = 260)
            delay(450)
            if (pinOrPassword.isNotBlank()) {
                sendText(pinOrPassword)
                delay(200)
                sendKey(RemoteKey.ENTER)
            }
            onLog(AdbLogEntry(tag = "RESCUE", message = "Unlock sequence dispatched to target InputManager.", severity = LogSeverity.SUCCESS))
        }
    }

    fun close() {
        val shell = persistentShell
        persistentShell = null
        if (shell != null) {
            scope.launch(Dispatchers.IO) { runCatching { shell.close() } }
        }
    }
}
