package com.example.adb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class LogSeverity { INFO, SUCCESS, WARN, ERROR }

data class AdbLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val tag: String,
    val message: String,
    val severity: LogSeverity = LogSeverity.INFO
)

data class AdbDeviceHandshake(
    val banner: String,
    val maxData: Int,
    val productModel: String?,
    val productDevice: String?
)

/**
 * A multiplexed logical ADB stream (e.g. `exec:screenrecord ...` or `shell:`).
 */
class AdbStream internal constructor(
    val localId: Int,
    private val connection: AdbConnectionManager
) {
    @Volatile
    var remoteId: Int = 0
        internal set

    internal val openDeferred = CompletableDeferred<Unit>()
    internal val writeReadyChannel = Channel<Unit>(Channel.CONFLATED)
    // Unbounded on purpose: dropping a WRTE chunk would silently corrupt H.264 / screencap data.
    val incomingChunks = Channel<ByteArray>(capacity = Channel.UNLIMITED)

    @Volatile
    var isClosed: Boolean = false
        private set

    suspend fun write(data: ByteArray) {
        if (isClosed) throw IOException("ADB stream #$localId is closed")
        var offset = 0
        val maxChunk = connection.maxPayloadSize.coerceIn(4096, 64 * 1024)
        while (offset < data.size) {
            val end = minOf(offset + maxChunk, data.size)
            val slice = data.copyOfRange(offset, end)
            connection.sendWrite(localId, remoteId, slice)
            // Wait for OKAY acknowledgement from adbd before next WRTE
            withTimeout(4_000) { writeReadyChannel.receive() }
            offset = end
        }
    }

    suspend fun writeText(command: String) {
        write(command.toByteArray(Charsets.UTF_8))
    }

    internal fun onRemoteOkay(remoteId: Int) {
        if (this.remoteId == 0) {
            this.remoteId = remoteId
            openDeferred.complete(Unit)
        } else {
            writeReadyChannel.trySend(Unit)
        }
    }

    internal fun onRemoteData(payload: ByteArray) {
        if (!isClosed && payload.isNotEmpty()) {
            incomingChunks.trySend(payload)
        }
    }

    internal fun onRemoteClose() {
        if (!isClosed) {
            isClosed = true
            if (!openDeferred.isCompleted) {
                openDeferred.completeExceptionally(IOException("Stream #$localId rejected/closed by target"))
            }
            incomingChunks.close()
            writeReadyChannel.close()
        }
    }

    suspend fun close() {
        if (!isClosed) {
            isClosed = true
            runCatching {
                if (remoteId != 0) {
                    connection.sendClose(localId, remoteId)
                }
            }
            incomingChunks.close()
            writeReadyChannel.close()
            connection.unregisterStream(localId)
        }
    }
}

/**
 * Full multiplexed ADB client session over Android USB Host OTG.
 * Handles CNXN handshake, RSA-2048 AUTH_SIGNATURE / AUTH_RSAPUBLICKEY flow,
 * and concurrent stream multiplexing (video stream + input control + telemetry).
 */
