package com.example.ui.screens

import android.view.Surface
import androidx.activity.compose.BackHandler
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.SwipeUp
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.CaptureEngineMode
import com.example.mirror.RemoteKey
import com.example.ui.ConnectionStage
import com.example.ui.MirrorUiState
import com.example.ui.strings.UiStrings
import com.example.ui.theme.CriticalCoral
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SuccessMint
import com.example.ui.theme.TelemetryAmber
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.hypot

@Composable
fun MirrorStageScreen(
    state: MirrorUiState,
    strings: UiStrings,
    onAttachSurface: (Surface?) -> Unit,
    onTap: (Float, Float) -> Unit,
    onSwipe: (Float, Float, Float, Float, Int) -> Unit,
    onMotionDown: (Float, Float) -> Unit,
    onMotionMove: (Float, Float) -> Unit,
    onMotionUp: (Float, Float) -> Unit,
    onSendKey: (RemoteKey) -> Unit,
    onSendText: (String) -> Unit,
    onRescueUnlock: (String) -> Unit,
    onSwipeUpUnlock: () -> Unit,
    onSnapshot: () -> Unit,
    onToggleCaptureMode: () -> Unit,
    onToggleRescuePad: () -> Unit,
    onDisconnect: () -> Unit,
    onGoToConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hostView = LocalView.current
    DisposableEffect(state.settings.keepScreenAwake, state.connectionStage) {
        val shouldKeep = state.settings.keepScreenAwake && state.connectionStage == ConnectionStage.CONNECTED
        hostView.keepScreenOn = shouldKeep
        onDispose { hostView.keepScreenOn = false }
    }

    val haptic = LocalHapticFeedback.current
    val connectedAt = state.connectedAtMs
    val uptimeText by produceState(initialValue = "", connectedAt) {
        while (true) {
            value = if (connectedAt == null) "" else formatElapsed(System.currentTimeMillis() - connectedAt)
            delay(1_000)
        }
    }

    val target = state.connectedTarget
    if (state.connectionStage != ConnectionStage.CONNECTED || target == null) {
        DisconnectedMirrorEmptyState(
            strings = strings,
            onGoToConnect = onGoToConnect,
            modifier = modifier
        )
        return
    }

    var showKeyboardBar by remember { mutableStateOf(false) }
    var textToSend by remember { mutableStateOf("") }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }
    var immersive by remember { mutableStateOf(false) }

    BackHandler(enabled = immersive) { immersive = false }

    fun pressKey(key: RemoteKey) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onSendKey(key)
    }

    fun sendTypedText() {
        if (textToSend.isNotEmpty()) {
            onSendText(textToSend)
            textToSend = ""
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Top Telemetry HUD
        if (!immersive) Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(SuccessMint)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = target.model,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    val mbps = String.format(Locale.US, "%.1f", state.decoderStats.bitrateKbps / 1000f)
                    val fps = state.decoderStats.fps
                    val fpsColor = when {
                        fps >= 24 -> SuccessMint
                        fps >= 12 -> TelemetryAmber
                        fps > 0 -> CriticalCoral
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = fpsColor)) { append("$fps FPS") }
                            append(" • $mbps Mbps • ${target.width}x${target.height}")
                            if (uptimeText.isNotEmpty()) append(" • $uptimeText")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalCyan,
                        maxLines = 1
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onToggleCaptureMode,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("toggle_engine_mode_button")
                    ) {
                        Text(
                            text = if (state.settings.captureMode == CaptureEngineMode.HYBRID_H264) "H.264" else "RAW",
                            style = MaterialTheme.typography.labelMedium,
                            color = TelemetryAmber
                        )
                    }

                    IconButton(
                        onClick = { immersive = true },
                        modifier = Modifier.testTag("enter_immersive_button")
                    ) {
                        Icon(
                            Icons.Default.Fullscreen,
                            contentDescription = strings.immersiveEnter,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    IconButton(
                        onClick = onSnapshot,
                        modifier = Modifier.testTag("snapshot_frame_button")
                    ) {
                        Icon(
                            Icons.Default.CameraAlt,
                            contentDescription = strings.snapshotBtn,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    IconButton(
                        onClick = onToggleRescuePad,
                        modifier = Modifier.testTag("toggle_rescue_pad_button")
                    ) {
                        Icon(
                            Icons.Default.Build,
                            contentDescription = strings.rescuePadTitle,
                            tint = if (state.showRescuePad) TelemetryAmber else SignalCyan
                        )
                    }

                    IconButton(
                        onClick = onDisconnect,
                        modifier = Modifier.testTag("mirror_disconnect_button")
                    ) {
                        Icon(
                            Icons.Default.LinkOff,
                            contentDescription = strings.disconnectBtn,
                            tint = CriticalCoral
                        )
                    }
                }
            }
        }

        // Live Video Stage (Zero-Copy MediaCodec SurfaceView + Fallback Framebuffer Bitmap + Touch Injector)
        val aspectRatio = (target.width.toFloat() / target.height.toFloat()).coerceIn(0.35f, 2.5f)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(14.dp))
                    .border(
                        1.dp,
                        if (state.decoderStats.fps > 0) SignalCyan.copy(alpha = 0.45f) else HairlineBorder,
                        RoundedCornerShape(14.dp)
                    )
                    .background(Color(0xFF05070B))
                    .testTag("mirror_touch_surface")
                    .pointerInput(state.settings.useMotionEventStream, target.width, target.height) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = size.width.coerceAtLeast(1).toFloat()
                            val h = size.height.coerceAtLeast(1).toFloat()
                            val startPos = down.position
                            val startTime = System.currentTimeMillis()
                            touchPoint = startPos

                            if (state.settings.useMotionEventStream) {
                                onMotionDown(startPos.x / w, startPos.y / h)
                            }

                            var lastPos = startPos
                            var moved = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: break
                                if (!change.pressed) {
                                    touchPoint = null
                                    val endPos = change.position
                                    val dist = hypot(endPos.x - startPos.x, endPos.y - startPos.y)
                                    val elapsed = (System.currentTimeMillis() - startTime).toInt().coerceIn(80, 1500)
                                    if (state.settings.useMotionEventStream) {
                                        onMotionUp(endPos.x / w, endPos.y / h)
                                    } else {
                                        if (dist < 18f) {
                                            if (elapsed >= 450) {
                                                // Long-press: a zero-length swipe held for the touch duration
                                                onSwipe(startPos.x / w, startPos.y / h, startPos.x / w, startPos.y / h, elapsed)
                                            } else {
                                                onTap(endPos.x / w, endPos.y / h)
                                            }
                                        } else {
                                            onSwipe(startPos.x / w, startPos.y / h, endPos.x / w, endPos.y / h, elapsed)
                                        }
                                    }
                                    break
                                } else {
                                    lastPos = change.position
                                    touchPoint = lastPos
                                    if (!moved && hypot(lastPos.x - startPos.x, lastPos.y - startPos.y) > 8f) {
                                        moved = true
                                    }
                                    if (state.settings.useMotionEventStream && moved) {
                                        onMotionMove(lastPos.x / w, lastPos.y / h)
                                    }
                                }
                            }
                        }
                    }
            ) {
                // Hardware MediaCodec SurfaceView
                AndroidView(
                    factory = { ctx ->
                        SurfaceView(ctx).apply {
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(holder: SurfaceHolder) {
                                    onAttachSurface(holder.surface)
                                }

                                override fun surfaceChanged(
                                    holder: SurfaceHolder,
                                    format: Int,
                                    width: Int,
                                    height: Int
                                ) {
                                    onAttachSurface(holder.surface)
                                }

                                override fun surfaceDestroyed(holder: SurfaceHolder) {
                                    onAttachSurface(null)
                                }
                            })
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Instant initial snapshot or Raw Framebuffer overlay when hardware H.264 codec hasn't rendered frames yet
                val showBitmapLayer = !state.decoderStats.codecActive ||
                    state.settings.captureMode == CaptureEngineMode.RAW_FRAMEBUFFER ||
                    state.decoderStats.decodedFrames == 0L

                if (showBitmapLayer && state.fallbackBitmap != null) {
                    Image(
                        bitmap = state.fallbackBitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (state.decoderStats.decodedFrames == 0L && state.fallbackBitmap == null) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = SignalCyan,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = strings.waitingFirstFrame,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Touch feedback indicator
                if (state.settings.showTouchFeedback && touchPoint != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        touchPoint?.let { pt ->
                            drawCircle(
                                color = SignalCyan.copy(alpha = 0.28f),
                                radius = 34f,
                                center = pt
                            )
                            drawCircle(
                                color = SignalCyan,
                                radius = 10f,
                                center = pt
                            )
                        }
                    }
                }
            }

            if (immersive) {
                FilledTonalIconButton(
                    onClick = { immersive = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(40.dp)
                        .testTag("exit_immersive_button")
                ) {
                    Icon(Icons.Default.FullscreenExit, contentDescription = strings.immersiveExit)
                }
            }
        }

        // Collapsible Broken-LCD Rescue Pad (PIN Unlock + D-Pad)
        AnimatedVisibility(visible = state.showRescuePad && !immersive) {
            BrokenLcdRescuePanel(
                strings = strings,
                onSendKey = onSendKey,
                onRescueUnlock = onRescueUnlock,
                onSwipeUpUnlock = onSwipeUpUnlock
            )
        }

        // Optional Keyboard Text Injector Bar
        AnimatedVisibility(visible = showKeyboardBar && !immersive) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = textToSend,
                        onValueChange = { textToSend = it },
                        placeholder = { Text(strings.textInputHint, style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendTypedText() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("remote_text_input")
                    )
                    IconButton(
                        onClick = { pressKey(RemoteKey.DEL) },
                        modifier = Modifier.testTag("remote_key_delete")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = strings.keyDelete)
                    }
                    IconButton(
                        onClick = { pressKey(RemoteKey.ENTER) },
                        modifier = Modifier.testTag("remote_key_enter")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardReturn, contentDescription = strings.keyEnter)
                    }
                    Button(
                        onClick = { sendTypedText() },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("send_remote_text_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = strings.sendTextBtn)
                    }
                }
            }
        }

        // Bottom Hardware & Navigation Control Dock
        if (!immersive) Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ControlKeyButton(Icons.AutoMirrored.Filled.ArrowBack, strings.keyBack, "key_back") {
                    pressKey(RemoteKey.BACK)
                }
                ControlKeyButton(Icons.Default.Home, strings.keyHome, "key_home") {
                    pressKey(RemoteKey.HOME)
                }
                ControlKeyButton(Icons.Default.ViewCarousel, strings.keyRecents, "key_recents") {
                    pressKey(RemoteKey.APP_SWITCH)
                }
                ControlKeyButton(Icons.Default.PowerSettingsNew, strings.keyPower, "key_power", tint = TelemetryAmber) {
                    pressKey(RemoteKey.POWER)
                }
                ControlKeyButton(Icons.AutoMirrored.Filled.VolumeDown, strings.keyVolDown, "key_vol_down") {
                    pressKey(RemoteKey.VOLUME_DOWN)
                }
                ControlKeyButton(Icons.AutoMirrored.Filled.VolumeUp, strings.keyVolUp, "key_vol_up") {
                    pressKey(RemoteKey.VOLUME_UP)
                }
                ControlKeyButton(
                    Icons.Default.Keyboard,
                    strings.keyKeyboard,
                    "toggle_keyboard_bar",
                    tint = if (showKeyboardBar) SignalCyan else MaterialTheme.colorScheme.onSurface
                ) {
                    showKeyboardBar = !showKeyboardBar
                }
            }
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val total = (ms / 1_000).coerceAtLeast(0)
    val h = total / 3_600
    val m = (total % 3_600) / 60
    val sec = total % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    } else {
        String.format(Locale.US, "%02d:%02d", m, sec)
    }
}

