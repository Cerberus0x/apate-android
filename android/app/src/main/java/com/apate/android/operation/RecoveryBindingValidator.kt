package com.apate.android.operation

import com.apate.android.core.InvalidLegacyFormat
import com.apate.android.core.InvalidMaskLength
import com.apate.android.core.LegacyApateCodec
import com.apate.android.core.LegacyInspection
import com.apate.android.core.RandomAccessReader
import com.apate.android.core.VerificationFailure

/** Read-only rebind validation for a schema-v2 journal with canonical original-order head hashes. */
internal class RecoveryBindingValidator(
    private val codec: LegacyApateCodec,
) {
    fun validate(record: OperationJournal, reader: RandomAccessReader) {
        try {
            val actualLength = reader.size
            if (!RecoveryRules.acceptsLength(record.phase, record.kind, actualLength, record.originalLength, record.disguisedLength)) {
                mismatch()
            }
            if (actualLength == record.disguisedLength) {
                validateAtDisguisedLength(record, reader)
            } else {
                // This includes the fully restored N-length state and RECOVERY_WRITING partial tails,
                // whose original head is still required to be intact.
                validateCurrentHead(record, reader)
            }
        } catch (_: InvalidLegacyFormat) {
            mismatch()
        } catch (_: InvalidMaskLength) {
            mismatch()
        } catch (_: VerificationFailure) {
            mismatch()
        }
    }

    private fun validateAtDisguisedLength(record: OperationJournal, reader: RandomAccessReader) {
        val inspection = codec.inspect(reader)
        validateInspection(record, inspection)
        if (codec.sha256RestoredHead(reader, inspection) != record.savedHeadSha256) mismatch()

        when {
            record.phase == JournalPhase.RECOVERY_WRITING || record.phase == JournalPhase.RECOVERY_DURABLE -> {
                validateCurrentHead(record, reader)
            }
            record.phase == JournalPhase.HEADER_RESTORED_DURABLE || record.phase == JournalPhase.TRUNCATING -> {
                validateCurrentHead(record, reader)
                codec.verifyRestoredHeadForRecovery(reader, inspection, reader)
            }
            record.kind == OperationKind.DISGUISE && record.phase in setOf(
                JournalPhase.CONTENT_COMMITTED,
                JournalPhase.RENAME_PENDING,
                JournalPhase.DONE,
            ) -> {
                if (codec.sha256Range(reader, 0, inspection.maskLength.toLong()) != record.maskSha256) mismatch()
            }
        }
    }

    private fun validateInspection(record: OperationJournal, inspection: LegacyInspection) {
        if (
            inspection.disguisedLength != record.disguisedLength ||
            inspection.originalLength != record.originalLength ||
            inspection.maskLength != record.maskLength ||
            inspection.savedHeadLength != record.savedHeadLength ||
            inspection.tailStart != record.tailStart
        ) mismatch()
    }

    private fun validateCurrentHead(record: OperationJournal, reader: RandomAccessReader) {
        if (codec.sha256Range(reader, 0, record.savedHeadLength.toLong()) != record.savedHeadSha256) mismatch()
    }

    private fun mismatch(): Nothing = throw RecoveryStateMismatch()
}
