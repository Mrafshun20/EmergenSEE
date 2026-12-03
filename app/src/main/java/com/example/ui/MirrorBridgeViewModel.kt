package com.example.ui

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.adb.AdbConnectionManager
import com.example.adb.AdbKeyManager
import com.example.adb.AdbLogEntry
import com.example.adb.LogSeverity
import com.example.adb.UsbAdbTransport
import com.example.data.AppLanguage
import com.example.data.CaptureEngineMode
import com.example.data.MirrorSettings
import com.example.data.MirrorSettingsRepository
import com.example.data.ResolutionPreset
import com.example.mirror.DecoderStats
import com.example.mirror.FrameBufferCaptureEngine
import com.example.mirror.RemoteInputController
import com.example.mirror.RemoteKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ConnectionStage {
    IDLE,
    REQUESTING_PERMISSION,
    HANDSHAKING,
    AWAITING_AUTHORIZATION,
    CONNECTED,
    ERROR
}

/** Localizable failure categories; the raw technical text travels separately in `errorMessage`. */
enum class UiError {
    PERMISSION_DENIED,
    NO_ADB_INTERFACE,
    AUTH_REJECTED,
    HANDSHAKE_FAILED,
    LINK_LOST
}

data class DetectedUsbDevice(
    val deviceId: Int,
    val deviceName: String,
    val productName: String,
    val manufacturerName: String,
    val vendorId: Int,
    val productId: Int,
    val hasAdbInterface: Boolean,
    val hasPermission: Boolean
)

data class ConnectedTargetInfo(
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val width: Int,
    val height: Int,
    val batteryPercent: Int?,
    val usbDeviceId: Int
)

data class MirrorUiState(
    val usbHostSupported: Boolean = true,
    val usbDevices: List<DetectedUsbDevice> = emptyList(),
    val connectionStage: ConnectionStage = ConnectionStage.IDLE,
    val errorMessage: String? = null,
    val error: UiError? = null,
    val connectedAtMs: Long? = null,
    val connectedTarget: ConnectedTargetInfo? = null,
    val decoderStats: DecoderStats = DecoderStats(),
    val fallbackBitmap: Bitmap? = null,
    val logs: List<AdbLogEntry> = emptyList(),
    val rsaSha256: String = "",
    val rsaMd5: String = "",
    val settings: MirrorSettings = MirrorSettings(),
    val showRescuePad: Boolean = false
)

class MirrorBridgeViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.aistudio.mirrorbridge.USB_PERMISSION"
        private const val MAX_LOG_ENTRIES = 160
    }

    private val appContext = application.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val keyManager = AdbKeyManager(appContext)
    private val settingsRepo = MirrorSettingsRepository(appContext)

    private val _uiState = MutableStateFlow(
        MirrorUiState(
            usbHostSupported = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        )
    )
    val uiState: StateFlow<MirrorUiState> = _uiState.asStateFlow()

    private var adbManager: AdbConnectionManager? = null
    private var captureEngine: FrameBufferCaptureEngine? = null
    private var inputController: RemoteInputController? = null
    private var activeSurface: Surface? = null
    private var connectJob: Job? = null
    private var pendingDeviceIdForConnect: Int? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> {
                    val device = getUsbDeviceExtra(intent)
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    scanUsbDevices()
                    if (granted && device != null) {
                        appendLog(AdbLogEntry(tag = "USB", message = "USB Host permission granted for ${device.productName ?: device.deviceName}", severity = LogSeverity.SUCCESS))
                        if (pendingDeviceIdForConnect == device.deviceId) {
                            pendingDeviceIdForConnect = null
                            establishAdbSession(device)
                        }
                    } else {
                        pendingDeviceIdForConnect = null
                        appendLog(AdbLogEntry(tag = "USB", message = "USB Host permission denied by user.", severity = LogSeverity.WARN))
                        _uiState.update {
                            it.copy(
                                connectionStage = ConnectionStage.IDLE,
                                error = UiError.PERMISSION_DENIED,
                                errorMessage = "USB Host permission denied."
                            )
                        }
                    }
                }

                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = getUsbDeviceExtra(intent)
                    appendLog(AdbLogEntry(tag = "USB", message = "USB OTG device attached: ${device?.productName ?: device?.deviceName ?: "unknown"}", severity = LogSeverity.INFO))
                    scanUsbDevices()
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = getUsbDeviceExtra(intent)
                    appendLog(AdbLogEntry(tag = "USB", message = "USB OTG device detached: ${device?.productName ?: device?.deviceName ?: "unknown"}", severity = LogSeverity.WARN))
                    if (device != null && _uiState.value.connectedTarget?.usbDeviceId == device.deviceId) {
                        disconnect()
                    }
                    scanUsbDevices()
                }
            }
        }
    }

    init {
        registerUsbReceiver()
        loadCryptoFingerprints()
        observeSettings()
        scanUsbDevices()
    }

    private fun registerUsbReceiver() {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            appContext,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun loadCryptoFingerprints() {
        viewModelScope.launch(Dispatchers.Default) {
            keyManager.getOrCreateKeyPair()
            val sha = keyManager.getSha256Fingerprint()
            val md5 = keyManager.getMd5Fingerprint()
            _uiState.update { it.copy(rsaSha256 = sha, rsaMd5 = md5) }
            appendLog(AdbLogEntry(tag = "CRYPTO", message = "Local RSA-2048 ADB key ready (SHA-256: ${sha.take(23)}...)", severity = LogSeverity.SUCCESS))
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { newSettings ->
                val previous = _uiState.value.settings
                _uiState.update { it.copy(settings = newSettings) }
                val connected = _uiState.value.connectedTarget
                if (connected != null && (
                        previous.captureMode != newSettings.captureMode ||
                            previous.resolutionPreset != newSettings.resolutionPreset ||
                            previous.bitrateMbps != newSettings.bitrateMbps
                        )
                ) {
                    captureEngine?.start(connected.width, connected.height, newSettings)
                }
            }
        }
    }

    fun scanUsbDevices() {
        val rawMap = runCatching { usbManager.deviceList }.getOrDefault(emptyMap())
        val mapped = rawMap.values.map { dev ->
            DetectedUsbDevice(
                deviceId = dev.deviceId,
                deviceName = dev.deviceName,
                productName = dev.productName?.takeIf { it.isNotBlank() } ?: "Android USB Device",
                manufacturerName = dev.manufacturerName?.takeIf { it.isNotBlank() } ?: "USB OTG",
                vendorId = dev.vendorId,
                productId = dev.productId,
                hasAdbInterface = UsbAdbTransport.findAdbInterface(dev) != null,
                hasPermission = usbManager.hasPermission(dev)
            )
        }.sortedByDescending { it.hasAdbInterface }
        _uiState.update { it.copy(usbDevices = mapped) }
    }

    fun handleAttachedIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            scanUsbDevices()
        }
    }

    fun connectToDevice(deviceId: Int) {
        val device = usbManager.deviceList.values.firstOrNull { it.deviceId == deviceId }
        if (device == null) {
            appendLog(AdbLogEntry(tag = "USB", message = "Selected USB device is no longer attached.", severity = LogSeverity.ERROR))
            scanUsbDevices()
            return
        }
        if (UsbAdbTransport.findAdbInterface(device) == null) {
            _uiState.update {
                it.copy(
                    connectionStage = ConnectionStage.ERROR,
                    error = UiError.NO_ADB_INTERFACE,
                    errorMessage = "No ADB interface (0xFF/0x42/0x01) exposed by the target."
                )
            }
            return
        }

        if (!usbManager.hasPermission(device)) {
            pendingDeviceIdForConnect = device.deviceId
            _uiState.update {
                it.copy(
                    connectionStage = ConnectionStage.REQUESTING_PERMISSION,
                    errorMessage = null,
                    error = null
                )
            }
            val permIntent = Intent(ACTION_USB_PERMISSION).setPackage(appContext.packageName)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(appContext, 0, permIntent, flags)
            appendLog(AdbLogEntry(tag = "USB", message = "Requesting Android USB Host permission for ${device.productName ?: device.deviceName}...", severity = LogSeverity.INFO))
            usbManager.requestPermission(device, pendingIntent)
        } else {
            establishAdbSession(device)
        }
    }

    private fun establishAdbSession(device: UsbDevice) {
        disconnectInternal(silent = true)
        _uiState.update {
            it.copy(
                connectionStage = ConnectionStage.HANDSHAKING,
                errorMessage = null,
                error = null,
                connectedAtMs = null,
                fallbackBitmap = null,
                decoderStats = DecoderStats()
            )
        }

        connectJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val transport = UsbAdbTransport.open(usbManager, device)
                val adb = AdbConnectionManager(
                    transport = transport,
                    keyManager = keyManager,
                    scope = viewModelScope,
                    onLog = ::appendLog
                )
                adbManager = adb
                adb.onConnectionLost = { reason -> handleLinkLost(reason) }

                // Mirror awaiting-auth banner into UI state during RSA key negotiation
                val authMonitorJob = launch {
                    adb.awaitingAuth.collect { waiting ->
                        if (waiting && _uiState.value.connectionStage == ConnectionStage.HANDSHAKING) {
                            _uiState.update { it.copy(connectionStage = ConnectionStage.AWAITING_AUTHORIZATION) }
                        }
                    }
                }

                val handshake = adb.connect()
                authMonitorJob.cancel()

                // Query device telemetry over rootless ADB exec
                val model = handshake.productModel
                    ?: runCatching { adb.execText("getprop ro.product.model") }.getOrDefault("Android Target")
                val androidRelease = runCatching { adb.execText("getprop ro.build.version.release") }.getOrDefault("?")
                val sdkInt = runCatching { adb.execText("getprop ro.build.version.sdk").toInt() }.getOrDefault(30)
                val (width, height) = parseWmSize(runCatching { adb.execText("wm size") }.getOrDefault(""))
                val battery = parseBatteryLevel(runCatching { adb.execText("dumpsys battery") }.getOrDefault(""))

                val info = ConnectedTargetInfo(
                    model = model.ifBlank { device.productName ?: "Android Target" },
                    androidVersion = androidRelease,
                    sdkInt = sdkInt,
                    width = width,
                    height = height,
                    batteryPercent = battery,
                    usbDeviceId = device.deviceId
                )

                val input = RemoteInputController(adb, viewModelScope, ::appendLog)
                val engine = FrameBufferCaptureEngine(
                    adb = adb,
                    scope = viewModelScope,
                    onStats = { stats -> _uiState.update { it.copy(decoderStats = stats) } },
                    onFallbackBitmap = { bmp -> _uiState.update { it.copy(fallbackBitmap = bmp) } },
                    onLog = ::appendLog
                )
                inputController = input
                captureEngine = engine
                activeSurface?.let { engine.setSurface(it) }

                _uiState.update {
                    it.copy(
                        connectionStage = ConnectionStage.CONNECTED,
                        connectedTarget = info,
                        connectedAtMs = System.currentTimeMillis(),
                        errorMessage = null,
                        error = null,
                        showRescuePad = it.settings.autoOpenRescuePad
                    )
                }

                appendLog(
                    AdbLogEntry(
                        tag = "TARGET",
                        message = "Connected to ${info.model} (Android ${info.androidVersion}, ${info.width}x${info.height}, Bat ${info.batteryPercent ?: "--"}%)",
                        severity = LogSeverity.SUCCESS
                    )
                )

                engine.start(info.width, info.height, _uiState.value.settings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                appendLog(AdbLogEntry(tag = "ERROR", message = "ADB session error: ${e.message}", severity = LogSeverity.ERROR))
                disconnectInternal(silent = true)
                val kind = if (e.message?.contains("RSA authentication") == true) {
                    UiError.AUTH_REJECTED
                } else {
                    UiError.HANDSHAKE_FAILED
                }
                _uiState.update {
                    it.copy(
                        connectionStage = ConnectionStage.ERROR,
                        error = kind,
                        errorMessage = e.message ?: "USB ADB handshake failed."
                    )
                }
            }
        }
    }

    fun disconnect() {
        disconnectInternal(silent = false)
    }

    /** Called from the ADB reader thread when the cable is pulled or the target resets. */
    private fun handleLinkLost(reason: String) {
        viewModelScope.launch {
            if (_uiState.value.connectionStage != ConnectionStage.CONNECTED) return@launch
            disconnectInternal(silent = true)
            _uiState.update {
                it.copy(
                    connectionStage = ConnectionStage.ERROR,
                    connectedTarget = null,
                    connectedAtMs = null,
                    decoderStats = DecoderStats(),
                    fallbackBitmap = null,
                    error = UiError.LINK_LOST,
                    errorMessage = reason
                )
            }
        }
    }

    fun dismissError() {
        _uiState.update {
            it.copy(
                error = null,
                errorMessage = null,
                connectionStage = if (it.connectionStage == ConnectionStage.ERROR) ConnectionStage.IDLE else it.connectionStage
            )
        }
    }

    private fun disconnectInternal(silent: Boolean) {
        connectJob?.cancel()
        connectJob = null
        captureEngine?.stop()
        captureEngine = null
        inputController?.close()
        inputController = null
        adbManager?.close()
        adbManager = null
        if (!silent) {
            _uiState.update {
                it.copy(
                    connectionStage = ConnectionStage.IDLE,
                    connectedTarget = null,
                    connectedAtMs = null,
                    decoderStats = DecoderStats(),
                    fallbackBitmap = null,
                    errorMessage = null,
                    error = null
                )
            }
        }
    }

    fun attachVideoSurface(surface: Surface?) {
        activeSurface = surface
        captureEngine?.setSurface(surface)
    }

    fun triggerInstantSnapshot() {
        viewModelScope.launch(Dispatchers.IO) {
            captureEngine?.captureSingleSnapshot()
        }
    }

    fun toggleCaptureMode() {
        val next = if (_uiState.value.settings.captureMode == CaptureEngineMode.HYBRID_H264) {
            CaptureEngineMode.RAW_FRAMEBUFFER
        } else {
            CaptureEngineMode.HYBRID_H264
        }
        setCaptureMode(next)
    }

    fun toggleRescuePad() {
        _uiState.update { it.copy(showRescuePad = !it.showRescuePad) }
    }

    // Input forwarding helpers (normalized 0f..1f viewport coords -> target physical pixels)
    fun onMirrorTap(normX: Float, normY: Float) {
        val target = _uiState.value.connectedTarget ?: return
        val x = (normX.coerceIn(0f, 1f) * target.width).toInt()
        val y = (normY.coerceIn(0f, 1f) * target.height).toInt()
        inputController?.sendTap(x, y)
    }

    fun onMirrorSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Int = 220) {
        val target = _uiState.value.connectedTarget ?: return
        val x1 = (startX.coerceIn(0f, 1f) * target.width).toInt()
        val y1 = (startY.coerceIn(0f, 1f) * target.height).toInt()
        val x2 = (endX.coerceIn(0f, 1f) * target.width).toInt()
        val y2 = (endY.coerceIn(0f, 1f) * target.height).toInt()
        inputController?.sendSwipe(x1, y1, x2, y2, durationMs)
    }

    fun onMirrorMotionDown(normX: Float, normY: Float) {
        val target = _uiState.value.connectedTarget ?: return
        val x = (normX.coerceIn(0f, 1f) * target.width).toInt()
        val y = (normY.coerceIn(0f, 1f) * target.height).toInt()
        inputController?.sendMotionDown(x, y)
    }

    fun onMirrorMotionMove(normX: Float, normY: Float) {
        val target = _uiState.value.connectedTarget ?: return
        val x = (normX.coerceIn(0f, 1f) * target.width).toInt()
        val y = (normY.coerceIn(0f, 1f) * target.height).toInt()
        inputController?.sendMotionMove(x, y)
    }

    fun onMirrorMotionUp(normX: Float, normY: Float) {
        val target = _uiState.value.connectedTarget ?: return
        val x = (normX.coerceIn(0f, 1f) * target.width).toInt()
        val y = (normY.coerceIn(0f, 1f) * target.height).toInt()
        inputController?.sendMotionUp(x, y)
    }

    fun sendRemoteKey(key: RemoteKey) {
        inputController?.sendKey(key)
    }

    fun sendRemoteText(text: String) {
        inputController?.sendText(text)
    }

    fun performRescueUnlock(pin: String) {
        val target = _uiState.value.connectedTarget ?: return
        inputController?.performRescueUnlock(pin, target.width, target.height)
    }

    fun swipeUpToUnlock() {
        val target = _uiState.value.connectedTarget ?: return
        inputController?.sendSwipe(
            target.width / 2,
            (target.height * 0.84f).toInt(),
            target.width / 2,
            (target.height * 0.22f).toInt(),
            260
        )
    }

    fun rotateRsaKey() {
        viewModelScope.launch(Dispatchers.Default) {
            keyManager.rotateKeyPair()
            val sha = keyManager.getSha256Fingerprint()
            val md5 = keyManager.getMd5Fingerprint()
            _uiState.update { it.copy(rsaSha256 = sha, rsaMd5 = md5) }
            appendLog(AdbLogEntry(tag = "CRYPTO", message = "Generated fresh local RSA-2048 ADB keypair.", severity = LogSeverity.WARN))
        }
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    // Settings mutations
    fun setCaptureMode(mode: CaptureEngineMode) = viewModelScope.launch { settingsRepo.updateCaptureMode(mode) }
    fun setResolution(preset: ResolutionPreset) = viewModelScope.launch { settingsRepo.updateResolution(preset) }
    fun setBitrate(mbps: Int) = viewModelScope.launch { settingsRepo.updateBitrate(mbps) }
    fun setMotionEventStream(enabled: Boolean) = viewModelScope.launch { settingsRepo.updateMotionEventStream(enabled) }
    fun setKeepAwake(enabled: Boolean) = viewModelScope.launch { settingsRepo.updateKeepAwake(enabled) }
    fun setTouchFeedback(enabled: Boolean) = viewModelScope.launch { settingsRepo.updateTouchFeedback(enabled) }
    fun setAutoRescue(enabled: Boolean) = viewModelScope.launch { settingsRepo.updateAutoRescue(enabled) }
    fun setLanguage(language: AppLanguage) = viewModelScope.launch { settingsRepo.updateLanguage(language) }

    fun toggleLanguage() {
        val next = if (_uiState.value.settings.language == AppLanguage.PERSIAN) {
            AppLanguage.ENGLISH
        } else {
            AppLanguage.PERSIAN
        }
        setLanguage(next)
    }

    private fun appendLog(entry: AdbLogEntry) {
        _uiState.update { state ->
            val updated = (state.logs + entry).takeLast(MAX_LOG_ENTRIES)
            state.copy(logs = updated)
        }
    }

    private fun parseWmSize(output: String): Pair<Int, Int> {
        val regex = Regex("""(\d{3,4})x(\d{3,4})""")
        val matches = regex.findAll(output).toList()
        val chosen = matches.lastOrNull() // Prefer Override size if present, else Physical size
        return if (chosen != null) {
            chosen.groupValues[1].toInt() to chosen.groupValues[2].toInt()
        } else {
            1080 to 2400
        }
    }

    private fun parseBatteryLevel(output: String): Int? {
        val regex = Regex("""level:\s*(\d+)""")
        return regex.find(output)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getUsbDeviceExtra(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { appContext.unregisterReceiver(usbReceiver) }
        disconnectInternal(silent = true)
    }
}
