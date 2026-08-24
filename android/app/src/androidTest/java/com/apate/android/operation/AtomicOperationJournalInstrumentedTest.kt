package com.apate.android.operation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AtomicOperationJournalInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val journal = AtomicOperationJournal(context)

    @After
    fun clear() {
        journal.delete()
    }

    @Test
    fun durableRoundTripAndCorruptJournalAreHandled() {
        val record = OperationJournal(
            operationId = "test-operation",
            kind = OperationKind.REVEAL,
            phase = JournalPhase.TRUNCATING,
            uri = "content://test/document",
            originalLength = 5,
            disguisedLength = 13,
            maskLength = 4,
            savedHeadLength = 4,
            tailStart = 5,
            originalDisplayName = "source.bin.jpg",
            targetDisplayName = "source.bin",
            maskKind = "JPG",
            customMaskUri = null,
            maskSha256 = "a".repeat(64),
            savedHeadSha256 = "b".repeat(64),
            updatedAtEpochMillis = 1,
        )
        journal.write(record)
        assertEquals(record, journal.read())

        val raw = File(context.filesDir, "journal/active-operation.json")
        raw.writeText("not-json")
        assertThrows(JournalUnavailable::class.java) { journal.read() }

        raw.writeText(JournalJson.encode(record).replace("\"schemaVersion\":2", "\"schemaVersion\":1"))
        assertThrows(JournalUnavailable::class.java) { journal.read() }
        assertTrue("Unsupported v1 journal must not be automatically removed", raw.exists())
    }
}
