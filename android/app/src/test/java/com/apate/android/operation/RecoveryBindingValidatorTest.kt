package com.apate.android.operation

import com.apate.android.core.ByteArrayRandomAccessHandle
import com.apate.android.core.LegacyApateCodec
import com.apate.android.core.LegacyConstants
import com.apate.android.core.LegacyInspection
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RecoveryBindingValidatorTest {
    private val codec = LegacyApateCodec()
    private val validator = RecoveryBindingValidator(codec)

    @Test
    fun `disguise recovery durable accepts canonical original head and reversed tail`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.RECOVERY_DURABLE)
        restoreHead(fixture)

        validator.validate(fixture.record, fixture.file)
    }

    @Test
    fun `disguise header writing accepts a complete recovery tail after mask header overwrite`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.HEADER_WRITING)

        validator.validate(fixture.record, fixture.file)
    }

    @Test
    fun `disguise recovery rejects a modified tail without changing the file`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.RECOVERY_DURABLE)
        restoreHead(fixture)
        mutate(fixture.file, fixture.inspection.tailStart)
        val before = fixture.file.content()

        assertMismatch { validator.validate(fixture.record, fixture.file) }

        assertArrayEquals(before, fixture.file.content())
    }

    @Test
    fun `disguise recovery durable rejects a modified original head`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.RECOVERY_DURABLE)
        restoreHead(fixture)
        mutate(fixture.file, 0)

        assertMismatch { validator.validate(fixture.record, fixture.file) }
    }

    @Test
    fun `recovery writing at L rebind requires its original current head`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.RECOVERY_WRITING)
        restoreHead(fixture)

        validator.validate(fixture.record, fixture.file)
    }

    @Test
    fun `recovery writing at L rejects a modified current head`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.RECOVERY_WRITING)
        restoreHead(fixture)
        mutate(fixture.file, 0)
        val before = fixture.file.content()

        assertMismatch { validator.validate(fixture.record, fixture.file) }

        assertArrayEquals(before, fixture.file.content())
    }

    @Test
    fun `recovery writing partial tail rebind accepts its original current head`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.RECOVERY_WRITING)
        restoreHead(fixture)
        fixture.file.truncate(fixture.record.tailStart + 1)

        validator.validate(fixture.record, fixture.file)
    }

    @Test
    fun `recovery writing partial tail rejects a modified current head`() {
        val fixture = fixture(OperationKind.DISGUISE, JournalPhase.RECOVERY_WRITING)
        restoreHead(fixture)
        fixture.file.truncate(fixture.record.tailStart + 1)
        mutate(fixture.file, 0)
        val before = fixture.file.content()

        assertMismatch { validator.validate(fixture.record, fixture.file) }

        assertArrayEquals(before, fixture.file.content())
    }

    @Test
    fun `reveal header restored durable at L rebind validates canonical tail and restored head`() {
        val fixture = fixture(OperationKind.REVEAL, JournalPhase.HEADER_RESTORED_DURABLE)
        restoreHead(fixture)

        validator.validate(fixture.record, fixture.file)
    }

    @Test
    fun `reveal truncating at L rebind validates canonical tail and restored head`() {
        val fixture = fixture(OperationKind.REVEAL, JournalPhase.TRUNCATING)
        restoreHead(fixture)

        validator.validate(fixture.record, fixture.file)
    }

    @Test
    fun `reveal truncating at N validates canonical restored head without inspecting trailer`() {
        val fixture = fixture(OperationKind.REVEAL, JournalPhase.TRUNCATING)
        val restoredOnly = ByteArrayRandomAccessHandle(fixture.original)

        // N=3 is shorter than a Legacy trailer, so success proves this branch did not inspect it.
        validator.validate(fixture.record, restoredOnly)
    }

    @Test
    fun `reveal L rebind rejects a modified restored head`() {
        val fixture = fixture(OperationKind.REVEAL, JournalPhase.HEADER_RESTORED_DURABLE)
        restoreHead(fixture)
        mutate(fixture.file, 0)

        assertMismatch { validator.validate(fixture.record, fixture.file) }
    }

    @Test
    fun `reveal L rebind rejects a modified recovery tail`() {
        val fixture = fixture(OperationKind.REVEAL, JournalPhase.TRUNCATING)
        restoreHead(fixture)
        mutate(fixture.file, fixture.inspection.tailStart)

        assertMismatch { validator.validate(fixture.record, fixture.file) }
    }

    @Test
    fun `reveal N rebind rejects a modified current head`() {
        val fixture = fixture(OperationKind.REVEAL, JournalPhase.TRUNCATING)
        val restoredOnly = ByteArrayRandomAccessHandle(fixture.original)
        mutate(restoredOnly, 0)

        assertMismatch { validator.validate(fixture.record, restoredOnly) }
    }

    private fun fixture(kind: OperationKind, phase: JournalPhase): Fixture {
        val original = byteArrayOf(1, 2, 3)
        val file = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(file, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val inspection = codec.inspect(file)
        val record = OperationJournal(
            operationId = "binding-test",
            kind = kind,
            phase = phase,
            uri = "content://test/source",
            originalLength = inspection.originalLength,
            disguisedLength = inspection.disguisedLength,
            maskLength = inspection.maskLength,
            savedHeadLength = inspection.savedHeadLength,
            tailStart = inspection.tailStart,
            originalDisplayName = "source.bin",
            targetDisplayName = null,
            maskKind = "JPG",
            customMaskUri = null,
            maskSha256 = codec.sha256Range(file, 0, inspection.maskLength.toLong()),
            savedHeadSha256 = codec.sha256RestoredHead(file, inspection),
            updatedAtEpochMillis = 1,
        )
        assertEquals(OPERATION_JOURNAL_SCHEMA_VERSION, record.schemaVersion)
        return Fixture(original, file, inspection, record)
    }

    private fun restoreHead(fixture: Fixture) {
        fixture.file.writeFullyAt(0, fixture.original, 0, fixture.inspection.savedHeadLength)
    }

    private fun mutate(file: ByteArrayRandomAccessHandle, offset: Long) {
        val original = file.content()[offset.toInt()]
        file.writeFullyAt(offset, byteArrayOf((original.toInt() xor 0x7f).toByte()), 0, 1)
    }

    private fun assertMismatch(action: () -> Unit) {
        assertThrows(RecoveryStateMismatch::class.java) { action() }
    }

    private data class Fixture(
        val original: ByteArray,
        val file: ByteArrayRandomAccessHandle,
        val inspection: LegacyInspection,
        val record: OperationJournal,
    )
}
