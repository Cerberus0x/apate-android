package com.apate.android.operation

import android.net.Uri
import android.system.OsConstants
import com.apate.android.core.BuiltInMask
import com.apate.android.core.LegacyConstants
import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.RandomAccessReader
import com.apate.android.core.SequentialOutput
import com.apate.android.core.UnexpectedEof
import com.apate.android.core.WriteFailure
import com.apate.android.storage.AccessCapability
import com.apate.android.storage.DocumentGateway
import com.apate.android.storage.DocumentInfo
import com.apate.android.storage.MaskDescriptor
import com.apate.android.storage.MaskReference
import com.apate.android.storage.MaskSource
import com.apate.android.storage.OpenedMask
import com.apate.android.storage.PosixOperationException
import com.apate.android.storage.StagedFile
import com.apate.android.storage.StagingInputStore
import com.apate.android.storage.StorageFailure
import com.apate.android.storage.StorageFailureKind
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compiled this round; executed later only on the explicitly approved emulator. */
class OperationCoordinatorSafetyInstrumentedTest {
    @Test
    fun existingJournalBlocksNewInPlaceBeforeGatewayMaskStagingOrOutput() = runBlocking {
        val dependencies = CountingDependencies()
        val result = coordinator(FakeJournal(record()), dependencies).execute(request(OutputMode.IN_PLACE))

        assertFailure(result, OperationErrorCode.RECOVERY_PENDING)
        dependencies.assertNotCalled()
    }

    @Test
    fun existingJournalBlocksNewSaveAsBeforeGatewayMaskStagingOrOutput() = runBlocking {
        val dependencies = CountingDependencies()
        val result = coordinator(FakeJournal(record()), dependencies).execute(request(OutputMode.SAVE_AS))

        assertFailure(result, OperationErrorCode.RECOVERY_PENDING)
        dependencies.assertNotCalled()
    }

    @Test
    fun unreadableJournalBlocksAllNewOperationsBeforeDependencies() = runBlocking {
        listOf(OutputMode.IN_PLACE, OutputMode.SAVE_AS).forEach { mode ->
            val dependencies = CountingDependencies()
            val result = coordinator(FakeJournal(unavailable = true), dependencies).execute(request(mode))

            assertFailure(result, OperationErrorCode.JOURNAL_UNAVAILABLE)
            dependencies.assertNotCalled()
        }
    }

    @Test
    fun saveAsRevealInvalidInspectionDeletesCreatedOutputWhenDeleteSucceeds() = runBlocking {
        val dependencies = CountingDependencies(deleteResult = true)
        val output = Uri.parse("content://test/output")
        val result = coordinator(FakeJournal(), dependencies).execute(request(OutputMode.SAVE_AS, output))

        assertFailure(result, OperationErrorCode.INVALID_LEGACY_FORMAT)
        result as OperationResult.Failure
        assertNull(result.outputUri)
        assertEquals(1, dependencies.deleteCalls)
        assertEquals(0, dependencies.outputCalls)
    }

    @Test
    fun saveAsRevealInvalidInspectionRetainsOutputUriWhenDeleteFails() = runBlocking {
        val dependencies = CountingDependencies(deleteResult = false)
        val output = Uri.parse("content://test/output")
        val result = coordinator(FakeJournal(), dependencies).execute(request(OutputMode.SAVE_AS, output))

        assertFailure(result, OperationErrorCode.INVALID_LEGACY_FORMAT)
        result as OperationResult.Failure
        assertEquals(output, result.outputUri)
        assertEquals(1, dependencies.deleteCalls)
    }

    @Test
    fun nonSeekableSaveAsRevealStagesBeforeItsDeferredInspection() = runBlocking {
        val dependencies = CountingDependencies(nonSeekableInput = true, deleteResult = true)
        val result = coordinator(FakeJournal(), dependencies).execute(request(OutputMode.SAVE_AS))

        assertFailure(result, OperationErrorCode.INVALID_LEGACY_FORMAT)
        assertEquals(1, dependencies.stagingMaterializeCalls)
        assertEquals(1, dependencies.stagingOpenCalls)
        assertEquals(1, dependencies.stagingCleanupCalls)
    }

