package com.example.adb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

data class UsbAdbEndpointMatch(
    val usbInterface: UsbInterface,
    val bulkIn: UsbEndpoint,
    val bulkOut: UsbEndpoint
)

/**
 * Low-level Android USB Host API bulk transport for ADB packets.
 * Discovers the vendor-specific ADB interface (0xFF / 0x42 / 0x01) and handles
 * packetized bulk transfers including USB Zero-Length Packet (ZLP) termination.
 */
class UsbAdbTransport(
    private val usbDevice: UsbDevice,
    private val connection: UsbDeviceConnection,
    private val adbInterface: UsbInterface,
    private val bulkIn: UsbEndpoint,
    private val bulkOut: UsbEndpoint
) {
    private val writeMutex = Mutex()

    @Volatile
    private var closed = false

    val deviceName: String get() = usbDevice.productName ?: usbDevice.deviceName
    val vendorId: Int get() = usbDevice.vendorId
    val productId: Int get() = usbDevice.productId

    suspend fun writePacket(packet: AdbPacket, timeoutMs: Int = 4_000) {
        if (closed) throw IOException("USB transport is closed")
        writeMutex.withLock {
            if (closed) throw IOException("USB transport is closed")
            val header = packet.toHeaderBytes()
            bulkWriteExact(header, timeoutMs)
            if (packet.payload.isNotEmpty()) {
                bulkWriteExact(packet.payload, timeoutMs)
                // USB bulk transfers whose length is an exact multiple of maxPacketSize
                // require a Zero-Length Packet (ZLP) so adbd terminates the URB cleanly.
                val maxPkt = bulkOut.maxPacketSize.coerceAtLeast(64)
                if (packet.payload.size % maxPkt == 0) {
                    connection.bulkTransfer(bulkOut, ByteArray(0), 0, timeoutMs)
                }
            }
        }
    }

    fun readPacket(timeoutMs: Int = 5_000): AdbPacket {
        if (closed) throw IOException("USB transport is closed")
        val headerBytes = bulkReadExact(AdbProtocol.HEADER_LENGTH, timeoutMs)
        val header = AdbPacket.parseHeader(headerBytes)
        val payload = if (header.dataLength > 0) {
            bulkReadExact(header.dataLength, timeoutMs)
        } else {
            ByteArray(0)
        }
        return AdbPacket(
            command = header.command,
            arg0 = header.arg0,
            arg1 = header.arg1,
            payload = payload
        )
    }

    private fun bulkWriteExact(data: ByteArray, timeoutMs: Int) {
        var offset = 0
        while (offset < data.size) {
            val chunkSize = minOf(data.size - offset, 16 * 1024)
            val transferred = connection.bulkTransfer(
                bulkOut,
                data,
                offset,
                chunkSize,
                timeoutMs
            )
            if (transferred < 0) {
                throw IOException("USB bulk OUT transfer failed (rc=$transferred)")
            }
            offset += transferred
        }
    }

    private fun bulkReadExact(length: Int, timeoutMs: Int): ByteArray {
        val result = ByteArray(length)
        var offset = 0
        while (offset < length) {
            if (closed) throw IOException("USB transport closed during read")
            val chunkSize = minOf(length - offset, 16 * 1024)
            val read = connection.bulkTransfer(
                bulkIn,
                result,
                offset,
                chunkSize,
                timeoutMs
            )
            if (read < 0) {
                throw IOException("USB bulk IN timeout or disconnect (rc=$read)")
            }
            if (read == 0) {
                continue
            }
            offset += read
        }
        return result
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { connection.releaseInterface(adbInterface) }
        runCatching { connection.close() }
    }

    companion object {
        fun findAdbInterface(device: UsbDevice): UsbAdbEndpointMatch? {
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass == AdbProtocol.USB_CLASS_VENDOR_SPEC &&
                    iface.interfaceSubclass == AdbProtocol.USB_SUBCLASS_ADB &&
                    iface.interfaceProtocol == AdbProtocol.USB_PROTOCOL_ADB
                ) {
                    var inEp: UsbEndpoint? = null
                    var outEp: UsbEndpoint? = null
                    for (e in 0 until iface.endpointCount) {
                        val ep = iface.getEndpoint(e)
                        if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                            if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep
                            else if (ep.direction == UsbConstants.USB_DIR_OUT) outEp = ep
                        }
                    }
                    if (inEp != null && outEp != null) {
                        return UsbAdbEndpointMatch(iface, inEp, outEp)
                    }
                }
            }
            return null
        }

        fun open(usbManager: UsbManager, device: UsbDevice): UsbAdbTransport {
            val match = findAdbInterface(device)
                ?: throw IOException("No ADB interface (0xFF/0x42/0x01) exposed on ${device.deviceName}")
            val conn = usbManager.openDevice(device)
                ?: throw IOException("Unable to open USB device. Ensure USB Host permission is granted.")
            val claimed = conn.claimInterface(match.usbInterface, true)
            if (!claimed) {
                conn.close()
                throw IOException("Failed to claim ADB USB interface (another app may hold it).")
            }
            return UsbAdbTransport(
                usbDevice = device,
                connection = conn,
                adbInterface = match.usbInterface,
                bulkIn = match.bulkIn,
                bulkOut = match.bulkOut
            )
        }
    }
}
