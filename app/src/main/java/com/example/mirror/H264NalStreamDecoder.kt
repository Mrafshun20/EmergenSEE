package com.example.mirror

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

data class DecoderStats(
    val fps: Int = 0,
    val bitrateKbps: Int = 0,
    val decodedFrames: Long = 0L,
    val codecActive: Boolean = false
)

/**
 * Hardware-accelerated H.264 Annex-B NAL unit stream decoder backed by Android MediaCodec.
 * Parses arbitrary ADB WRTE chunks into NAL units, captures SPS/PPS to configure the hardware
 * decoder directly onto a SurfaceView Surface for zero-copy, ultra-low-latency rendering.
 */
class H264NalStreamDecoder(
    private val videoWidth: Int,
    private val videoHeight: Int,
    private val onStatsUpdate: (DecoderStats) -> Unit,
    private val onError: (String) -> Unit
) {
    private var codec: MediaCodec? = null
    private var outputSurface: Surface? = null
    private val started = AtomicBoolean(false)

    private var spsNal: ByteArray? = null
    private var ppsNal: ByteArray? = null

    private val streamBuffer = ByteArrayOutputStream(256 * 1024)
    private var bytesInWindow = 0L
    private var framesInWindow = 0
    private var totalFrames = 0L
    private var windowStartMs = System.currentTimeMillis()

    /**
     * Binds (or unbinds) the render target. A codec is bound to one Surface for life, so a new or
     * destroyed Surface tears the codec down while keeping SPS/PPS - screenrecord only emits them
     * once per stream - so decoding resumes as soon as a fresh Surface arrives.
     * @return true if a running codec was torn down (the caller should restart the stream for a clean keyframe).
     */
    @Synchronized
    fun attachSurface(surface: Surface?): Boolean {
        if (surface === outputSurface && (surface == null || started.get())) return false
        outputSurface = surface
        val tornDown = started.get()
        if (tornDown) teardownCodec()
        if (surface != null && surface.isValid) {
            val sps = spsNal
            val pps = ppsNal
            if (sps != null && pps != null && !started.get()) initializeCodec(surface, sps, pps)
        }
        return tornDown
    }

    @Synchronized
    fun feedBytes(chunk: ByteArray) {
        if (chunk.isEmpty()) return
        bytesInWindow += chunk.size
        streamBuffer.write(chunk)
        extractAndDecodeNalUnits()
    }

    private fun extractAndDecodeNalUnits() {
        val data = streamBuffer.toByteArray()
        if (data.size < 8) return

        val startOffsets = ArrayList<Int>()
        var i = 0
        while (i <= data.size - 4) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) {
                if (data[i + 2].toInt() == 0 && data[i + 3].toInt() == 1) {
                    startOffsets.add(i)
                    i += 4
                    continue
                } else if (data[i + 2].toInt() == 1) {
                    startOffsets.add(i)
                    i += 3
                    continue
                }
            }
            i++
        }

        if (startOffsets.size < 2) {
            // Prevent unbounded growth if garbage bytes precede the first start code
            if (data.size > 1024 * 1024) {
                streamBuffer.reset()
            }
            return
        }

        // Decode every complete NAL unit up to the last start code
        for (idx in 0 until startOffsets.size - 1) {
            val nalStart = startOffsets[idx]
            val nalEnd = startOffsets[idx + 1]
            if (nalEnd > nalStart + 4) {
                val nal = data.copyOfRange(nalStart, nalEnd)
                handleNalUnit(nal)
            }
        }

        // Retain the trailing partial NAL unit for the next ADB chunk
        val tailStart = startOffsets.last()
        streamBuffer.reset()
        streamBuffer.write(data, tailStart, data.size - tailStart)
    }

    private fun handleNalUnit(nal: ByteArray) {
        val headerOffset = if (nal.size > 4 && nal[2].toInt() == 0 && nal[3].toInt() == 1) 4 else 3
        if (nal.size <= headerOffset) return
        val nalType = nal[headerOffset].toInt() and 0x1F

        when (nalType) {
            7 -> { // SPS
                spsNal = nal
                tryInitCodec()
            }
            8 -> { // PPS
                ppsNal = nal
                tryInitCodec()
            }
            else -> {
                if (started.get()) {
                    queueNalToCodec(nal, flags = 0)
                }
            }
        }
    }

    private fun tryInitCodec() {
        val surface = outputSurface ?: return
        val sps = spsNal ?: return
        val pps = ppsNal ?: return
        if (!surface.isValid || started.get()) return
        initializeCodec(surface, sps, pps)
    }

    private fun initializeCodec(surface: Surface, sps: ByteArray, pps: ByteArray) {
        try {
            val format = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC,
                videoWidth.coerceAtLeast(320),
                videoHeight.coerceAtLeast(320)
            )
            format.setByteBuffer("csd-0", ByteBuffer.wrap(sps))
            format.setByteBuffer("csd-1", ByteBuffer.wrap(pps))
            format.setInteger(MediaFormat.KEY_PRIORITY, 0) // Realtime priority
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }

            val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            decoder.configure(format, surface, null, 0)
            decoder.start()
            codec = decoder
            started.set(true)
            windowStartMs = System.currentTimeMillis()
            onStatsUpdate(DecoderStats(fps = 0, bitrateKbps = 0, decodedFrames = totalFrames, codecActive = true))
        } catch (e: Exception) {
            onError("MediaCodec init failed: ${e.message}")
            release()
        }
    }

    private fun queueNalToCodec(nal: ByteArray, flags: Int) {
        val decoder = codec ?: return
        try {
            val inIdx = decoder.dequeueInputBuffer(10_000)
            if (inIdx >= 0) {
                val inputBuf = decoder.getInputBuffer(inIdx)
                inputBuf?.clear()
                inputBuf?.put(nal)
                decoder.queueInputBuffer(
                    inIdx,
                    0,
                    nal.size,
                    System.nanoTime() / 1_000L,
                    flags
                )
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var outIdx = decoder.dequeueOutputBuffer(bufferInfo, 0)
            while (outIdx >= 0) {
                decoder.releaseOutputBuffer(outIdx, true)
                framesInWindow++
                totalFrames++
                outIdx = decoder.dequeueOutputBuffer(bufferInfo, 0)
            }

            val now = System.currentTimeMillis()
            val elapsed = now - windowStartMs
            if (elapsed >= 1_000) {
                val fps = ((framesInWindow * 1_000L) / elapsed).toInt()
                val kbps = ((bytesInWindow * 8L) / elapsed).toInt()
                framesInWindow = 0
                bytesInWindow = 0L
                windowStartMs = now
                onStatsUpdate(
                    DecoderStats(
                        fps = fps,
                        bitrateKbps = kbps,
                        decodedFrames = totalFrames,
                        codecActive = true
                    )
                )
            }
        } catch (e: Exception) {
            onError("Decode error: ${e.message}")
        }
    }

    private fun teardownCodec() {
        started.set(false)
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
    }

    @Synchronized
    fun release() {
        teardownCodec()
        streamBuffer.reset()
        spsNal = null
        ppsNal = null
    }
}