@Composable
private fun BrokenLcdRescuePanel(
    strings: UiStrings,
    onSendKey: (RemoteKey) -> Unit,
    onRescueUnlock: (String) -> Unit,
    onSwipeUpUnlock: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }

    Card(
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, TelemetryAmber.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.rescuePadTitle,
                style = MaterialTheme.typography.titleSmall,
                color = TelemetryAmber
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    placeholder = { Text(strings.rescuePinHint, style = MaterialTheme.typography.bodySmall) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        onRescueUnlock(pinInput)
                        pinInput = ""
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rescue_pin_input")
                )
                Button(
                    onClick = {
                        onRescueUnlock(pinInput)
                        pinInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TelemetryAmber),
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("rescue_unlock_button")
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = strings.wakeAndUnlockBtn)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Quick Wake & Swipe Up
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalIconButton(
                        onClick = { onSendKey(RemoteKey.WAKEUP) },
                        modifier = Modifier.testTag("rescue_wake_button")
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = strings.wakeOnlyBtn, tint = SuccessMint)
                    }
                    FilledTonalIconButton(
                        onClick = onSwipeUpUnlock,
                        modifier = Modifier.testTag("rescue_swipe_up_button")
                    ) {
                        Icon(Icons.Default.SwipeUp, contentDescription = strings.swipeUpBtn, tint = SignalCyan)
                    }
                }

                // Blind-Touch D-Pad Navigation (useful for first-boot dialogs)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(onClick = { onSendKey(RemoteKey.DPAD_LEFT) }) {
                        Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Left")
                    }
                    FilledTonalIconButton(onClick = { onSendKey(RemoteKey.DPAD_UP) }) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Up")
                    }
                    FilledTonalIconButton(
                        onClick = { onSendKey(RemoteKey.DPAD_CENTER) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Icon(Icons.Default.RadioButtonChecked, contentDescription = "Select", tint = SignalCyan)
                    }
                    FilledTonalIconButton(onClick = { onSendKey(RemoteKey.DPAD_DOWN) }) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Down")
                    }
                    FilledTonalIconButton(onClick = { onSendKey(RemoteKey.DPAD_RIGHT) }) {
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Right")
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlKeyButton(
    icon: ImageVector,
    contentDescription: String,
    tag: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .testTag(tag)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint)
    }
}

@Composable
private fun DisconnectedMirrorEmptyState(
    strings: UiStrings,
    onGoToConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ScreenShare,
                        contentDescription = null,
                        tint = SignalCyan,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Text(
                    text = strings.mirrorNotConnectedTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.mirrorNotConnectedBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onGoToConnect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("go_to_connect_from_mirror")
                ) {
                    Text(strings.goToConnectBtn, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
