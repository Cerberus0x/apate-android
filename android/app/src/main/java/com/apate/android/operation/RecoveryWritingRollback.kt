package com.apate.android.operation

import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.RandomAccessReader

/**
 * File-side rollback for the pre-durable recovery-tail phase. The coordinator supplies its
 * canonical current-head validator so this JVM-testable boundary cannot truncate an unbound file.
 */
internal object RecoveryWritingRollback {
    fun execute(
        record: OperationJournal,
        handle: RandomAccessFileHandle,
        validateCurrentHead: (OperationJournal, RandomAccessReader) -> Unit,
    ) {
        val actual = handle.size
        if (!RecoveryRules.acceptsLength(record.phase, record.kind, actual, record.originalLength, record.disguisedLength)) {
            throw RecoveryStateMismatch()
        }
        validateCurrentHead(record, handle)
        handle.truncate(record.originalLength)
        handle.sync()
        if (handle.size != record.originalLength) throw RecoveryStateMismatch()
    }
}
