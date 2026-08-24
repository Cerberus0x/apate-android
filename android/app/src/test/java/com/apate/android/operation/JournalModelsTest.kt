package com.apate.android.operation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalModelsTest {
    private val record = OperationJournal(
        operationId = "abc-123",
        kind = OperationKind.DISGUISE,
        phase = JournalPhase.RECOVERY_DURABLE,
        uri = "content://private/document/1",
        originalLength = 5,
        disguisedLength = 13,
        maskLength = 4,
        savedHeadLength = 4,
        tailStart = 5,
        originalDisplayName = "source.bin",
        targetDisplayName = "source.bin.jpg",
        maskKind = "JPG",
        customMaskUri = null,
        maskSha256 = "a".repeat(64),
        savedHeadSha256 = "b".repeat(64),
        updatedAtEpochMillis = 1,
    )

    @Test
    fun `journal schema two round trips escaped nullable fields`() {
        val encoded = JournalJson.encode(record.copy(originalDisplayName = "a\"b\\c\n"))
        val decoded = JournalJson.decode(encoded)
        assertEquals(record.copy(originalDisplayName = "a\"b\\c\n"), decoded)
        assertNull(decoded.customMaskUri)
        assertTrue(encoded.contains("\"schemaVersion\":2"))
    }

    @Test
    fun `schema one future schema and corrupt JSON are rejected`() {
        assertThrows(JournalFormatException::class.java) {
            JournalJson.decode(JournalJson.encode(record).replace("\"schemaVersion\":2", "\"schemaVersion\":1"))
        }
        assertThrows(JournalFormatException::class.java) {
            JournalJson.decode(JournalJson.encode(record).replace("\"schemaVersion\":2", "\"schemaVersion\":3"))
        }
        assertThrows(JournalFormatException::class.java) {
            JournalJson.encode(record.copy(schemaVersion = 1))
        }
        assertThrows(JournalFormatException::class.java) {
            JournalJson.decode("{\"schemaVersion\":2")
        }
    }
}
