package com.apate.android.operation

import android.net.Uri
import androidx.core.net.toUri
import com.apate.android.core.BuiltInMask
import com.apate.android.core.InvalidLegacyFormat
import com.apate.android.core.InvalidMaskLength
import com.apate.android.core.LegacyApateCodec
import com.apate.android.core.LegacyCheckpoint
import com.apate.android.core.LegacyInspection
import com.apate.android.core.VerificationFailure
import com.apate.android.storage.DocumentGateway
import com.apate.android.storage.DocumentInfo
import com.apate.android.storage.MaskReference
import com.apate.android.storage.MaskSource
import com.apate.android.storage.StorageFailure

/** Applies only the deterministic recovery actions allowed by the durable private journal. */
class RecoveryCoordinator(
    private val gateway: DocumentGateway,
    private val maskRepository: MaskSource,
    private val journal: OperationJournalStore,
    private val operationMutex: kotlinx.coroutines.sync.Mutex,
    private val codec: LegacyApateCodec = LegacyApateCodec(),
) {
    private val bindingValidator = RecoveryBindingValidator(codec)

    fun summary(): RecoverySummary? {
        val record = journal.read() ?: return null
        // DONE is a post-commit cleanup marker. It can remain only when the process was
        // interrupted between the durable marker write and journal deletion; it is not a
        // recoverable user-file state and must never trap the UI in the recovery surface.
        if (RecoveryRules.isCleanupOnly(record.phase)) {
            journal.delete()
            return null
        }
        if (RecoveryRules.mayAutoClearAfterContentVerification(record.phase)) {
            // Content is already durable. A process death can leave only post-commit
            // bookkeeping behind; verified bytes allow an idempotent launch cleanup.
            if (committedContentIsValid(record)) {
                journal.delete()
                return null
            }
        }
        val permissionLost = try {
            gateway.probeInPlace(record.uri.toUri()) !is com.apate.android.storage.AccessCapability.IN_PLACE_READY
        } catch (_: Exception) {
            true
        }
        val canContinue = record.phase == JournalPhase.RECOVERY_DURABLE &&
            (record.maskKind != "CUSTOM" || record.customMaskUri != null)
        return RecoverySummary(
            operationIdPrefix = record.operationId.take(8),
            kind = record.kind,
            phase = record.phase,
            canContinue = canContinue,
            defaultAction = when (record.phase) {
                JournalPhase.RECOVERY_DURABLE -> RecoveryAction.ROLLBACK
                JournalPhase.RENAME_PENDING, JournalPhase.CONTENT_COMMITTED -> RecoveryAction.RETRY
                else -> RecoveryAction.RETRY
            },
            permissionLost = permissionLost,
        )
    }

    private fun committedContentIsValid(record: OperationJournal): Boolean = try {
        gateway.openReader(record.uri.toUri()).use { reader ->
            when (record.kind) {
                OperationKind.REVEAL -> {
                    if (reader.size != record.originalLength) return@use false
                    codec.sha256Range(reader, 0, record.savedHeadLength.toLong()) == record.savedHeadSha256
                }
                OperationKind.DISGUISE -> {
                    if (reader.size != record.disguisedLength) return@use false
                    val inspection = codec.inspect(reader)
                    inspection.originalLength == record.originalLength &&
                        inspection.disguisedLength == record.disguisedLength &&
                        inspection.maskLength == record.maskLength &&
                        codec.sha256Range(reader, 0, record.maskLength.toLong()) == record.maskSha256
                }
            }
        }
    } catch (_: Exception) {
        false
    }

    fun rebind(uri: Uri): OperationResult {
        if (!operationMutex.tryLock()) return failure(OperationErrorCode.BUSY, "已有任务进行中")
        return try {
            val record = journal.read() ?: return failure(OperationErrorCode.RECOVERY_STATE_MISMATCH, "没有待恢复任务")
            val document = gateway.captureDocument(uri)
            gateway.openReader(uri).use { reader -> bindingValidator.validate(record, reader) }
            journal.write(record.copy(uri = uri.toString(), updatedAtEpochMillis = System.currentTimeMillis()))
            OperationResult.Success(uri, document.displayName, contentCommitted = false, renamePending = false)
        } catch (_: RecoveryStateMismatch) {
            failure(OperationErrorCode.RECOVERY_STATE_MISMATCH, "所选文件与恢复记录不匹配")
        } catch (_: JournalUnavailable) {
            failure(OperationErrorCode.JOURNAL_UNAVAILABLE, "无法读取安全操作记录")
        } catch (_: Exception) {
            failure(OperationErrorCode.PERMISSION_DENIED, "无法重新绑定恢复文件")
        } finally {
            operationMutex.unlock()
        }
    }

    suspend fun execute(
        action: RecoveryAction,
        onProgress: (OperationProgress) -> Unit = {},
    ): OperationResult {
        if (!operationMutex.tryLock()) return failure(OperationErrorCode.BUSY, "已有任务进行中")
        return try {
            val record = journal.read() ?: return failure(OperationErrorCode.RECOVERY_STATE_MISMATCH, "没有待恢复任务")
            recover(record, action, onProgress)
        } catch (error: RecoveryStateMismatch) {
            failure(OperationErrorCode.RECOVERY_STATE_MISMATCH, "恢复状态与文件不匹配")
        } catch (error: JournalUnavailable) {
            failure(OperationErrorCode.JOURNAL_UNAVAILABLE, "无法读取安全操作记录")
        } catch (error: Exception) {
            failure(OperationErrorCode.READ_WRITE_FAILURE, "恢复操作失败")
        } finally {
            operationMutex.unlock()
        }
    }

    private fun recover(
        record: OperationJournal,
        action: RecoveryAction,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val uri = record.uri.toUri()
        return when (RecoveryPhaseRules.branchFor(record.phase)) {
            RecoveryBranch.DELETE_PREPARED -> {
                journal.delete()
                OperationResult.Success(uri, record.originalDisplayName, contentCommitted = false, renamePending = false)
            }
            RecoveryBranch.ROLLBACK_PARTIAL_TAIL -> rollbackRecoveryWriting(record, uri)
            RecoveryBranch.RECOVER_DURABLE_DISGUISE -> {
                if (action == RecoveryAction.CONTINUE) continueDisguise(record, uri, onProgress) else rollbackDurableRecovery(record, uri)
            }
            RecoveryBranch.RESUME_REVEAL -> resumeReveal(record, uri, onProgress)
            RecoveryBranch.FINISH_TRUNCATE -> finishTruncate(record, uri)
            RecoveryBranch.RETRY_TRUNCATE -> retryTruncate(record, uri)
            RecoveryBranch.COMPLETE_RENAME -> completeRename(record, uri, action)
            RecoveryBranch.DELETE_DONE -> {
                journal.delete()
                OperationResult.Success(uri, record.targetDisplayName, contentCommitted = true, renamePending = false)
            }
        }
    }

    private fun rollbackRecoveryWriting(record: OperationJournal, uri: Uri): OperationResult {
        gateway.openReadWrite(uri).use { handle ->
            RecoveryWritingRollback.execute(record, handle, ::validateCurrentHead)
        }
        journal.delete()
        return OperationResult.Success(uri, record.originalDisplayName, contentCommitted = false, renamePending = false)
    }

    private fun rollbackDurableRecovery(record: OperationJournal, uri: Uri): OperationResult {
        gateway.openReadWrite(uri).use { handle ->
            validateTail(record, handle)
            validateCurrentHead(record, handle)
            // Persist a phase whose recovery rule safely accepts both pre- and post-truncate lengths.
            journal.write(record.withPhase(JournalPhase.RECOVERY_WRITING))
            handle.truncate(record.originalLength)
            handle.sync()
            if (handle.size != record.originalLength) mismatch()
        }
        journal.delete()
        return OperationResult.Success(uri, record.originalDisplayName, contentCommitted = false, renamePending = false)
    }

    private fun continueDisguise(
        record: OperationJournal,
        uri: Uri,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val maskReference = recoveryMaskReference(record)
        maskRepository.open(maskReference, "${record.operationId}-resume-mask").use { mask ->
            if (codec.sha256Range(mask.reader) != record.maskSha256) mismatch()
            gateway.openReadWrite(uri).use { handle ->
                validateTail(record, handle)
                validateCurrentHead(record, handle)
                var active = record
                codec.finishDisguiseHeader(
                    handle = handle,
                    maskReader = mask.reader,
                    originalLength = record.originalLength,
                    checkpoint = { checkpoint ->
                        active = active.withPhase(checkpoint.toJournalPhase())
                        journal.write(active)
                    },
                    progress = { progress -> onProgress(OperationProgress(progress.stage, progress.completedBytes, progress.totalBytes)) },
                )
                return completeRename(active, uri, RecoveryAction.RETRY)
            }
        }
    }

    private fun resumeReveal(
        record: OperationJournal,
        uri: Uri,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        gateway.openReadWrite(uri).use { handle ->
            val inspection = validateTail(record, handle)
            // HEADER_WRITING belongs to a disguise operation, but its only safe recovery is a
            // rollback through the reveal flow. Persist that outcome before the first restore
            // write so later checkpoints validate and complete against the restored N-length file.
            var active = if (record.kind == OperationKind.DISGUISE) {
                record.copy(kind = OperationKind.REVEAL, targetDisplayName = null, updatedAtEpochMillis = System.currentTimeMillis())
                    .also(journal::write)
            } else {
                record
            }
            codec.revealInPlace(
                handle = handle,
                inspection = inspection,
                checkpoint = { checkpoint ->
                    active = active.withPhase(checkpoint.toJournalPhase())
                    journal.write(active)
                },
                progress = { progress -> onProgress(OperationProgress(progress.stage, progress.completedBytes, progress.totalBytes)) },
            )
            return completeRename(active, uri, RecoveryAction.RETRY)
        }
    }

    private fun finishTruncate(record: OperationJournal, uri: Uri): OperationResult {
        var active = record.withPhase(JournalPhase.TRUNCATING)
        journal.write(active)
        gateway.openReadWrite(uri).use { handle ->
            val inspection = validateTail(record, handle)
            validateRestoredHead(record, handle, inspection)
            handle.truncate(record.originalLength)
            handle.sync()
            if (handle.size != record.originalLength) mismatch()
        }
        active = active.withPhase(JournalPhase.CONTENT_COMMITTED)
        journal.write(active)
        return completeRename(active, uri, RecoveryAction.RETRY)
    }

    private fun retryTruncate(record: OperationJournal, uri: Uri): OperationResult {
        var active = record
        gateway.openReadWrite(uri).use { handle ->
            when (handle.size) {
                record.originalLength -> {
                    validateCurrentHead(record, handle)
                    return TruncatingDurableGate.finishIfAlreadyTruncated(
                        handle = handle,
                        originalLength = record.originalLength,
                        persistContentCommitted = {
                            active = active.withPhase(JournalPhase.CONTENT_COMMITTED)
                            journal.write(active)
                        },
                        finishRename = { completeRename(active, uri, RecoveryAction.RETRY) },
                    )
                }
                record.disguisedLength -> {
                    val inspection = validateTail(record, handle)
                    validateRestoredHead(record, handle, inspection)
                    handle.truncate(record.originalLength)
                    handle.sync()
                    if (handle.size != record.originalLength) mismatch()
                }
                else -> mismatch()
            }
        }
        active = active.withPhase(JournalPhase.CONTENT_COMMITTED)
        journal.write(active)
        return completeRename(active, uri, RecoveryAction.RETRY)
    }

    private fun completeRename(record: OperationJournal, uri: Uri, action: RecoveryAction): OperationResult {
        // RENAME_PENDING is post-commit bookkeeping: the user file was already fsynced and
        // verified before this phase was persisted. Accepting the current name must remain
        // possible even when a provider drops the URI grant after process death. This branch
        // performs no user-file I/O; it only retires the private rename journal.
        if (record.phase == JournalPhase.RENAME_PENDING && action == RecoveryAction.ACCEPT_CURRENT_NAME) {
            completeJournal(record.withPhase(JournalPhase.DONE))
            return OperationResult.Success(uri, record.originalDisplayName, contentCommitted = true, renamePending = false)
        }
        val expectedLength = if (record.kind == OperationKind.DISGUISE) record.disguisedLength else record.originalLength
        gateway.openReadWrite(uri).use { handle ->
            if (!RecoveryRules.acceptsLength(record.phase, record.kind, handle.size, record.originalLength, record.disguisedLength) ||
                handle.size != expectedLength
            ) mismatch()
            validateCommittedContent(record, handle)
        }
        if (action == RecoveryAction.ACCEPT_CURRENT_NAME || record.targetDisplayName.isNullOrBlank()) {
            completeJournal(record.withPhase(JournalPhase.DONE))
            return OperationResult.Success(uri, record.originalDisplayName, contentCommitted = true, renamePending = false)
        }
        return try {
            val renamed = gateway.rename(uri, record.targetDisplayName)
            completeJournal(record.withPhase(JournalPhase.DONE).copy(uri = renamed.toString()))
            OperationResult.Success(renamed, record.targetDisplayName, contentCommitted = true, renamePending = false)
        } catch (_: StorageFailure) {
            journal.write(record.withPhase(JournalPhase.RENAME_PENDING))
            OperationResult.Success(uri, record.originalDisplayName, contentCommitted = true, renamePending = true)
        }
    }

    private fun validateTail(record: OperationJournal, handle: com.apate.android.core.RandomAccessFileHandle): LegacyInspection = try {
        val inspection = codec.inspect(handle)
        if (
            inspection.disguisedLength != record.disguisedLength ||
            inspection.originalLength != record.originalLength ||
            inspection.maskLength != record.maskLength ||
            inspection.savedHeadLength != record.savedHeadLength ||
            inspection.tailStart != record.tailStart
        ) mismatch()
        if (codec.sha256RestoredHead(handle, inspection) != record.savedHeadSha256) mismatch()
        inspection
    } catch (_: InvalidLegacyFormat) {
        mismatch()
    } catch (_: InvalidMaskLength) {
        mismatch()
    } catch (_: VerificationFailure) {
        mismatch()
    }

    private fun validateCurrentHead(record: OperationJournal, reader: com.apate.android.core.RandomAccessReader) {
        if (codec.sha256Range(reader, 0, record.savedHeadLength.toLong()) != record.savedHeadSha256) mismatch()
    }

    private fun validateRestoredHead(
        record: OperationJournal,
        handle: com.apate.android.core.RandomAccessFileHandle,
        inspection: LegacyInspection,
    ) {
        validateCurrentHead(record, handle)
        try {
            codec.verifyRestoredHeadForRecovery(handle, inspection, handle)
        } catch (_: VerificationFailure) {
            mismatch()
        }
    }

    private fun validateCommittedContent(record: OperationJournal, handle: com.apate.android.core.RandomAccessFileHandle) {
        when (record.kind) {
            OperationKind.DISGUISE -> {
                val inspection = validateTail(record, handle)
                if (codec.sha256Range(handle, 0, inspection.maskLength.toLong()) != record.maskSha256) mismatch()
            }
            OperationKind.REVEAL -> validateCurrentHead(record, handle)
        }
    }

    private fun recoveryMaskReference(record: OperationJournal): MaskReference {
        if (record.maskKind == "CUSTOM") {
            val customUri = record.customMaskUri ?: mismatch()
            val document = gateway.query(customUri.toUri())
            return MaskReference.Custom(document)
        }
        val kind = try {
            BuiltInMask.valueOf(record.maskKind)
        } catch (_: IllegalArgumentException) {
            mismatch()
        }
        return MaskReference.BuiltIn(kind)
    }

    private fun OperationJournal.withPhase(phase: JournalPhase): OperationJournal = copy(
        phase = phase,
        updatedAtEpochMillis = System.currentTimeMillis(),
    )

    private fun LegacyCheckpoint.toJournalPhase(): JournalPhase = when (this) {
        LegacyCheckpoint.RECOVERY_WRITING -> JournalPhase.RECOVERY_WRITING
        LegacyCheckpoint.RECOVERY_DURABLE -> JournalPhase.RECOVERY_DURABLE
        LegacyCheckpoint.HEADER_WRITING -> JournalPhase.HEADER_WRITING
        LegacyCheckpoint.HEADER_RESTORE_WRITING -> JournalPhase.HEADER_RESTORE_WRITING
        LegacyCheckpoint.HEADER_RESTORED_DURABLE -> JournalPhase.HEADER_RESTORED_DURABLE
        LegacyCheckpoint.TRUNCATING -> JournalPhase.TRUNCATING
        LegacyCheckpoint.CONTENT_COMMITTED -> JournalPhase.CONTENT_COMMITTED
    }

    private fun completeJournal(record: OperationJournal) {
        journal.write(record)
        journal.delete()
    }

    private fun mismatch(): Nothing = throw RecoveryStateMismatch()

    private fun failure(code: OperationErrorCode, detail: String): OperationResult.Failure =
        OperationResult.Failure(OperationError(code, detail), recoveryAvailable = true)
}

internal class RecoveryStateMismatch : Exception()
