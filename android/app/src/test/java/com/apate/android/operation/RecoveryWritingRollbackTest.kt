package com.apate.android.operation

import com.apate.android.core.ByteArrayRandomAccessHandle
import com.apate.android.core.LegacyApateCodec
import com.apate.android.core.LegacyConstants
import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.RandomAccessReader
import com.apate.android.core.UnexpectedEof
import com.apate.android.core.WriteFailure
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RecoveryWritingRollbackTest {
    private val codec = LegacyApateCodec()

    @Test
    fun `recovery writing partial tail with intact current head truncates then syncs`() {
        val fixture = partialTailFixture()
        val journal = RecordingJournal()
        var validationCalls = 0

        rollback(fixture.record, fixture.handle, journal) { record, reader ->
            validationCalls++
            validateCurrentHead(record, reader)
        }

        assertEquals(1, validationCalls)
        assertEquals(listOf("truncate:${fixture.record.originalLength}", "sync"), fixture.handle.events)
        assertEquals(1, fixture.handle.truncateCalls)
        assertEquals(0, fixture.handle.writeCalls)
        assertEquals(1, fixture.handle.syncCalls)
        assertEquals(fixture.record.originalLength, fixture.handle.size)
        assertEquals(0, journal.updateCalls)
        assertEquals(1, journal.clearCalls)
    }

    @Test
    fun `recovery writing partial tail with altered current head does not mutate or clear journal`() {
        val fixture = partialTailFixture()
        fixture.handle.corruptForFixture(0)
        fixture.handle.resetCounters()
        val before = fixture.handle.content()
        val journal = RecordingJournal()

        assertThrows(RecoveryStateMismatch::class.java) {
            rollback(fixture.record, fixture.handle, journal, ::validateCurrentHead)
        }

        assertArrayEquals(before, fixture.handle.content())
        assertEquals(0, fixture.handle.truncateCalls)
        assertEquals(0, fixture.handle.writeCalls)
        assertEquals(0, fixture.handle.syncCalls)
        assertEquals(0, journal.updateCalls)
        assertEquals(0, journal.clearCalls)
    }

    private fun rollback(
        record: OperationJournal,
        handle: TrackingHandle,
        journal: RecordingJournal,
        validateCurrentHead: (OperationJournal, RandomAccessReader) -> Unit,
    ) {
        RecoveryWritingRollback.execute(record, handle, validateCurrentHead)
        journal.delete()
    }

    private fun partialTailFixture(): Fixture {
        val original = byteArrayOf(0x11, 0x23, 0x47)
        val disguised = ByteArrayRandomAccessHandle(original)
        codec.disguiseInPlace(disguised, ByteArrayRandomAccessHandle(LegacyConstants.JPG_HEADER), checkpoint = {})
        val inspection = codec.inspect(disguised)
        val partialLength = (inspection.tailStart + 1).toInt()
        val partial = disguised.content().copyOf(partialLength)
        original.copyInto(partial, 0, 0, inspection.savedHeadLength)
        val record = OperationJournal(
            operationId = "rollback-test",
            kind = OperationKind.DISGUISE,
            phase = JournalPhase.RECOVERY_WRITING,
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
            maskSha256 = codec.sha256Range(disguised, 0, inspection.maskLength.toLong()),
            savedHeadSha256 = codec.sha256RestoredHead(disguised, inspection),
            updatedAtEpochMillis = 1,
        )
        return Fixture(record, TrackingHandle(partial))
    }

    private fun validateCurrentHead(record: OperationJournal, reader: RandomAccessReader) {
        if (codec.sha256Range(reader, 0, record.savedHeadLength.toLong()) != record.savedHeadSha256) {
            throw RecoveryStateMismatch()
        }
    }

    private data class Fixture(
        val record: OperationJournal,
        val handle: TrackingHandle,
    )

    private class RecordingJournal : OperationJournalStore {
        var updateCalls = 0
        var clearCalls = 0

        override fun write(journal: OperationJournal) {
            updateCalls++
        }

        override fun read(): OperationJournal? = null

        override fun delete() {
            clearCalls++
        }
    }

    private class TrackingHandle(initial: ByteArray) : RandomAccessFileHandle {
        private var bytes = initial.copyOf()
        private var logicalSize = initial.size

        var writeCalls = 0
            private set
        var truncateCalls = 0
            private set
        var syncCalls = 0
            private set
        val events = mutableListOf<String>()

        override val size: Long
            get() = logicalSize.toLong()

        override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
            if (offset < 0 || targetOffset < 0 || length < 0 || targetOffset + length > target.size || offset > logicalSize - length) {
                throw UnexpectedEof(offset, length)
            }
            System.arraycopy(bytes, offset.toInt(), target, targetOffset, length)
        }

        override fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
            writeCalls++
            if (offset < 0 || sourceOffset < 0 || length < 0 || sourceOffset + length > source.size) {
                throw WriteFailure("Invalid test write")
            }
            val end = offset + length
            if (end > Int.MAX_VALUE) throw WriteFailure("Test handle exceeds Int range")
            if (end > bytes.size) bytes = bytes.copyOf(end.toInt())
            System.arraycopy(source, sourceOffset, bytes, offset.toInt(), length)
            if (end > logicalSize) logicalSize = end.toInt()
        }

        override fun truncate(newSize: Long) {
            truncateCalls++
            if (newSize < 0 || newSize > Int.MAX_VALUE) throw WriteFailure("Invalid test truncate")
            if (newSize.toInt() > bytes.size) bytes = bytes.copyOf(newSize.toInt())
            logicalSize = newSize.toInt()
            events += "truncate:$newSize"
        }

        override fun sync() {
            syncCalls++
            events += "sync"
        }

        override fun close() = Unit

        fun corruptForFixture(offset: Int) {
            bytes[offset] = (bytes[offset].toInt() xor 0x7f).toByte()
        }

        fun resetCounters() {
            writeCalls = 0
            truncateCalls = 0
            syncCalls = 0
            events.clear()
        }

        fun content(): ByteArray = bytes.copyOf(logicalSize)
    }
}
