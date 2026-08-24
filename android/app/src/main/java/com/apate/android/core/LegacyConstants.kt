package com.apate.android.core

import java.security.MessageDigest

object LegacyConstants {
    const val MAX_MASK_LENGTH_EXCLUSIVE = 306_783_378
    const val TRAILER_LENGTH = 4
    const val BLOCK_SIZE_BYTES = 1_048_576

    val JPG_HEADER = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte())
    val MOV_HEADER = byteArrayOf(0x6d, 0x6f, 0x6f, 0x76)
    val MP4_HEADER = byteArrayOf(
        0x00, 0x00, 0x00, 0x20, 0x66, 0x74, 0x79, 0x70,
        0x69, 0x73, 0x6f, 0x6d, 0x00, 0x00, 0x02, 0x00,
        0x69, 0x73, 0x6f, 0x6d, 0x69, 0x73, 0x6f, 0x32,
        0x61, 0x76, 0x63, 0x31, 0x6d, 0x70, 0x34, 0x31,
    )
    val EXE_HEADER = hexBytes(
        "4d5a90000300000004000000ffff0000b8000000000000004000000000000000" +
            "0000000000000000000000000000000000000000000000000000000080000000" +
            "0e1fba0e00b409cd21b8014ccd21546869732070726f6772616d2063616e6e6f" +
            "742062652072756e20696e20444f53206d6f64652e0d0d0a2400000000000000",
    )

    data class BuiltInMaskDefinition(
        val kind: BuiltInMask,
        val length: Int,
        val fixedBytes: ByteArray?,
        val sha256: String,
        val defaultExtension: String,
    )

    private val definitions = listOf(
        BuiltInMaskDefinition(
            BuiltInMask.ONE_KEY,
            1_175_741,
            null,
            "2a21ca2dab1caaa34238accc403774224feec4e0b688b35db797e382c591f6d3",
            ".mp4",
        ),
        BuiltInMaskDefinition(
            BuiltInMask.JPG,
            JPG_HEADER.size,
            JPG_HEADER,
            "f57139da457f21f5b0048400ddfb9e5b051fd393b43f6e371ad5a0e9987bf80e",
            ".jpg",
        ),
        BuiltInMaskDefinition(
            BuiltInMask.MOV,
            MOV_HEADER.size,
            MOV_HEADER,
            "b57891c72c8d6a2fc1e176a1732e1b477d937d63d30255fc7fbfec73e99a08d8",
            ".mov",
        ),
        BuiltInMaskDefinition(
            BuiltInMask.MP4,
            MP4_HEADER.size,
            MP4_HEADER,
            "b1c35f1e6d75af66f96c70ff2572346caa6812dee411ad1134cffb50e33fba5c",
            ".mp4",
        ),
        BuiltInMaskDefinition(
            BuiltInMask.EXE,
            EXE_HEADER.size,
            EXE_HEADER,
            "bfdf5e72651b4ec588bd5fc6a9f17e9e0972248146bbacc10478f48d72f29b81",
            ".exe",
        ),
    )

    fun builtInMasks(): List<BuiltInMaskDefinition> = definitions

    fun definition(kind: BuiltInMask): BuiltInMaskDefinition =
        definitions.first { it.kind == kind }

    fun encodeMaskLengthLe(maskLength: Int): ByteArray = byteArrayOf(
        (maskLength and 0xff).toByte(),
        ((maskLength ushr 8) and 0xff).toByte(),
        ((maskLength ushr 16) and 0xff).toByte(),
        ((maskLength ushr 24) and 0xff).toByte(),
    )

    fun decodeMaskLengthLe(bytes: ByteArray, offset: Int = 0): Int {
        if (offset < 0 || bytes.size - offset < TRAILER_LENGTH) {
            throw InvalidLegacyFormat("Legacy V1 trailer is shorter than four bytes")
        }
        return (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
    }

    fun sha256Of(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun hex(digest: ByteArray): String = digest.joinToString(separator = "") { byte ->
        "%02x".format(byte.toInt() and 0xff)
    }

    private fun hexBytes(value: String): ByteArray {
        require(value.length % 2 == 0)
        return ByteArray(value.length / 2) { index ->
            value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }
}
