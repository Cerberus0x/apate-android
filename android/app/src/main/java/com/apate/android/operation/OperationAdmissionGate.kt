package com.apate.android.operation

/**
 * Runs before every normal operation while the shared operation mutex is held. It deliberately
 * reads, but never changes, a prior record so a new task cannot overwrite recoverable state.
 */
internal class OperationAdmissionGate(private val journal: OperationJournalStore) {
    fun execute(onClear: () -> OperationResult): OperationResult {
        val existing = try {
            journal.read()
        } catch (_: JournalUnavailable) {
            return OperationResult.Failure(
                OperationError(OperationErrorCode.JOURNAL_UNAVAILABLE, "无法读取安全操作记录，已禁止开始新任务"),
                recoveryAvailable = true,
            )
        }
        if (existing != null) {
            return OperationResult.Failure(
                OperationError(OperationErrorCode.RECOVERY_PENDING, "存在待恢复的安全操作记录，已禁止开始新任务"),
                recoveryAvailable = true,
            )
        }
        return onClear()
    }
}
