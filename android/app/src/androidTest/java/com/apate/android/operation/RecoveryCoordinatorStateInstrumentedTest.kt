package com.apate.android.operation

import android.net.Uri
import com.apate.android.core.LegacyApateCodec
import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.RandomAccessReader
import com.apate.android.core.SequentialOutput
import com.apate.android.core.UnexpectedEof
import com.apate.android.core.WriteFailure
import com.apate.android.storage.AccessCapability
import com.apate.android.storage.DocumentGateway
import com.apate.android.storage.DocumentInfo
import com.apate.android.storage.MaskReference
import com.apate.android.storage.MaskSource
import com.apate.android.storage.OpenedMask
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex

/** Compiled this round; runs later only through the approved emulator-only path. */
class RecoveryCoordinatorStateInstrumentedTest {
    @Test
    fun summaryDeletesDoneJournalWithoutOpeningUserFile() {
        val fixture = fixture(JournalPhase.DONE)

        val summary = coordinator(fixture).summary()

        assertNull(summary)
        assertNull(fixture.journal.current)
        assertEquals(0, fixture.gateway.openReadWriteCalls)
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun summaryClearsVerifiedPostCommitRevealJournal() {
        listOf(JournalPhase.CONTENT_COMMITTED, JournalPhase.RENAME_PENDING).forEach { phase ->
            val fixture = fixture(phase)

            val summary = coordinator(fixture).summary()

            assertNull("phase=$phase", summary)
            assertNull("phase=$phase", fixture.journal.current)
            assertNoFileMutation(fixture.handle)
        }
    }

    @Test
    fun summaryKeepsPostCommitJournalWhenCommittedBytesDoNotMatch() {
        val fixture = fixture(JournalPhase.RENAME_PENDING)
        fixture.handle.writeFullyAt(0, byteArrayOf(0x7f), 0, 1)
        fixture.handle.resetMutationCounts()

        val summary = coordinator(fixture).summary()

        assertNotNull(summary)
        assertEquals(JournalPhase.RENAME_PENDING, fixture.journal.current?.phase)
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun renamePendingAcceptCurrentNameCompletesWithoutOpeningUserFile() = runBlocking {
        val fixture = fixture(JournalPhase.RENAME_PENDING)

        val result = coordinator(fixture).execute(RecoveryAction.ACCEPT_CURRENT_NAME)

        assertTrue(result is OperationResult.Success)
        assertNull(fixture.journal.current)
        assertEquals(0, fixture.gateway.openReadWriteCalls)
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun everyJournalPhaseExecutesItsSingleDeterministicRecoveryBranch() = runBlocking {
        JournalPhase.entries.forEach { phase ->
            val fixture = fixture(phase)
            val result = RecoveryCoordinator(
                gateway = fixture.gateway,
                maskRepository = NoMaskSource,
                journal = fixture.journal,
                operationMutex = Mutex(),
            ).execute(RecoveryAction.ROLLBACK)

            assertTrue("$phase: $result", result is OperationResult.Success)
            assertNull("$phase journal should be completed", fixture.journal.current)
            when (phase) {
                JournalPhase.PREPARED,
                JournalPhase.DONE -> assertEquals(0, fixture.gateway.openReadWriteCalls)
                else -> assertTrue("$phase must use its expected recovery path", fixture.gateway.openReadWriteCalls > 0)
            }
        }
    }

    @Test
    fun truncatingAtOriginalLengthDurablyCommitsBeforeRenameCompletion() = runBlocking {
        val fixture = fixture(JournalPhase.TRUNCATING)
        val result = RecoveryCoordinator(
            gateway = fixture.gateway,
            maskRepository = NoMaskSource,
            journal = fixture.journal,
            operationMutex = Mutex(),
        ).execute(RecoveryAction.RETRY)

        assertTrue(result is OperationResult.Success)
        val sync = fixture.events.indexOf("sync")
        assertTrue(sync >= 0)
        assertEquals(
            listOf("sync", "verify size", "journal CONTENT_COMMITTED", "open read-write"),
            fixture.events.subList(sync, sync + 4),
        )
    }

    @Test
    fun rebindHeaderRestoredDurableAtLUpdatesUriWithoutMutatingFile() {
        val fixture = rebindFixture(JournalPhase.HEADER_RESTORED_DURABLE)
        val reboundUri = Uri.parse("content://test/rebound-header-restored")
        fixture.handle.resetMutationCounts()
        val before = fixture.handle.snapshot()

        val result = coordinator(fixture).rebind(reboundUri)

        assertTrue(result is OperationResult.Success)
        assertEquals(reboundUri.toString(), fixture.journal.current?.uri)
        assertEquals(JournalPhase.HEADER_RESTORED_DURABLE, fixture.journal.current?.phase)
        assertArrayEquals(before, fixture.handle.snapshot())
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun rebindTruncatingAtLUpdatesUriWithoutMutatingFile() {
        val fixture = rebindFixture(JournalPhase.TRUNCATING)
        val reboundUri = Uri.parse("content://test/rebound-truncating")
        fixture.handle.resetMutationCounts()
        val before = fixture.handle.snapshot()

        val result = coordinator(fixture).rebind(reboundUri)

        assertTrue(result is OperationResult.Success)
        assertEquals(reboundUri.toString(), fixture.journal.current?.uri)
        assertEquals(JournalPhase.TRUNCATING, fixture.journal.current?.phase)
        assertArrayEquals(before, fixture.handle.snapshot())
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun rebindTruncatingAtNValidatesCanonicalHeadWithoutInspectingRemovedTrailer() {
        // N=3 is shorter than a Legacy trailer; a successful rebind cannot have called inspect.
        val fixture = rebindFixture(JournalPhase.TRUNCATING, atOriginalLength = true)
        val reboundUri = Uri.parse("content://test/rebound-truncated")
        fixture.handle.resetMutationCounts()
        val before = fixture.handle.snapshot()

        val result = coordinator(fixture).rebind(reboundUri)

        assertTrue(result is OperationResult.Success)
        assertEquals(reboundUri.toString(), fixture.journal.current?.uri)
        assertEquals(JournalPhase.TRUNCATING, fixture.journal.current?.phase)
        assertArrayEquals(before, fixture.handle.snapshot())
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun rebindAtLRejectsModifiedRestoredHeadWithoutUpdatingUri() {
        val fixture = rebindFixture(JournalPhase.HEADER_RESTORED_DURABLE, restoredHeadMatches = false)
        fixture.handle.resetMutationCounts()
        val before = fixture.handle.snapshot()

        val result = coordinator(fixture).rebind(Uri.parse("content://test/rebound-restored-head-mismatch"))

        assertRecoveryStateMismatch(result)
        assertEquals("content://test/recovery", fixture.journal.current?.uri)
        assertArrayEquals(before, fixture.handle.snapshot())
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun rebindAtLRejectsModifiedRecoveryTailWithoutUpdatingUri() {
        val fixture = rebindFixture(JournalPhase.TRUNCATING, tailMatches = false)
        fixture.handle.resetMutationCounts()
        val before = fixture.handle.snapshot()

        val result = coordinator(fixture).rebind(Uri.parse("content://test/rebound-tail-mismatch"))

        assertRecoveryStateMismatch(result)
        assertEquals("content://test/recovery", fixture.journal.current?.uri)
        assertArrayEquals(before, fixture.handle.snapshot())
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun rebindAtNRejectsModifiedCurrentHeadWithoutUpdatingUri() {
        val fixture = rebindFixture(
            phase = JournalPhase.TRUNCATING,
            atOriginalLength = true,
            restoredHeadMatches = false,
        )
        fixture.handle.resetMutationCounts()
        val before = fixture.handle.snapshot()

        val result = coordinator(fixture).rebind(Uri.parse("content://test/rebound-truncated-head-mismatch"))

        assertRecoveryStateMismatch(result)
        assertEquals("content://test/recovery", fixture.journal.current?.uri)
        assertArrayEquals(before, fixture.handle.snapshot())
        assertNoFileMutation(fixture.handle)
    }

    @Test
    fun disguiseRecoveryDurableRejectsModifiedTailBeforeAnyTruncate() = runBlocking {
        val fixture = fixture(JournalPhase.RECOVERY_DURABLE)
        val record = requireNotNull(fixture.journal.current)
        val originalTailByte = fixture.handle.snapshot()[record.tailStart.toInt()]
        fixture.handle.writeFullyAt(
            record.tailStart,
            byteArrayOf((originalTailByte.toInt() xor 0x7f).toByte()),
            0,
            1,
        )
        fixture.handle.resetMutationCounts()

        val result = coordinator(fixture).execute(RecoveryAction.ROLLBACK)

        assertRecoveryStateMismatch(result)
        assertEquals(0, fixture.handle.truncateCalls)
    }

    @Test
    fun disguiseHeaderWritingRecoversTheOriginalHeadFromItsCompleteTail() = runBlocking {
        val fixture = fixture(JournalPhase.HEADER_WRITING)

        val result = coordinator(fixture).execute(RecoveryAction.ROLLBACK)

        assertTrue(result is OperationResult.Success)
        assertArrayEquals(byteArrayOf(1, 2, 3), fixture.handle.snapshot())
    }

    private fun fixture(phase: JournalPhase): Fixture {
        val codec = LegacyApateCodec()
        val original = byteArrayOf(1, 2, 3)
        val disguised = byteArrayOf(
            0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte(),
            3, 2, 1,
            4, 0, 0, 0,
        )
        val inspected = codec.inspect(MemoryHandle(disguised.copyOf(), mutableListOf()))
        val kind = when (phase) {
            JournalPhase.PREPARED,
            JournalPhase.RECOVERY_WRITING,
            JournalPhase.RECOVERY_DURABLE,
            JournalPhase.HEADER_WRITING -> OperationKind.DISGUISE
            else -> OperationKind.REVEAL
        }
        val record = OperationJournal(
            operationId = "recovery-test",
            kind = kind,
            phase = phase,
            uri = "content://test/recovery",
            originalLength = inspected.originalLength,
            disguisedLength = inspected.disguisedLength,
            maskLength = inspected.maskLength,
            savedHeadLength = inspected.savedHeadLength,
            tailStart = inspected.tailStart,
            originalDisplayName = "source.apate",
            targetDisplayName = null,
            maskKind = "JPG",
            customMaskUri = null,
            maskSha256 = codec.sha256Range(MemoryHandle(disguised.copyOf(), mutableListOf()), 0, inspected.maskLength.toLong()),
            savedHeadSha256 = codec.sha256RestoredHead(
                MemoryHandle(disguised.copyOf(), mutableListOf()),
                inspected,
            ),
            updatedAtEpochMillis = 1,
        )
        val content = when (phase) {
            JournalPhase.PREPARED,
            JournalPhase.RECOVERY_WRITING -> original.copyOf()
            JournalPhase.RECOVERY_DURABLE -> disguised.copyOf().also {
                System.arraycopy(original, 0, it, 0, original.size)
            }
            JournalPhase.HEADER_WRITING,
            JournalPhase.HEADER_RESTORE_WRITING -> disguised.copyOf()
            JournalPhase.HEADER_RESTORED_DURABLE -> disguised.copyOf().also { System.arraycopy(original, 0, it, 0, original.size) }
            JournalPhase.TRUNCATING,
            JournalPhase.CONTENT_COMMITTED,
            JournalPhase.RENAME_PENDING -> original.copyOf()
            JournalPhase.DONE -> original.copyOf()
        }
        val events = mutableListOf<String>()
        val handle = MemoryHandle(content, events)
        val gateway = RecoveryGateway(handle, events)
        return Fixture(events, gateway, RecordingJournal(record, events), handle)
    }

    private fun rebindFixture(
        phase: JournalPhase,
        atOriginalLength: Boolean = false,
        restoredHeadMatches: Boolean = true,
        tailMatches: Boolean = true,
    ): Fixture {
        require(phase == JournalPhase.HEADER_RESTORED_DURABLE || phase == JournalPhase.TRUNCATING)
        val codec = LegacyApateCodec()
        val original = byteArrayOf(1, 2, 3)
        val disguised = byteArrayOf(
            0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte(),
            3, 2, 1,
            4, 0, 0, 0,
        )
        val inspection = codec.inspect(MemoryHandle(disguised.copyOf(), mutableListOf()))
        val record = OperationJournal(
            operationId = "rebind-test",
            kind = OperationKind.REVEAL,
            phase = phase,
            uri = "content://test/recovery",
            originalLength = inspection.originalLength,
            disguisedLength = inspection.disguisedLength,
            maskLength = inspection.maskLength,
            savedHeadLength = inspection.savedHeadLength,
            tailStart = inspection.tailStart,
            originalDisplayName = "source.apate",
            targetDisplayName = null,
            maskKind = "JPG",
            customMaskUri = null,
            maskSha256 = codec.sha256Range(MemoryHandle(disguised.copyOf(), mutableListOf()), 0, inspection.maskLength.toLong()),
            savedHeadSha256 = codec.sha256RestoredHead(MemoryHandle(disguised.copyOf(), mutableListOf()), inspection),
            updatedAtEpochMillis = 1,
        )
        val content = if (atOriginalLength) {
            original.copyOf()
        } else {
            disguised.copyOf().also { System.arraycopy(original, 0, it, 0, original.size) }
        }
        if (!restoredHeadMatches) content[0] = (content[0].toInt() xor 0x7f).toByte()
        if (!tailMatches) content[inspection.tailStart.toInt()] = (content[inspection.tailStart.toInt()].toInt() xor 0x7f).toByte()
        val events = mutableListOf<String>()
        val handle = MemoryHandle(content, events)
        return Fixture(events, RecoveryGateway(handle, events), RecordingJournal(record, events), handle)
    }

    private fun coordinator(fixture: Fixture): RecoveryCoordinator = RecoveryCoordinator(
        gateway = fixture.gateway,
        maskRepository = NoMaskSource,
        journal = fixture.journal,
        operationMutex = Mutex(),
    )

    private fun assertRecoveryStateMismatch(result: OperationResult) {
        assertTrue(result is OperationResult.Failure)
        assertEquals(OperationErrorCode.RECOVERY_STATE_MISMATCH, (result as OperationResult.Failure).error.code)
    }

    private fun assertNoFileMutation(handle: MemoryHandle) {
        assertEquals(0, handle.writeCalls)
        assertEquals(0, handle.truncateCalls)
        assertEquals(0, handle.syncCalls)
    }

    private data class Fixture(
        val events: MutableList<String>,
        val gateway: RecoveryGateway,
        val journal: RecordingJournal,
        val handle: MemoryHandle,
    )

    private class RecordingJournal(
        var current: OperationJournal?,
        private val events: MutableList<String>,
    ) : OperationJournalStore {
        override fun write(journal: OperationJournal) {
            current = journal
            events += "journal ${journal.phase}"
        }

        override fun read(): OperationJournal? = current

        override fun delete() {
            current = null
            events += "journal delete"
        }
    }

    private class RecoveryGateway(
        private val handle: MemoryHandle,
        private val events: MutableList<String>,
    ) : DocumentGateway {
        var openReadWriteCalls = 0

        override fun captureDocument(uri: Uri): DocumentInfo = DocumentInfo(uri, "rebound.apate", null, "test")

        override fun query(uri: Uri): DocumentInfo = throw AssertionError("not used")

        override fun probeInPlace(uri: Uri): AccessCapability = AccessCapability.IN_PLACE_READY

        override fun openReader(uri: Uri): RandomAccessReader = handle

        override fun openReadWrite(uri: Uri): RandomAccessFileHandle {
            openReadWriteCalls++
            events += "open read-write"
            return handle
        }

        override fun openOutput(uri: Uri): SequentialOutput = throw AssertionError("not used")

        override fun rename(uri: Uri, displayName: String): Uri = throw AssertionError("target name is intentionally absent")

        override fun delete(uri: Uri): Boolean = false
    }

    private object NoMaskSource : MaskSource {
        override fun open(reference: MaskReference, operationId: String): OpenedMask = throw AssertionError("rollback never opens a mask")
    }

    private class MemoryHandle(
        initial: ByteArray,
        private val events: MutableList<String>,
    ) : RandomAccessFileHandle {
        private var bytes = initial.copyOf()
        private var length = initial.size
        var writeCalls = 0
            private set
        var truncateCalls = 0
            private set
        var syncCalls = 0
            private set

        fun snapshot(): ByteArray = bytes.copyOf(length)

        fun resetMutationCounts() {
            writeCalls = 0
            truncateCalls = 0
            syncCalls = 0
        }

        override val size: Long
            get() {
                events += "verify size"
                return length.toLong()
            }

        override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
            if (offset < 0 || targetOffset < 0 || length < 0 || offset > this.length - length || targetOffset > target.size - length) {
                throw UnexpectedEof(offset, length)
            }
            System.arraycopy(bytes, offset.toInt(), target, targetOffset, length)
        }

        override fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
            if (offset < 0 || sourceOffset < 0 || length < 0 || sourceOffset > source.size - length) {
                throw WriteFailure("invalid write")
            }
            val end = (offset + length).toInt()
            if (end > bytes.size) bytes = bytes.copyOf(end)
            System.arraycopy(source, sourceOffset, bytes, offset.toInt(), length)
            if (end > this.length) this.length = end
            writeCalls++
        }

        override fun truncate(newSize: Long) {
            if (newSize !in 0..Int.MAX_VALUE) throw WriteFailure("invalid truncate")
            length = newSize.toInt()
            truncateCalls++
        }

        override fun sync() {
            syncCalls++
            events += "sync"
        }

        override fun close() = Unit
    }
}
