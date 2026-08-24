package com.apate.android.operation

import android.net.Uri
import com.apate.android.storage.DocumentInfo
import com.apate.android.storage.MaskReference

enum class OperationKind {
    DISGUISE,
    REVEAL,
}

enum class OutputMode {
    IN_PLACE,
    SAVE_AS,
}

enum class JournalPhase {
    PREPARED,
    RECOVERY_WRITING,
    RECOVERY_DURABLE,
    HEADER_WRITING,
    HEADER_RESTORE_WRITING,
    HEADER_RESTORED_DURABLE,
    TRUNCATING,
    CONTENT_COMMITTED,
    RENAME_PENDING,
    DONE,
}

data class OperationRequest(
    val kind: OperationKind,
    val source: DocumentInfo,
    val outputMode: OutputMode,
    val mask: MaskReference? = null,
    val outputUri: Uri? = null,
)

data class OperationProgress(
    val stage: String,
    val completedBytes: Long,
    val totalBytes: Long,
)

enum class OperationErrorCode {
    PERMISSION_DENIED,
    SAVE_AS_REQUIRED,
    RANDOM_ACCESS_UNSUPPORTED,
    INSUFFICIENT_SPACE,
    INVALID_LEGACY_FORMAT,
    READ_WRITE_FAILURE,
    VERIFICATION_FAILURE,
    STORAGE_UNAVAILABLE,
    RENAME_PENDING,
    OUTPUT_VERIFICATION_UNAVAILABLE,
    JOURNAL_UNAVAILABLE,
    RECOVERY_PENDING,
    RECOVERY_STATE_MISMATCH,
    BUSY,
    CUSTOM_MASK_REQUIRED,
}

data class OperationError(
    val code: OperationErrorCode,
    val detail: String,
)

sealed interface OperationResult {
    data class Success(
        val outputUri: Uri,
        val outputDisplayName: String?,
        val contentCommitted: Boolean,
        val renamePending: Boolean,
    ) : OperationResult

    data class Failure(
        val error: OperationError,
        val recoveryAvailable: Boolean = false,
        val outputUri: Uri? = null,
    ) : OperationResult
}

data class RecoverySummary(
    val operationIdPrefix: String,
    val kind: OperationKind,
    val phase: JournalPhase,
    val canContinue: Boolean,
    val defaultAction: RecoveryAction,
    val permissionLost: Boolean = false,
)

enum class RecoveryAction {
    ROLLBACK,
    CONTINUE,
    RETRY,
    ACCEPT_CURRENT_NAME,
}