    @Test
    fun inPlaceRenameFailureKeepsCommittedContentAndRecordsRenamePending() = runBlocking {
        val dependencies = RenameFailureDependencies()
        val journal = TrackingJournal()
        val source = DocumentInfo(Uri.parse("content://test/source"), "three.bin", 3, "test")

        val result = coordinator(journal, dependencies).execute(
            OperationRequest(
                kind = OperationKind.DISGUISE,
                source = source,
                outputMode = OutputMode.IN_PLACE,
                mask = MaskReference.BuiltIn(BuiltInMask.JPG),
            ),
        )

        assertTrue(result is OperationResult.Success)
        result as OperationResult.Success
        assertTrue(result.contentCommitted)
        assertTrue(result.renamePending)
        assertEquals(source.uri, result.outputUri)
        assertEquals(source.displayName, result.outputDisplayName)
        assertEquals(1, dependencies.renameCalls)
        assertEquals(JournalPhase.RENAME_PENDING, journal.current?.phase)
        assertEquals(0, journal.deleteCalls)
        assertArrayEquals(
            byteArrayOf(
                0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte(),
                0x47, 0x23, 0x11, 4, 0, 0, 0,
            ),
            dependencies.handle.snapshot(),
        )
    }

    private fun coordinator(journal: OperationJournalStore, dependencies: CountingDependencies): OperationCoordinator =
        OperationCoordinator(
            gateway = dependencies,
            maskRepository = dependencies,
            stagingStore = dependencies,
            journal = journal,
            operationMutex = Mutex(),
        )

    private fun coordinator(journal: OperationJournalStore, dependencies: RenameFailureDependencies): OperationCoordinator =
        OperationCoordinator(
            gateway = dependencies,
            maskRepository = dependencies,
            stagingStore = dependencies,
            journal = journal,
            operationMutex = Mutex(),
        )

    private fun request(mode: OutputMode, outputUri: Uri? = Uri.parse("content://test/output")): OperationRequest =
        OperationRequest(
            kind = OperationKind.REVEAL,
            source = DocumentInfo(Uri.parse("content://test/source"), "source.apate", 0, "test"),
            outputMode = mode,
            mask = MaskReference.BuiltIn(BuiltInMask.JPG),
            outputUri = if (mode == OutputMode.SAVE_AS) outputUri else null,
        )

    private fun assertFailure(result: OperationResult, code: OperationErrorCode) {
        assertTrue(result is OperationResult.Failure)
        result as OperationResult.Failure
        assertEquals(code, result.error.code)
        if (code == OperationErrorCode.RECOVERY_PENDING || code == OperationErrorCode.JOURNAL_UNAVAILABLE) {
            assertTrue(result.recoveryAvailable)
        }
    }

    private fun record(): OperationJournal = OperationJournal(
        operationId = "operation",
        kind = OperationKind.REVEAL,
        phase = JournalPhase.TRUNCATING,
        uri = "content://test/source",
        originalLength = 0,
        disguisedLength = 5,
        maskLength = 1,
        savedHeadLength = 0,
        tailStart = 1,
        originalDisplayName = "source.apate",
        targetDisplayName = "source",
        maskKind = "JPG",
        customMaskUri = null,
        maskSha256 = "a".repeat(64),
        savedHeadSha256 = "b".repeat(64),
        updatedAtEpochMillis = 1,
    )

    private class FakeJournal(
        private val current: OperationJournal? = null,
        private val unavailable: Boolean = false,
    ) : OperationJournalStore {
        override fun write(journal: OperationJournal) = Unit

        override fun read(): OperationJournal? {
            if (unavailable) throw JournalUnavailable("corrupt")
            return current
        }

        override fun delete() = Unit
    }

    private class TrackingJournal : OperationJournalStore {
        var current: OperationJournal? = null
            private set
        var deleteCalls = 0
            private set

        override fun write(journal: OperationJournal) {
            current = journal
        }

        override fun read(): OperationJournal? = current

        override fun delete() {
            deleteCalls++
            current = null
        }
    }

    private class CountingDependencies(
        private val nonSeekableInput: Boolean = false,
        private val deleteResult: Boolean = false,
    ) : DocumentGateway, MaskSource, StagingInputStore {
        var gatewayCalls = 0
        var maskCalls = 0
        var stagingMaterializeCalls = 0
        var stagingOpenCalls = 0
        var stagingCleanupCalls = 0
        var outputCalls = 0
        var deleteCalls = 0

        override fun captureDocument(uri: Uri): DocumentInfo = unexpectedGateway()

        override fun query(uri: Uri): DocumentInfo = unexpectedGateway()

        override fun probeInPlace(uri: Uri): AccessCapability = unexpectedGateway()

        override fun openReader(uri: Uri): RandomAccessReader {
            gatewayCalls++
            return if (nonSeekableInput) NonSeekableReader() else InvalidReader()
        }

        override fun openReadWrite(uri: Uri): RandomAccessFileHandle = unexpectedGateway()

        override fun openOutput(uri: Uri): SequentialOutput {
            gatewayCalls++
            outputCalls++
            throw AssertionError("invalid inspection must happen before output write")
        }

        override fun rename(uri: Uri, displayName: String): Uri = unexpectedGateway()

        override fun delete(uri: Uri): Boolean {
            gatewayCalls++
            deleteCalls++
            return deleteResult
        }

        override fun open(reference: MaskReference, operationId: String): OpenedMask {
            maskCalls++
            throw AssertionError("mask source must not be used")
        }

        override fun materialize(operationId: String, uri: Uri, expectedSize: Long?): StagedFile {
            stagingMaterializeCalls++
            return StagedFile(operationId, File("unused"), 0)
        }

        override fun openReader(stagedFile: StagedFile): RandomAccessReader {
            stagingOpenCalls++
            return InvalidReader()
        }

        override fun cleanup(operationId: String): Boolean {
            stagingCleanupCalls++
            return true
        }

        fun assertNotCalled() {
            assertEquals(0, gatewayCalls)
            assertEquals(0, maskCalls)
            assertEquals(0, stagingMaterializeCalls)
            assertEquals(0, stagingOpenCalls)
            assertEquals(0, stagingCleanupCalls)
            assertEquals(0, outputCalls)
            assertEquals(0, deleteCalls)
        }

        private fun <T> unexpectedGateway(): T {
            gatewayCalls++
            throw AssertionError("dependency should not be called")
        }
    }