class AdbConnectionManager(
    private val transport: UsbAdbTransport,
    private val keyManager: AdbKeyManager,
    private val scope: CoroutineScope,
    private val onLog: (AdbLogEntry) -> Unit
) {
    private val nextLocalId = AtomicInteger(1)
    private val streams = ConcurrentHashMap<Int, AdbStream>()
    private var readerJob: Job? = null

    @Volatile
    var maxPayloadSize: Int = 4096
        private set

    @Volatile
    var isConnected: Boolean = false
        private set

    /** Invoked once (from an IO thread) when the USB link dies without an explicit close(). */
    @Volatile
    var onConnectionLost: ((String) -> Unit)? = null

    private val _awaitingAuth = MutableStateFlow(false)
    val awaitingAuth: StateFlow<Boolean> = _awaitingAuth.asStateFlow()

    suspend fun connect(): AdbDeviceHandshake {
        log("ADB", "Sending CNXN banner over USB bulk OUT...", LogSeverity.INFO)
        transport.writePacket(
            AdbPacket(
                command = AdbProtocol.A_CNXN,
                arg0 = AdbProtocol.CONNECT_VERSION,
                arg1 = AdbProtocol.CONNECT_MAXDATA,
                payload = AdbProtocol.HOST_BANNER.toByteArray(Charsets.UTF_8)
            )
        )

        var signatureAttempted = false
        var publicKeySent = false

        while (true) {
            val timeout = if (publicKeySent) 45_000 else 8_000
            val packet = transport.readPacket(timeoutMs = timeout)
            when (packet.command) {
                AdbProtocol.A_AUTH -> {
                    if (packet.arg0 != AdbProtocol.AUTH_TOKEN) {
                        throw IOException("Unexpected AUTH subtype: ${packet.arg0}")
                    }
                    if (!signatureAttempted) {
                        signatureAttempted = true
                        log("AUTH", "Received 20-byte RSA challenge token. Signing locally (RSA-2048)...", LogSeverity.INFO)
                        val signature = keyManager.signAuthToken(packet.payload)
                        transport.writePacket(
                            AdbPacket(
                                command = AdbProtocol.A_AUTH,
                                arg0 = AdbProtocol.AUTH_SIGNATURE,
                                arg1 = 0,
                                payload = signature
                            )
                        )
                    } else if (!publicKeySent) {
                        publicKeySent = true
                        _awaitingAuth.value = true
                        log(
                            "AUTH",
                            "Key not yet cached on target. Sending ADB RSA public key; waiting for target authorization...",
                            LogSeverity.WARN
                        )
                        val pubKeyPayload = keyManager.getAdbPublicKeyPayload()
                        transport.writePacket(
                            AdbPacket(
                                command = AdbProtocol.A_AUTH,
                                arg0 = AdbProtocol.AUTH_RSAPUBLICKEY,
                                arg1 = 0,
                                payload = pubKeyPayload
                            )
                        )
                    } else {
                        throw IOException("Target device rejected ADB RSA authentication.")
                    }
                }

                AdbProtocol.A_CNXN -> {
                    _awaitingAuth.value = false
                    isConnected = true
                    maxPayloadSize = packet.arg1.coerceIn(4096, AdbProtocol.CONNECT_MAXDATA)
                    val banner = String(packet.payload, Charsets.UTF_8).trimEnd('\u0000')
                    log("ADB", "CNXN established (maxdata=$maxPayloadSize): $banner", LogSeverity.SUCCESS)
                    startReaderLoop()
                    return parseHandshake(banner, maxPayloadSize)
                }

                else -> {
                    log("ADB", "Ignoring pre-CNXN packet ${AdbProtocol.commandName(packet.command)}", LogSeverity.WARN)
                }
            }
        }
    }

    private fun startReaderLoop() {
        readerJob = scope.launch(Dispatchers.IO) {
            var fastFailures = 0
            try {
                while (isActive && isConnected) {
                    val startedAtNs = System.nanoTime()
                    val packet = try {
                        transport.readPacket(timeoutMs = 2_500)
                    } catch (e: IOException) {
                        if (!isConnected) break
                        // A bulk-IN idle timeout takes ~2.5 s. A failure that returns almost instantly
                        // means the endpoint is dead (cable pulled / device reset) - stop spinning.
                        val elapsedMs = (System.nanoTime() - startedAtNs) / 1_000_000
                        if (elapsedMs < 400) {
                            fastFailures++
                            if (fastFailures >= 6) {
                                reportConnectionLost(e.message ?: "USB read failed")
                                break
                            }
                            delay(40)
                        } else {
                            fastFailures = 0
                        }
                        continue
                    }
                    fastFailures = 0

                    when (packet.command) {
                        AdbProtocol.A_OKAY -> {
                            streams[packet.arg1]?.onRemoteOkay(packet.arg0)
                        }

                        AdbProtocol.A_WRTE -> {
                            val localId = packet.arg1
                            val remoteId = packet.arg0
                            streams[localId]?.onRemoteData(packet.payload)
                            // Flow control: acknowledge WRTE with OKAY immediately
                            runCatching {
                                transport.writePacket(
                                    AdbPacket(AdbProtocol.A_OKAY, localId, remoteId)
                                )
                            }
                        }

                        AdbProtocol.A_CLSE -> {
                            val localId = packet.arg1
                            val stream = streams.remove(localId)
                            stream?.onRemoteClose()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reportConnectionLost(e.message ?: "Transport read loop failed")
            } finally {
                streams.values.forEach { it.onRemoteClose() }
                streams.clear()
            }
        }
    }

    private fun reportConnectionLost(reason: String) {
        if (!isConnected) return
        isConnected = false
        log("USB", "Transport link lost: $reason", LogSeverity.ERROR)
        onConnectionLost?.invoke(reason)
    }

    suspend fun openStream(destination: String, timeoutMs: Long = 6_000): AdbStream {
        if (!isConnected) throw IOException("ADB session is not connected")
        val localId = nextLocalId.getAndIncrement()
        val stream = AdbStream(localId, this)
        streams[localId] = stream
        val payload = "$destination\u0000".toByteArray(Charsets.UTF_8)
        transport.writePacket(AdbPacket(AdbProtocol.A_OPEN, localId, 0, payload))
        withTimeout(timeoutMs) {
            stream.openDeferred.await()
        }
        return stream
    }

    suspend fun execBinary(command: String, timeoutMs: Long = 8_000): ByteArray {
        val stream = openStream("exec:$command", timeoutMs)
        val out = ByteArrayOutputStream()
        return try {
            withTimeout(timeoutMs) {
                for (chunk in stream.incomingChunks) {
                    out.write(chunk)
                }
            }
            out.toByteArray()
        } finally {
            stream.close()
        }
    }

    suspend fun execText(command: String, timeoutMs: Long = 5_000): String {
        val bytes = execBinary(command, timeoutMs)
        return String(bytes, Charsets.UTF_8).trim()
    }

    internal suspend fun sendWrite(localId: Int, remoteId: Int, payload: ByteArray) {
        transport.writePacket(AdbPacket(AdbProtocol.A_WRTE, localId, remoteId, payload))
    }

    internal suspend fun sendClose(localId: Int, remoteId: Int) {
        transport.writePacket(AdbPacket(AdbProtocol.A_CLSE, localId, remoteId))
    }

    internal fun unregisterStream(localId: Int) {
        streams.remove(localId)
    }

    fun close() {
        isConnected = false
        _awaitingAuth.value = false
        readerJob?.cancel()
        streams.values.forEach { it.onRemoteClose() }
        streams.clear()
        transport.close()
        log("ADB", "USB ADB session closed cleanly.", LogSeverity.INFO)
    }

    private fun parseHandshake(banner: String, maxData: Int): AdbDeviceHandshake {
        val props = banner.substringAfter("device::", "")
            .split(';')
            .mapNotNull { entry ->
                val idx = entry.indexOf('=')
                if (idx > 0) entry.substring(0, idx) to entry.substring(idx + 1) else null
            }
            .toMap()
        return AdbDeviceHandshake(
            banner = banner,
            maxData = maxData,
            productModel = props["ro.product.model"],
            productDevice = props["ro.product.device"]
        )
    }

    private fun log(tag: String, msg: String, severity: LogSeverity) {
        onLog(AdbLogEntry(tag = tag, message = msg, severity = severity))
    }
}
