package com.example

import com.example.adb.AdbPacket
import com.example.adb.AdbProtocol
import com.example.mirror.buildInputTextCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AdbProtocolTest {

    @Test
    fun headerRoundTripPreservesFields() {
        val payload = "shell:ls\u0000".toByteArray()
        val packet = AdbPacket(AdbProtocol.A_OPEN, arg0 = 7, arg1 = 0, payload = payload)

        val parsed = AdbPacket.parseHeader(packet.toHeaderBytes())

        assertEquals(AdbProtocol.A_OPEN, parsed.command)
        assertEquals(7, parsed.arg0)
        assertEquals(0, parsed.arg1)
        assertEquals(payload.size, parsed.dataLength)
        assertEquals(AdbProtocol.computeChecksum(payload), parsed.dataCheck)
    }

    @Test
    fun checksumIsUnsignedByteSum() {
        assertEquals(0xFF + 0x01 + 0x80, AdbProtocol.computeChecksum(byteArrayOf(-1, 1, -128)))
    }

    @Test
    fun corruptedMagicIsRejected() {
        val header = AdbPacket(AdbProtocol.A_OKAY, 1, 2).toHeaderBytes()
        header[20] = (header[20].toInt() xor 0x55).toByte()
        assertThrows(IllegalStateException::class.java) { AdbPacket.parseHeader(header) }
    }

    @Test
    fun commandNamesAreReadable() {
        assertEquals("CNXN", AdbProtocol.commandName(AdbProtocol.A_CNXN))
        assertEquals("WRTE", AdbProtocol.commandName(AdbProtocol.A_WRTE))
    }

    @Test
    fun inputTextEncodesSpacesAndQuotesSafely() {
        assertEquals("input text 'hello%sworld'", buildInputTextCommand("hello world"))
        assertEquals("input text '1234'", buildInputTextCommand("1234"))
        // A quote must never terminate the shell string early.
        assertEquals("input text 'it'\\''s'", buildInputTextCommand("it's"))
        // Shell metacharacters stay inert inside single quotes.
        assertEquals("input text '\$(reboot);&|'", buildInputTextCommand("\$(reboot);&|"))
    }
}
