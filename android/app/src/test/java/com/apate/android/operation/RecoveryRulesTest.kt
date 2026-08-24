package com.apate.android.operation

import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.UnexpectedEof
import com.apate.android.core.WriteFailure
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryRulesTest {
    @Test
    fun `only post-commit phases may be auto-cleared after byte verification`() {
        JournalPhase.entries.forEach { phase ->
            val expected = phase == JournalPhase.CONTENT_COMMITTED ||
                phase == JournalPhase.RENAME_PENDING ||
                phase == JournalPhase.DONE
            assertEquals("phase=$phase", expected, RecoveryRules.mayAutoClearAfterContentVerification(phase))
        }
    }

    @Test
    fun `done is the only cleanup-only phase`() {
        JournalPhase.entries.forEach { phase ->
            assertEquals("phase=$phase", phase == JournalPhase.DONE, RecoveryRules.isCleanupOnly(phase))
        }
    }

    @Test
    fun `every journal phase accepts only its deterministic safe lengths`() {
        val original = 5L
        val disguised = 13L
        assertTrue(RecoveryRules.acceptsLength(JournalPhase.PREPARED, OperationKind.DISGUISE, original, original, disguised))
        assertFalse(RecoveryRules.acceptsLength(JournalPhase.PREPARED, OperationKind.DISGUISE, disguised, original, disguised))
        assertTrue(RecoveryRules.acceptsLength(JournalPhase.PREPARED, OperationKind.REVEAL, disguised, original, disguised))
        assertFalse(RecoveryRules.acceptsLength(JournalPhase.PREPARED, OperationKind.REVEAL, original, original, disguised))
        assertTrue(RecoveryRules.acceptsLength(JournalPhase.RECOVERY_WRITING, OperationKind.DISGUISE, 8, original, disguised))
        assertFalse(RecoveryRules.acceptsLength(JournalPhase.RECOVERY_WRITING, OperationKind.DISGUISE, 14, original, disguised))
        listOf(
            JournalPhase.RECOVERY_DURABLE,
            JournalPhase.HEADER_WRITING,
            JournalPhase.HEADER_RESTORE_WRITING,
            JournalPhase.HEADER_RESTORED_DURABLE,
        ).forEach { phase ->
            assertTrue(RecoveryRules.acceptsLength(phase, OperationKind.REVEAL, disguised, original, disguised))
            assertFalse(RecoveryRules.acceptsLength(phase, OperationKind.REVEAL, original, original, disguised))
        }
        assertTrue(RecoveryRules.acceptsLength(JournalPhase.TRUNCATING, OperationKind.REVEAL, original, original, disguised))
        assertTrue(RecoveryRules.acceptsLength(JournalPhase.TRUNCATING, OperationKind.REVEAL, disguised, original, disguised))
        assertTrue(RecoveryRules.acceptsLength(JournalPhase.CONTENT_COMMITTED, OperationKind.REVEAL, original, original, disguised))
        assertTrue(RecoveryRules.acceptsLength(JournalPhase.RENAME_PENDING, OperationKind.DISGUISE, disguised, original, disguised))
        assertFalse(RecoveryRules.acceptsLength(JournalPhase.DONE, OperationKind.DISGUISE, original, original, disguised))
    }

    @Test
    fun `every persisted phase has one deterministic recovery branch`() {
        assertEquals(RecoveryBranch.DELETE_PREPARED, RecoveryPhaseRules.branchFor(JournalPhase.PREPARED))
        assertEquals(RecoveryBranch.ROLLBACK_PARTIAL_TAIL, RecoveryPhaseRules.branchFor(JournalPhase.RECOVERY_WRITING))
        assertEquals(RecoveryBranch.RECOVER_DURABLE_DISGUISE, RecoveryPhaseRules.branchFor(JournalPhase.RECOVERY_DURABLE))
        assertEquals(RecoveryBranch.RESUME_REVEAL, RecoveryPhaseRules.branchFor(JournalPhase.HEADER_WRITING))
        assertEquals(RecoveryBranch.RESUME_REVEAL, RecoveryPhaseRules.branchFor(JournalPhase.HEADER_RESTORE_WRITING))
        assertEquals(RecoveryBranch.FINISH_TRUNCATE, RecoveryPhaseRules.branchFor(JournalPhase.HEADER_RESTORED_DURABLE))
        assertEquals(RecoveryBranch.RETRY_TRUNCATE, RecoveryPhaseRules.branchFor(JournalPhase.TRUNCATING))
        assertEquals(RecoveryBranch.COMPLETE_RENAME, RecoveryPhaseRules.branchFor(JournalPhase.CONTENT_COMMITTED))
        assertEquals(RecoveryBranch.COMPLETE_RENAME, RecoveryPhaseRules.branchFor(JournalPhase.RENAME_PENDING))
        assertEquals(RecoveryBranch.DELETE_DONE, RecoveryPhaseRules.branchFor(JournalPhase.DONE))
    }

    @Test
    fun `already truncated retry fsyncs verifies persists then finishes in order`() {
        val events = mutableListOf<String>()
        val handle = RecordingHandle(reportedSize = 5, events = events)

        TruncatingDurableGate.finishIfAlreadyTruncated(
            handle = handle,
            originalLength = 5,
            persistContentCommitted = { events += "journal CONTENT_COMMITTED" },
            finishRename = { events += "rename/finish" },
        )

        assertEquals(
            listOf("sync", "verify size", "journal CONTENT_COMMITTED", "rename/finish"),
            events,
        )
    }

    @Test
    fun `already truncated sync failure leaves phase truncating and does not commit`() {
        val events = mutableListOf<String>()
        val handle = RecordingHandle(reportedSize = 5, events = events, failSync = true)
        var journalPhase = JournalPhase.TRUNCATING

        assertThrows(WriteFailure::class.java) {
            TruncatingDurableGate.finishIfAlreadyTruncated(
                handle = handle,
                originalLength = 5,
                persistContentCommitted = { journalPhase = JournalPhase.CONTENT_COMMITTED },
                finishRename = { events += "rename/finish" },
            )
        }

        assertEquals(JournalPhase.TRUNCATING, journalPhase)
        assertEquals(listOf("sync"), events)
    }

    private class RecordingHandle(
        private val reportedSize: Long,
        private val events: MutableList<String>,
        private val failSync: Boolean = false,
    ) : RandomAccessFileHandle {
        override val size: Long
            get() {
                events += "verify size"
                return reportedSize
            }

        override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
            throw UnexpectedEof(offset, length)
        }

        override fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
            throw WriteFailure("not used")
        }

        override fun truncate(newSize: Long) = throw WriteFailure("not used")

        override fun sync() {
            events += "sync"
            if (failSync) throw WriteFailure("sync failed")
        }

        override fun close() = Unit
    }
}
