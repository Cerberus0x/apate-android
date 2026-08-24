package com.apate.android.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.MessageDigest

class LegacyApateCodecTest {
    private val codec = LegacyApateCodec()

    @Test
    fun `manual Windows vector for N greater than M is exact`() {
        val source = ByteArrayRandomAccessHandle(byteArrayOf(1, 2, 3, 4, 5))
        val mask = ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER)

        codec.disguiseInPlace(source, mask, checkpoint = {})

        assertArrayEquals(
            byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte(), 5, 4, 3, 2, 1, 4, 0, 0, 0),
            source.content(),
        )
        codec.revealInPlace(source, codec.inspect(source), checkpoint = {})
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), source.content())
    }

    @Test
    fun `manual Windows vector for N less than M is exact`() {
        val source = ByteArrayRandomAccessHandle(byteArrayOf(1, 2, 3))
        val mask = ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER)

        codec.disguiseInPlace(source, mask, checkpoint = {})

        assertArrayEquals(
            byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte(), 3, 2, 1, 4, 0, 0, 0),
            source.content(),
        )
    }

    @Test
    fun `empty source and each fixed mask round trip`() {
        LegacyConstants.builtInMasks().forEach { definition ->
            val mask = when (definition.kind) {
                BuiltInMask.ONE_KEY -> ByteArray(definition.length) { index -> (index % 251).toByte() }
                else -> definition.fixedBytes!!.copyOf()
            }
            val file = ByteArrayRandomAccessHandle(ByteArray(0))
            codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(mask), checkpoint = {})
            assertEquals(mask.size + 4L, file.size)
            codec.revealInPlace(file, codec.inspect(file), checkpoint = {})
            assertArrayEquals(ByteArray(0), file.content())
        }
    }

    @Test
    fun `custom masks cover N relations and save as`() {
        listOf(36 to 37, 37 to 37, 38 to 37).forEach { (sourceLength, maskLength) ->
            val sourceBytes = deterministic(sourceLength)
            val maskBytes = deterministic(maskLength, seed = 17)
            val output = ByteArraySequentialOutput()
            codec.disguiseTo(
                ByteArrayRandomAccessHandle(sourceBytes),
                ByteArrayRandomAccessHandle(maskBytes),
                output,
            )
            val disguised = ByteArrayRandomAccessHandle(output.content())
            val inspection = codec.inspect(disguised)
            assertEquals(sourceLength.toLong(), inspection.originalLength)
            assertEquals(maskLength, inspection.maskLength)
            val restored = ByteArraySequentialOutput()
            codec.revealTo(disguised, inspection, restored)
            assertArrayEquals(sourceBytes, restored.content())
        }
    }

    @Test
    fun `one key asset round trips and is recognized`() {
        val asset = java.io.File("src/main/assets/masks/apate_v1_4_2_one_key.mp4")
        val mask = asset.readBytes()
        val source = ByteArrayRandomAccessHandle(deterministic(4096))
        codec.disguiseInPlace(source, ByteArrayRandomAccessHandle(mask), checkpoint = {})
        val inspection = codec.inspect(source)
        assertEquals(BuiltInMask.ONE_KEY, inspection.recognizedMask)
        codec.revealInPlace(source, inspection, checkpoint = {})
        assertArrayEquals(deterministic(4096), source.content())
    }

    @Test
    fun `nested disguise is revealed one layer at a time`() {
        val original = deterministic(257)
        val file = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val once = file.content()
        codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.EXE_HEADER), checkpoint = {})
        codec.revealInPlace(file, codec.inspect(file), checkpoint = {})
        assertArrayEquals(once, file.content())
        codec.revealInPlace(file, codec.inspect(file), checkpoint = {})
        assertArrayEquals(original, file.content())
    }

    @Test
    fun `block boundary head round trips without full H allocation`() {
        val length = LegacyConstants.BLOCK_SIZE_BYTES + 1
        val original = deterministic(length)
        val mask = deterministic(length, seed = 91)
        val file = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(mask), checkpoint = {})
        codec.revealInPlace(file, codec.inspect(file), checkpoint = {})
        assertArrayEquals(original, file.content())
    }

    @Test
    fun `structure only inspection never claims a custom mask is confirmed`() {
        val source = ByteArrayRandomAccessHandle(deterministic(100))
        codec.disguiseInPlace(source, ByteArrayRandomAccessHandle(deterministic(37, 44)), checkpoint = {})
        val inspection = codec.inspect(source)
        assertEquals(LegacyConfidence.STRUCTURE_ONLY, inspection.confidence)
        assertNull(inspection.recognizedMask)
    }

    @Test
    fun `invalid trailer and mask bounds are rejected`() {
        assertThrows(InvalidLegacyFormat::class.java) {
            codec.inspect(ByteArrayRandomAccessHandle(byteArrayOf(0, 0, 0, 0)))
        }
        assertThrows(InvalidLegacyFormat::class.java) {
            codec.inspect(ByteArrayRandomAccessHandle(byteArrayOf(0, 0, 0, 0, 0xff.toByte())))
        }
        assertThrows(InvalidMaskLength::class.java) {
            codec.disguiseTo(ByteArrayRandomAccessHandle(byteArrayOf(1)), ByteArrayRandomAccessHandle(ByteArray(0)), ByteArraySequentialOutput())
        }
    }

    @Test
    fun `recovery tail write failure leaves original head intact`() {
        val original = deterministic(10)
        val file = FaultInjectingHandle(original, failOnWrite = 1)
        assertThrows(WriteFailure::class.java) {
            codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        }
        assertArrayEquals(original, file.content())
    }

    @Test
    fun `header write failure can be recovered from saved tail`() {
        val original = deterministic(10)
        val file = FaultInjectingHandle(original, failOnWrite = 3)
        assertThrows(WriteFailure::class.java) {
            codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        }
        file.disableFailures()
        codec.revealInPlace(file, codec.inspect(file), checkpoint = {})
        assertArrayEquals(original, file.content())
    }

    @Test
    fun `restore header failure can be retried while recovery tail remains`() {
        val original = deterministic(10)
        val file = FaultInjectingHandle(original)
        codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val failing = FaultInjectingHandle(file.content(), failOnWrite = 1)
        assertThrows(WriteFailure::class.java) {
            codec.revealInPlace(failing, codec.inspect(failing), checkpoint = {})
        }
        failing.disableFailures()
        codec.revealInPlace(failing, codec.inspect(failing), checkpoint = {})
        assertArrayEquals(original, failing.content())
    }

    @Test
    fun `truncate failure keeps restored file retryable`() {
        val original = deterministic(10)
        val file = FaultInjectingHandle(original)
        codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val failing = FaultInjectingHandle(file.content(), failOnTruncate = true)
        assertThrows(TruncateFailure::class.java) {
            codec.revealInPlace(failing, codec.inspect(failing), checkpoint = {})
        }
        failing.disableFailures()
        codec.revealInPlace(failing, codec.inspect(failing), checkpoint = {})
        assertArrayEquals(original, failing.content())
    }

    @Test
    fun `recovery verifies restored head before legacy tail truncation`() {
        val original = deterministic(3)
        val disguised = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(disguised, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val inspection = codec.inspect(disguised)

        disguised.writeFullyAt(0, original, 0, original.size)
        codec.verifyRestoredHeadForRecovery(disguised, inspection, disguised)

        assertEquals(inspection.disguisedLength, disguised.size)
    }

    @Test
    fun `canonical restored head hash uses the empty sha for H zero`() {
        val disguised = ByteArrayRandomAccessHandle(ByteArray(0))
        codec.disguiseInPlace(disguised, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val inspection = codec.inspect(disguised)

        assertEquals(0, inspection.savedHeadLength)
        assertEquals(sha256(ByteArray(0)), codec.sha256RestoredHead(disguised, inspection))
    }

    @Test
    fun `canonical restored head hash matches original head below one MiB`() {
        val original = deterministic(3)
        val disguised = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(disguised, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val inspection = codec.inspect(disguised)

        assertEquals(sha256(original), codec.sha256RestoredHead(disguised, inspection))
    }

    @Test
    fun `canonical restored head hash crosses the one MiB block boundary`() {
        val headLength = LegacyConstants.BLOCK_SIZE_BYTES + 1
        val original = deterministic(headLength)
        val disguised = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(
            disguised,
            ByteArrayRandomAccessHandle(deterministic(headLength, seed = 91)),
            checkpoint = {},
        )
        val inspection = codec.inspect(disguised)

        assertEquals(headLength, inspection.savedHeadLength)
        assertEquals(sha256(original), codec.sha256RestoredHead(disguised, inspection))
    }

    @Test
    fun `canonical restored head hash rejects a modified recovery tail`() {
        val original = deterministic(5)
        val disguised = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(disguised, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val inspection = codec.inspect(disguised)
        val expected = codec.sha256RestoredHead(disguised, inspection)
        val modified = byteArrayOf((disguised.content()[inspection.tailStart.toInt()].toInt() xor 0x7f).toByte())

        disguised.writeFullyAt(inspection.tailStart, modified, 0, modified.size)

        assertNotEquals(expected, codec.sha256RestoredHead(disguised, inspection))
    }

    @Test
    fun `codec publishes durable checkpoints in the required order`() {
        val file = ByteArrayRandomAccessHandle(deterministic(10))
        val disguisePhases = mutableListOf<LegacyCheckpoint>()
        codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), disguisePhases::add)
        assertEquals(
            listOf(
                LegacyCheckpoint.RECOVERY_WRITING,
                LegacyCheckpoint.RECOVERY_DURABLE,
                LegacyCheckpoint.HEADER_WRITING,
                LegacyCheckpoint.CONTENT_COMMITTED,
            ),
            disguisePhases,
        )
        val revealPhases = mutableListOf<LegacyCheckpoint>()
        codec.revealInPlace(file, codec.inspect(file), revealPhases::add)
        assertEquals(
            listOf(
                LegacyCheckpoint.HEADER_RESTORE_WRITING,
                LegacyCheckpoint.HEADER_RESTORED_DURABLE,
                LegacyCheckpoint.TRUNCATING,
                LegacyCheckpoint.CONTENT_COMMITTED,
            ),
            revealPhases,
        )
    }

    private fun deterministic(size: Int, seed: Int = 0): ByteArray =
        ByteArray(size) { index -> ((index + seed) % 251).toByte() }

    private fun sha256(source: ByteArray): String =
        LegacyConstants.hex(MessageDigest.getInstance("SHA-256").digest(source))
}