    private open class InvalidReader : RandomAccessReader {
        open override val size: Long = 0

        override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
            throw UnexpectedEof(offset, length)
        }

        override fun close() = Unit
    }

    private class NonSeekableReader : InvalidReader() {
        override val size: Long
            get() = throw PosixOperationException("pread", OsConstants.ESPIPE, IllegalStateException("pipe"))
    }

    private class RenameFailureDependencies : DocumentGateway, MaskSource, StagingInputStore {
        val handle = MemoryHandle(byteArrayOf(0x11, 0x23, 0x47))
        var renameCalls = 0
            private set

        override fun captureDocument(uri: Uri): DocumentInfo = throw AssertionError("not used")

        override fun query(uri: Uri): DocumentInfo = throw AssertionError("not used")

        override fun probeInPlace(uri: Uri): AccessCapability = AccessCapability.IN_PLACE_READY

        override fun openReader(uri: Uri): RandomAccessReader = throw AssertionError("not used")

        override fun openReadWrite(uri: Uri): RandomAccessFileHandle = handle

        override fun openOutput(uri: Uri): SequentialOutput = throw AssertionError("not used")

        override fun rename(uri: Uri, displayName: String): Uri {
            renameCalls++
            throw StorageFailure(StorageFailureKind.RENAME_FAILED, "provider rejects rename")
        }

        override fun delete(uri: Uri): Boolean = throw AssertionError("not used")

        override fun open(reference: MaskReference, operationId: String): OpenedMask {
            val definition = LegacyConstants.definition(BuiltInMask.JPG)
            return OpenedMask(
                reader = MemoryHandle(LegacyConstants.JPG_HEADER.copyOf()),
                descriptor = MaskDescriptor(
                    kind = BuiltInMask.JPG,
                    length = definition.length,
                    sha256 = definition.sha256,
                    defaultExtension = definition.defaultExtension,
                ),
            )
        }

        override fun materialize(operationId: String, uri: Uri, expectedSize: Long?): StagedFile =
            throw AssertionError("not used")

        override fun openReader(stagedFile: StagedFile): RandomAccessReader = throw AssertionError("not used")

        override fun cleanup(operationId: String): Boolean = throw AssertionError("not used")
    }

    private class MemoryHandle(initial: ByteArray) : RandomAccessFileHandle {
        private var bytes = initial.copyOf()
        private var logicalSize = initial.size

        fun snapshot(): ByteArray = bytes.copyOf(logicalSize)

        override val size: Long
            get() = logicalSize.toLong()

        override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
            if (
                offset < 0 || targetOffset < 0 || length < 0 ||
                targetOffset > target.size - length || offset > logicalSize - length
            ) {
                throw UnexpectedEof(offset, length)
            }
            System.arraycopy(bytes, offset.toInt(), target, targetOffset, length)
        }

        override fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
            if (offset < 0 || sourceOffset < 0 || length < 0 || sourceOffset > source.size - length) {
                throw WriteFailure("invalid write")
            }
            val end = offset + length
            if (end > Int.MAX_VALUE) throw WriteFailure("test handle too large")
            if (end > bytes.size) bytes = bytes.copyOf(end.toInt())
            System.arraycopy(source, sourceOffset, bytes, offset.toInt(), length)
            if (end > logicalSize) logicalSize = end.toInt()
        }

        override fun truncate(newSize: Long) {
            if (newSize !in 0..Int.MAX_VALUE) throw WriteFailure("invalid truncate")
            logicalSize = newSize.toInt()
        }

        override fun sync() = Unit

        override fun close() = Unit
    }
}
