package com.apate.android.operation

import com.apate.android.core.RandomAccessFileHandle

/** Pure, testable expression of the journal phase/length safety table. */
object RecoveryRules {
    /** Phases whose user-file bytes are already durable and only bookkeeping may remain. */
    fun mayAutoClearAfterContentVerification(phase: JournalPhase): Boolean = when (phase) {
        JournalPhase.CONTENT_COMMITTED,
        JournalPhase.RENAME_PENDING,
        JournalPhase.DONE -> true
        else -> false
    }

    /** DONE has no remaining file operation and must never surface as user recovery work. */
    fun isCleanupOnly(phase: JournalPhase): Boolean = phase == JournalPhase.DONE

    fun acceptsLength(phase: JournalPhase, kind: OperationKind, actual: Long, original: Long, disguised: Long): Boolean =
        when (phase) {
            // A reveal journal is persisted before its first write while the selected source is
            // still the L-length disguised file; disguise starts from the N-length original.
            JournalPhase.PREPARED -> actual == if (kind == OperationKind.DISGUISE) original else disguised
            JournalPhase.RECOVERY_WRITING -> actual in original..disguised
            JournalPhase.RECOVERY_DURABLE,
            JournalPhase.HEADER_WRITING,
            JournalPhase.HEADER_RESTORE_WRITING,
            JournalPhase.HEADER_RESTORED_DURABLE -> actual == disguised
            JournalPhase.TRUNCATING -> actual == original || actual == disguised
            JournalPhase.CONTENT_COMMITTED,
            JournalPhase.RENAME_PENDING,
            JournalPhase.DONE -> actual == if (kind == OperationKind.DISGUISE) disguised else original
        }
}

/** The only deterministic branch each persisted phase may take during recovery. */
internal enum class RecoveryBranch {
    DELETE_PREPARED,
    ROLLBACK_PARTIAL_TAIL,
    RECOVER_DURABLE_DISGUISE,
    RESUME_REVEAL,
    FINISH_TRUNCATE,
    RETRY_TRUNCATE,
    COMPLETE_RENAME,
    DELETE_DONE,
}

internal object RecoveryPhaseRules {
    fun branchFor(phase: JournalPhase): RecoveryBranch = when (phase) {
        JournalPhase.PREPARED -> RecoveryBranch.DELETE_PREPARED
        JournalPhase.RECOVERY_WRITING -> RecoveryBranch.ROLLBACK_PARTIAL_TAIL
        JournalPhase.RECOVERY_DURABLE -> RecoveryBranch.RECOVER_DURABLE_DISGUISE
        JournalPhase.HEADER_WRITING,
        JournalPhase.HEADER_RESTORE_WRITING -> RecoveryBranch.RESUME_REVEAL
        JournalPhase.HEADER_RESTORED_DURABLE -> RecoveryBranch.FINISH_TRUNCATE
        JournalPhase.TRUNCATING -> RecoveryBranch.RETRY_TRUNCATE
        JournalPhase.CONTENT_COMMITTED,
        JournalPhase.RENAME_PENDING -> RecoveryBranch.COMPLETE_RENAME
        JournalPhase.DONE -> RecoveryBranch.DELETE_DONE
    }
}

/**
 * A durable commit gate for the idempotent TRUNCATING retry case. A file at N is not considered
 * committed until that state has been fsynced and its length observed again.
 */
internal object TruncatingDurableGate {
    fun <T> finishIfAlreadyTruncated(
        handle: RandomAccessFileHandle,
        originalLength: Long,
        persistContentCommitted: () -> Unit,
        finishRename: () -> T,
    ): T {
        handle.sync()
        if (handle.size != originalLength) throw RecoveryStateMismatch()
        persistContentCommitted()
        return finishRename()
    }
}
