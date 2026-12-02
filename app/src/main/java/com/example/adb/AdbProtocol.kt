package com.example.adb

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ADB wire protocol constants and packet framing (AOSP system/core/adb/protocol.txt).
 */
object AdbProtocol {
    const val HEADER_LENGTH = 24
    const val CONNECT_VERSION = 0x01000001
    const val CONNECT_MAXDATA = 256 * 1024

    // Commands (little-endian 4-byte ASCII tags)
    const val A_SYNC = 0x434E5953 // "SYNC"
    const val A_CNXN = 0x4E584E43 // "CNXN"
    const val A_AUTH = 0x48545541 // "AUTH"
    const val A_OPEN = 0x4E45504F // "OPEN"
    const val A_OKAY = 0x59414B4F // "OKAY"
    const val A_CLSE = 0x45534C43 // "CLSE"
    const val A_WRTE = 0x45545257 // "WRTE"

    // AUTH arg0 subtypes
    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    // Official ADB USB Interface descriptor constants
    const val USB_CLASS_VENDOR_SPEC = 0xFF
    const val USB_SUBCLASS_ADB = 0x42
    const val USB_PROTOCOL_ADB = 0x01

    const val HOST_BANNER = "host::features=shell_v2,cmd,stat_v2\u0000"

    fun computeChecksum(payload: ByteArray): Int {
        var sum = 0
        for (b in payload) {
            sum += (b.toInt() and 0xFF)
        }
        return sum
    }

    fun commandName(command: Int): String = when (command) {
        A_SYNC -> "SYNC"
        A_CNXN -> "CNXN"
        A_AUTH -> "AUTH"
        A_OPEN -> "OPEN"
        A_OKAY -> "OKAY"
        A_CLSE -> "CLSE"
        A_WRTE -> "WRTE"
        else -> "0x${command.toUInt().toString(16)}"
    }
}

data class AdbPacket(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val payload: ByteArray = ByteArray(0)
) {
    fun toHeaderBytes(): ByteArray {
        val buf = ByteBuffer.allocate(AdbProtocol.HEADER_LENGTH).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(command)
        buf.putInt(arg0)
        buf.putInt(arg1)
        buf.putInt(payload.size)
        buf.putInt(AdbProtocol.computeChecksum(payload))
        buf.putInt(command xor -1)
        return buf.array()
    }

    companion object {
        fun parseHeader(headerBytes: ByteArray): ParsedHeader {
            require(headerBytes.size == AdbProtocol.HEADER_LENGTH) {
                "Invalid ADB header length: ${headerBytes.size}"
            }
            val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
            val command = buf.int
            val arg0 = buf.int
            val arg1 = buf.int
            val dataLength = buf.int
            val dataCheck = buf.int
            val magic = buf.int
            if (magic != (command xor -1)) {
                throw IllegalStateException("ADB packet magic mismatch for cmd=${AdbProtocol.commandName(command)}")
            }
            if (dataLength < 0 || dataLength > 1024 * 1024) {
                throw IllegalStateException("Invalid ADB payload size: $dataLength")
            }
            return ParsedHeader(command, arg0, arg1, dataLength, dataCheck, magic)
        }
    }
}

data class ParsedHeader(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val dataLength: Int,
    val dataCheck: Int,
    val magic: Int
)
