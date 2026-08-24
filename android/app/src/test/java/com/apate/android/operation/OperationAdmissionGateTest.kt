package com.apate.android.operation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationAdmissionGateTest {
    @Test
    fun `existing journal blocks a new in place operation before any dependency call`() {
        val counters = DependencyCounters()
        val result = OperationAdmissionGate(FakeJournal(record())).execute { counters.invokeAll() }

        assertFailure(result, OperationErrorCode.RECOVERY_PENDING)
        counters.assertNotCalled()
    }

    @Test
    fun `existing journal blocks a new save as operation before any dependency call`() {
        val counters = DependencyCounters()
        val result = OperationAdmissionGate(FakeJournal(record())).execute { counters.invokeAll() }

        assertFailure(result, OperationErrorCode.RECOVERY_PENDING)
        counters.assertNotCalled()
    }

    @Test
    fun `unavailable journal blocks all new operations before any dependency call`() {
        listOf(OutputMode.IN_PLACE, OutputMode.SAVE_AS).forEach {
            val counters = DependencyCounters()
            val result = OperationAdmissionGate(FakeJournal(unavailable = true)).execute { counters.invokeAll() }

            assertFailure(result, OperationErrorCode.JOURNAL_UNAVAILABLE)
            counters.assertNotCalled()
        }
    }

    @Test
    fun `schema one journal is treated as unavailable and blocks every new operation`() {
        listOf(OutputMode.IN_PLACE, OutputMode.SAVE_AS).forEach {
            val counters = DependencyCounters()
            val result = OperationAdmissionGate(SchemaOneJournal()).execute { counters.invokeAll() }

            assertFailure(result, OperationErrorCode.JOURNAL_UNAVAILABLE)
            counters.assertNotCalled()
        }
    }

    @Test
    fun `clear journal is the only admission state that invokes operation dependencies`() {
        val counters = DependencyCounters()
        val result = OperationAdmissionGate(FakeJournal()).execute { counters.invokeAll() }

        assertTrue(result is OperationResult.Failure)
        assertEquals(1, counters.gatewayCalls)
        assertEquals(1, counters.maskCalls)
        assertEquals(1, counters.stagingCalls)
        assertEquals(1, counters.outputCalls)
    }

    private fun assertFailure(result: OperationResult, code: OperationErrorCode) {
        assertTrue(result is OperationResult.Failure)
        result as OperationResult.Failure
        assertEquals(code, result.error.code)
        assertTrue(result.recoveryAvailable)
    }

    private fun record(): OperationJournal = OperationJournal(
        operationId = "operation",
        kind = OperationKind.DISGUISE,
        phase = JournalPhase.RECOVERY_DURABLE,
        uri = "content://test/source",
        originalLength = 3,
        disguisedLength = 11,
        maskLength = 4,
        savedHeadLength = 3,
        tailStart = 4,
        originalDisplayName = "source.bin",
        targetDisplayName = "source.bin.jpg",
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

    private class SchemaOneJournal : OperationJournalStore {
        override fun write(journal: OperationJournal) = Unit

        override fun read(): OperationJournal? = try {
            JournalJson.decode("{\"schemaVersion\":1}")
        } catch (error: JournalFormatException) {
            throw JournalUnavailable("Operation journal is corrupt or unsupported", error)
        }

        override fun delete() = Unit
    }

    private class DependencyCounters {
        var gatewayCalls = 0
        var maskCalls = 0
        var stagingCalls = 0
        var outputCalls = 0

        fun invokeAll(): OperationResult {
            gatewayCalls++
            maskCalls++
            stagingCalls++
            outputCalls++
            return OperationResult.Failure(OperationError(OperationErrorCode.READ_WRITE_FAILURE, "test"))
        }

        fun assertNotCalled() {
            assertFalse(gatewayCalls != 0 || maskCalls != 0 || stagingCalls != 0 || outputCalls != 0)
        }
    }
}
