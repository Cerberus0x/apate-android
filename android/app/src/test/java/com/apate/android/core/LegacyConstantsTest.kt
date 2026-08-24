package com.apate.android.core

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyConstantsTest {
    @Test
    fun `fixed masks have Windows V1 lengths and hashes`() {
        assertEquals(4, LegacyConstants.JPG_HEADER.size)
        assertEquals("f57139da457f21f5b0048400ddfb9e5b051fd393b43f6e371ad5a0e9987bf80e", LegacyConstants.sha256Of(LegacyConstants.JPG_HEADER))
        assertEquals("b57891c72c8d6a2fc1e176a1732e1b477d937d63d30255fc7fbfec73e99a08d8", LegacyConstants.sha256Of(LegacyConstants.MOV_HEADER))
        assertEquals("b1c35f1e6d75af66f96c70ff2572346caa6812dee411ad1134cffb50e33fba5c", LegacyConstants.sha256Of(LegacyConstants.MP4_HEADER))
        assertEquals(128, LegacyConstants.EXE_HEADER.size)
        assertEquals("bfdf5e72651b4ec588bd5fc6a9f17e9e0972248146bbacc10478f48d72f29b81", LegacyConstants.sha256Of(LegacyConstants.EXE_HEADER))
    }

    @Test
    fun `one key asset retains audited hash`() {
        val asset = File("src/main/assets/masks/apate_v1_4_2_one_key.mp4")
        assertEquals(1_175_741L, asset.length())
        assertEquals("2a21ca2dab1caaa34238accc403774224feec4e0b688b35db797e382c591f6d3", sha256(asset))
    }

    @Test
    fun `mask length uses explicit little endian bytes`() {
        assertArrayEquals(byteArrayOf(0x04, 0x00, 0x00, 0x00), LegacyConstants.encodeMaskLengthLe(4))
        assertArrayEquals(byteArrayOf(0xbd.toByte(), 0xf0.toByte(), 0x11, 0x00), LegacyConstants.encodeMaskLengthLe(1_175_741))
        assertEquals(4, LegacyConstants.decodeMaskLengthLe(byteArrayOf(0x04, 0x00, 0x00, 0x00)))
        assertEquals(1_175_741, LegacyConstants.decodeMaskLengthLe(byteArrayOf(0xbd.toByte(), 0xf0.toByte(), 0x11, 0x00)))
    }
}
