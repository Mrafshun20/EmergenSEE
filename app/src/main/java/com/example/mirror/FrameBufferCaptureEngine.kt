package com.example.mirror

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Surface
import com.example.adb.AdbConnectionManager
import com.example.adb.AdbLogEntry
import com.example.adb.AdbStream
import com.example.adb.LogSeverity
import com.example.data.CaptureEngineMode
import com.example.data.MirrorSettings
import com.example.data.ResolutionPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Dual-pipeline rootless ADB display capture engine:
 * 1. Primary (Hybrid H.264): Captures an immediate PNG snapshot (for instant static lock-screen visibility)
 *    and streams hardware-encoded H.264 over `exec:screenrecord --output-format=h264 -` into MediaCodec.
 * 2. Fallback (Raw Framebuffer): Reads raw RGBA8888 framebuffer (`exec:screencap`) or PNG (`exec:screencap -p`)
 *    for devices where `screenrecord` is unavailable or restricted.
 */
class FrameBufferCaptureEngine(
    private val adb: AdbConnectionManager,
    private val scope: CoroutineScope,
    private val onStats: (DecoderStats) -> Unit,
    private val onFallbackBitmap: (Bitmap) -> Unit,
    private val onLog: (AdbLogEntry) -> Unit
) {
    private var captureJob: Job? = null
    private var activeVideoStream: AdbStream? = null
    private var decoder: H264NalStreamDecoder? = null
    private var attachedSurface: Surface? = null

    fun setSurface(surface: Surface?) {
        attachedSurface = surface
        val rebound = decoder?.attachSurface(surface) == true
        if (rebound && surface != null) {
            // The codec was rebuilt mid-GOP: restart the screenrecord segment so the first
            // frame the new codec sees is a clean keyframe.
            val stream = activeVideoStream
            if (stream != null) {
                scope.launch(Dispatchers.IO) { runCatching { stream.close() } }
            }
        }
    }

    fun start(
        targetWidth: Int,
        targetHeight: Int,
        settings: MirrorSettings
    ) {
        stop()

        val (streamW, streamH) = computeStreamSize(
            targetWidth.coerceAtLeast(360),
            targetHeight.coerceAtLeast(640),
            settings.resolutionPreset
        )

        captureJob = scope.launch(Dispatchers.IO) {
            // Instant initial snapshot so even a static first-boot lock screen appears right away
            captureSingleSnapshot()

            when (settings.captureMode) {
                CaptureEngineMode.HYBRID_H264 -> {
                    runH264StreamLoop(streamW, streamH, settings.bitrateMbps)
                }
                CaptureEngineMode.RAW_FRAMEBUFFER -> {
                    runRawFramebufferLoop()
                }
            }
        }
    }

    suspend fun captureSingleSnapshot(): Bitmap? {
        return try {
            val pngBytes = adb.execBinary("screencap -p", timeoutMs = 9_000)
            if (pngBytes.size > 24) {
                val bmp = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
                if (bmp != null) {
                    onFallbackBitmap(bmp)
                    onLog(
                        AdbLogEntry(
                            tag = "FRAME",
                            message = "Captured instant framebuffer snapshot (${bmp.width}x${bmp.height})",
                            severity = LogSeverity.SUCCESS
                        )
                    )
                }
                bmp
            } else null
        } catch (e: Exception) {
            onLog(AdbLogEntry(tag = "FRAME", message = "Snapshot failed: ${e.message}", severity = LogSeverity.WARN))
            null
        }
    }

    private suspend fun runH264StreamLoop(width: Int, height: Int, bitrateMbps: Int) {
        val bps = bitrateMbps * 1_000_000
        val h264Decoder = H264NalStreamDecoder(
            videoWidth = width,
            videoHeight = height,
            onStatsUpdate = onStats,
            onError = { err ->
                onLog(AdbLogEntry(tag = "CODEC", message = err, severity = LogSeverity.ERROR))
            }
        )
        decoder = h264Decoder
        attachedSurface?.let { h264Decoder.attachSurface(it) }

        val cmd = "screenrecord --output-format=h264 --bit-rate $bps --size ${width}x${height} -"
        onLog(AdbLogEntry(tag = "VIDEO", message = "Starting H.264 pipeline: exec:$cmd", severity = LogSeverity.INFO))

        var consecutiveFailures = 0
        while (scope.isActive && adb.isConnected) {
            try {
                val stream = adb.openStream("exec:$cmd", timeoutMs = 8_000)
                activeVideoStream = stream
                var receivedAny = false
                for (chunk in stream.incomingChunks) {
                    if (!scope.isActive) break
                    receivedAny = true
                    h264Decoder.feedBytes(chunk)
                }
                stream.close()
                activeVideoStream = null

                if (receivedAny) {
                    // screenrecord reaches its 180s cap cleanly; restart seamlessly
                    consecutiveFailures = 0
                    onLog(AdbLogEntry(tag = "VIDEO", message = "Refreshing H.264 stream segment...", severity = LogSeverity.INFO))
                } else {
                    consecutiveFailures++
                    if (consecutiveFailures >= 2) {
                        onLog(
                            AdbLogEntry(
                                tag = "VIDEO",
                                message = "H.264 stream unavailable on target; switching automatically to Raw Framebuffer mode.",
                                severity = LogSeverity.WARN
                            )
                        )
                        h264Decoder.release()
                        decoder = null
                        runRawFramebufferLoop()
                        return
                    }
                    delay(500)
                }
            } catch (e: Exception) {
                if (!scope.isActive || !adb.isConnected) break
                consecutiveFailures++
                onLog(AdbLogEntry(tag = "VIDEO", message = "Stream restart (${e.message})", severity = LogSeverity.WARN))
                if (consecutiveFailures >= 3) {
                    runRawFramebufferLoop()
                    return
                }
                delay(700)
            }
        }
    }

    private suspend fun runRawFramebufferLoop() {
        onLog(
            AdbLogEntry(
                tag = "FRAME",
                message = "Running Raw Framebuffer capture loop (exec:screencap)...",
                severity = LogSeverity.INFO
            )
        )
        var frames = 0L
        while (scope.isActive && adb.isConnected) {
            val t0 = System.currentTimeMillis()
            val bmp = readRawOrPngFrame()
            if (bmp != null) {
                frames++
                onFallbackBitmap(bmp)
                val dt = (System.currentTimeMillis() - t0).coerceAtLeast(1)
                val fps = (1_000L / dt).toInt().coerceIn(1, 30)
                onStats(
                    DecoderStats(
                        fps = fps,
                        bitrateKbps = ((bmp.byteCount * 8L) / dt).toInt(),
                        decodedFrames = frames,
                        codecActive = false
                    )
                )
            } else {
                delay(400)
            }
        }
    }

    private suspend fun readRawOrPngFrame(): Bitmap? {
        // First try raw RGBA8888 screencap (much faster than PNG encoding on target CPU)
        val raw = runCatching { adb.execBinary("screencap", timeoutMs = 9_000) }.getOrNull()
        if (raw != null && raw.size >= 16) {
            parseRawScreencap(raw)?.let { return it }
        }
        // Fallback to PNG screencap -p
        val png = runCatching { adb.execBinary("screencap -p", timeoutMs = 9_000) }.getOrNull()
        return if (png != null && png.size > 24) {
            BitmapFactory.decodeByteArray(png, 0, png.size)
        } else null
    }

    private fun parseRawScreencap(raw: ByteArray): Bitmap? {
        val header = ByteBuffer.wrap(raw, 0, 16).order(ByteOrder.LITTLE_ENDIAN)
        val width = header.int
        val height = header.int
        val format = header.int // 1 = PIXEL_FORMAT_RGBA_8888
        if (width !in 100..4096 || height !in 100..4096 || format != 1) return null
        val pixelBytes = width * height * 4
        val headerOffset = when {
            raw.size == pixelBytes + 16 -> 16 // Android 8+ includes 4-byte colorspace header
            raw.size == pixelBytes + 12 -> 12 // Legacy 12-byte header
            else -> return null
        }
        return runCatching {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val pixelBuffer = ByteBuffer.wrap(raw, headerOffset, pixelBytes)
            bitmap.copyPixelsFromBuffer(pixelBuffer)
            bitmap
        }.getOrNull()
    }

    private fun computeStreamSize(w: Int, h: Int, preset: ResolutionPreset): Pair<Int, Int> {
        val maxEdge = preset.maxLongEdge
        if (maxEdge <= 0 || maxOf(w, h) <= maxEdge) {
            return (w and 1.inv()) to (h and 1.inv())
        }
        val scale = maxEdge.toFloat() / maxOf(w, h).toFloat()
        val sw = ((w * scale).toInt() and 15.inv()).coerceAtLeast(320)
        val sh = ((h * scale).toInt() and 15.inv()).coerceAtLeast(320)
        return sw to sh
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        val stream = activeVideoStream
        activeVideoStream = null
        if (stream != null) {
            scope.launch(Dispatchers.IO) { runCatching { stream.close() } }
        }
        decoder?.release()
        decoder = null
    }
}
