package com.example.mirror

import com.example.adb.AdbConnectionManager
import com.example.adb.AdbLogEntry
import com.example.adb.AdbStream
import com.example.adb.LogSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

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
 * Builds the `input text` shell command for [rawText].
 * The payload is single-quoted so no shell metacharacter can break out; spaces become `%s`
 * as required by Android's `input text`.
 */
internal fun buildInputTextCommand(rawText: String): String {
    val encoded = rawText
        .replace("'", "'\\''")
        .replace(" ", "%s")
    return "input text '$encoded'"
}

/**
 * Injects touch, drag/swipe, hardware keys, and text directly into the target device's
 * Android InputManager via rootless ADB shell (UID 2000 holds INJECT_EVENTS permission).
 *
 * All commands flow through a single ordered queue consumed by one worker over a persistent
 * shell stream, so DOWN / MOVE / UP events can never be re-ordered and no process is spawned
 * per touch. Stale MOVE events are dropped when the link falls behind, keeping latency flat.
 */
class RemoteInputController(
    private val adb: AdbConnectionManager,
    private val scope: CoroutineScope,
    private val onLog: (AdbLogEntry) -> Unit
) {
    private companion object {
        const val MAX_PENDING_MOVES = 4
    }

    private val queue = Channel<String>(Channel.UNLIMITED)
    private val pending = AtomicInteger(0)
    private var persistentShell: AdbStream? = null

    @Volatile
    private var lastMoveTimeMs: Long = 0L

    private val worker: Job = scope.launch(Dispatchers.IO) {
        for (command in queue) {
            try {
                deliver(command)
            } finally {
                pending.decrementAndGet()
            }
        }
    }

    private suspend fun ensureShell(): AdbStream {
        val existing = persistentShell
        if (existing != null && !existing.isClosed) return existing
        val fresh = adb.openStream("shell:")
        persistentShell = fresh
        // The shell may echo output; drain it so the channel never accumulates garbage.
        scope.launch(Dispatchers.IO) {
            for (ignored in fresh.incomingChunks) { /* discard */ }
        }
        return fresh
    }

    private suspend fun deliver(command: String) {
        try {
            ensureShell().writeText("$command\n")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            persistentShell = null
            // Fall back to a one-shot exec if the persistent shell dropped.
            runCatching { adb.execText(command, timeoutMs = 3_000) }
                .onFailure {
                    onLog(AdbLogEntry(tag = "INPUT", message = "Input failed: ${it.message}", severity = LogSeverity.WARN))
                }
        }
    }

    private fun enqueue(command: String, droppable: Boolean = false) {
        if (droppable && pending.get() > MAX_PENDING_MOVES) return
        pending.incrementAndGet()
        if (queue.trySend(command).isFailure) pending.decrementAndGet()
    }

    fun sendTap(x: Int, y: Int) {
        enqueue("input tap $x $y")
    }

    fun sendSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 220) {
        enqueue("input swipe $x1 $y1 $x2 $y2 ${durationMs.coerceIn(60, 2000)}")
    }

    fun sendMotionDown(x: Int, y: Int) {
        lastMoveTimeMs = System.currentTimeMillis()
        enqueue("input motionevent DOWN $x $y")
    }

    fun sendMotionMove(x: Int, y: Int) {
        val now = System.currentTimeMillis()
        if (now - lastMoveTimeMs < 28L) return // ~35Hz throttle keeps USB ADB queue lag-free
        lastMoveTimeMs = now
        enqueue("input motionevent MOVE $x $y", droppable = true)
    }

    fun sendMotionUp(x: Int, y: Int) {
        enqueue("input motionevent UP $x $y")
    }

    fun sendKey(key: RemoteKey) {
        enqueue("input keyevent ${key.keyCode}")
    }

    fun sendText(rawText: String) {
        if (rawText.isEmpty()) return
        enqueue(buildInputTextCommand(rawText))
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
        queue.close()
        worker.cancel()
        val shell = persistentShell
        persistentShell = null
        if (shell != null) {
            scope.launch(Dispatchers.IO) { runCatching { shell.close() } }
        }
    }
}
