package com.apate.android.operation

import android.net.Uri
import android.system.OsConstants
import com.apate.android.core.InvalidLegacyFormat
import com.apate.android.core.InvalidMaskLength
import com.apate.android.core.LegacyApateCodec
import com.apate.android.core.LegacyCheckpoint
import com.apate.android.core.LegacyException
import com.apate.android.core.ReadFailure
import com.apate.android.core.UnexpectedEof
import com.apate.android.core.VerificationFailure
import com.apate.android.core.WriteFailure
import com.apate.android.core.SequentialOutput
import com.apate.android.storage.AccessCapability
import com.apate.android.storage.DocumentGateway
import com.apate.android.storage.DocumentInfo
import com.apate.android.storage.MaskReference
import com.apate.android.storage.MaskSource
import com.apate.android.storage.PosixOperationException
import com.apate.android.storage.StagedFile
import com.apate.android.storage.StagingInputStore
import com.apate.android.storage.StorageFailure
import com.apate.android.storage.StorageFailureKind
import java.io.Closeable
import java.util.UUID
import kotlinx.coroutines.sync.Mutex

/** The only normal entry point for destructive user-document operations. */
class OperationCoordinator(
    private val gateway: DocumentGateway,
    private val maskRepository: MaskSource,
    private val stagingStore: StagingInputStore,
    private val journal: OperationJournalStore,
    private val codec: LegacyApateCodec = LegacyApateCodec(),
    internal val operationMutex: Mutex = Mutex(),
) {
    private val admissionGate = OperationAdmissionGate(journal)

    suspend fun execute(
        request: OperationRequest,
        onProgress: (OperationProgress) -> Unit = {},
    ): OperationResult {
        if (!operationMutex.tryLock()) {
            return failure(OperationErrorCode.BUSY, "已有任务进行中")
        }
        return try {
            admissionGate.execute {
                when (request.outputMode) {
                    OutputMode.IN_PLACE -> executeInPlace(request, onProgress)
                    OutputMode.SAVE_AS -> executeSaveAs(request, onProgress)
                }
            }
        } finally {
            operationMutex.unlock()
        }
    }

    private fun executeInPlace(
        request: OperationRequest,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val access = gateway.probeInPlace(request.source.uri)
        if (access !is AccessCapability.IN_PLACE_READY) {
            return failure(OperationErrorCode.SAVE_AS_REQUIRED, accessReason(access))
        }
        return when (request.kind) {
            OperationKind.DISGUISE -> executeInPlaceDisguise(request, onProgress)
            OperationKind.REVEAL -> executeInPlaceReveal(request, onProgress)
        }
    }

    private fun executeInPlaceDisguise(
        request: OperationRequest,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val maskReference = request.mask ?: return failure(OperationErrorCode.CUSTOM_MASK_REQUIRED, "请选择面具")
        val operationId = UUID.randomUUID().toString()
        var mutationStarted = false
        var activeJournal: OperationJournal? = null
        try {
            maskRepository.open(maskReference, "$operationId-mask").use { mask ->
                gateway.openReadWrite(request.source.uri).use { handle ->
                    val layout = codec.layoutFor(handle.size, mask.descriptor.length)
                    activeJournal = OperationJournal(
                        operationId = operationId,
                        kind = OperationKind.DISGUISE,
                        phase = JournalPhase.PREPARED,
                        uri = request.source.uri.toString(),
                        originalLength = layout.originalLength,
                        disguisedLength = layout.disguisedLength,
                        maskLength = layout.maskLength,
                        savedHeadLength = layout.savedHeadLength,
                        tailStart = layout.tailStart,
                        originalDisplayName = request.source.displayName,
                        targetDisplayName = disguiseTargetName(request.source, mask.descriptor.defaultExtension),
                        maskKind = mask.descriptor.kind?.name ?: "CUSTOM",
                        customMaskUri = (maskReference as? MaskReference.Custom)?.document?.uri?.toString(),
                        maskSha256 = mask.descriptor.sha256 ?: codec.sha256Range(mask.reader),
                        savedHeadSha256 = codec.sha256Range(handle, 0, layout.savedHeadLength.toLong()),
                        updatedAtEpochMillis = System.currentTimeMillis(),
                    )
                    journal.write(activeJournal!!)
                    codec.disguiseInPlace(
                        handle = handle,
                        maskReader = mask.reader,
                        checkpoint = { checkpoint ->
                            val updated = activeJournal!!.withPhase(checkpoint.toJournalPhase())
                            journal.write(updated)
                            activeJournal = updated
                            mutationStarted = true
                        },
                        progress = { progress -> onProgress(progress.toOperationProgress()) },
                    )
                }
            }
        } catch (error: Exception) {
            if (!mutationStarted) deleteJournalQuietly()
            return failure(mapError(error), recoveryAvailable = mutationStarted)
        }
        return finishRenameAfterContent(request.source, activeJournal!!)
    }

    private fun executeInPlaceReveal(
        request: OperationRequest,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val operationId = UUID.randomUUID().toString()
        var mutationStarted = false
        var activeJournal: OperationJournal? = null
        try {
            gateway.openReadWrite(request.source.uri).use { handle ->
                val inspection = codec.inspect(handle)
                activeJournal = OperationJournal(
                    operationId = operationId,
                    kind = OperationKind.REVEAL,
                    phase = JournalPhase.PREPARED,
                    uri = request.source.uri.toString(),
                    originalLength = inspection.originalLength,
                    disguisedLength = inspection.disguisedLength,
                    maskLength = inspection.maskLength,
                    savedHeadLength = inspection.savedHeadLength,
                    tailStart = inspection.tailStart,
                    originalDisplayName = request.source.displayName,
                    targetDisplayName = revealTargetName(request.source),
                    maskKind = inspection.recognizedMask?.name ?: "STRUCTURE_ONLY",
                    customMaskUri = null,
                    maskSha256 = codec.sha256Range(handle, 0, inspection.maskLength.toLong()),
                    savedHeadSha256 = codec.sha256RestoredHead(handle, inspection),
                    updatedAtEpochMillis = System.currentTimeMillis(),
                )
                journal.write(activeJournal!!)
                codec.revealInPlace(
                    handle = handle,
                    inspection = inspection,
                    checkpoint = { checkpoint ->
                        val updated = activeJournal!!.withPhase(checkpoint.toJournalPhase())
                        journal.write(updated)
                        activeJournal = updated
                        mutationStarted = true
                    },
                    progress = { progress -> onProgress(progress.toOperationProgress()) },
                )
            }
        } catch (error: Exception) {
            if (!mutationStarted) deleteJournalQuietly()
            return failure(mapError(error), recoveryAvailable = mutationStarted)
        }
        return finishRenameAfterContent(request.source, activeJournal!!)
    }

    private fun executeSaveAs(
        request: OperationRequest,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val outputUri = request.outputUri ?: return failure(OperationErrorCode.OUTPUT_VERIFICATION_UNAVAILABLE, "未选择另存输出位置")
        val operationId = UUID.randomUUID().toString()
        val input = try {
            openSaveAsInput(request.source, "$operationId-source")
        } catch (error: Exception) {
            return failure(mapError(error))
        }
        try {
            return when (request.kind) {
                OperationKind.DISGUISE -> executeSaveAsDisguise(request, input, outputUri, operationId, onProgress)
                OperationKind.REVEAL -> executeSaveAsReveal(request, input, outputUri, onProgress)
            }
        } finally {
            input.close()
        }
    }

    private fun executeSaveAsDisguise(
        request: OperationRequest,
        input: OpenedInput,
        outputUri: Uri,
        operationId: String,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val maskReference = request.mask ?: return failure(OperationErrorCode.CUSTOM_MASK_REQUIRED, "请选择面具")
        try {
            maskRepository.open(maskReference, "$operationId-mask").use { mask ->
                val written = writeOutput(outputUri) { output ->
                    codec.disguiseTo(
                        inputReader = input.reader,
                        maskReader = mask.reader,
                        output = output,
                        progress = { progress -> onProgress(progress.toOperationProgress()) },
                    )
                }
                if (written is OutputWriteResult.Failure) return cleanupFailedOutput(outputUri, written.error)
                try {
                    gateway.openReader(outputUri).use { output ->
                        codec.verifyDisguisedOutput(input.reader, mask.reader, output)
                    }
                } catch (_: Exception) {
                    return failure(
                        OperationErrorCode.OUTPUT_VERIFICATION_UNAVAILABLE,
                        "输出已写入但无法验证完整性",
                        outputUri = outputUri,
                    )
                }
                return OperationResult.Success(outputUri, request.source.displayName, contentCommitted = true, renamePending = false)
            }
        } catch (error: Exception) {
            return cleanupFailedOutput(outputUri, error)
        }
    }

    private fun executeSaveAsReveal(
        request: OperationRequest,
        input: OpenedInput,
        outputUri: Uri,
        onProgress: (OperationProgress) -> Unit,
    ): OperationResult {
        val inspection = try {
            codec.inspect(input.reader)
        } catch (_: Exception) {
            return cleanupInvalidSaveAsRevealOutput(outputUri)
        }
        val written = writeOutput(outputUri) { output ->
            codec.revealTo(
                inputReader = input.reader,
                inspection = inspection,
                output = output,
                progress = { progress -> onProgress(progress.toOperationProgress()) },
            )
        }
        if (written is OutputWriteResult.Failure) return cleanupFailedOutput(outputUri, written.error)
        try {
            gateway.openReader(outputUri).use { output ->
                codec.verifyRevealedOutput(input.reader, inspection, output)
            }
        } catch (_: Exception) {
            return failure(
                OperationErrorCode.OUTPUT_VERIFICATION_UNAVAILABLE,
                "输出已写入但无法验证完整性",
                outputUri = outputUri,
            )
        }
        return OperationResult.Success(outputUri, request.source.displayName, contentCommitted = true, renamePending = false)
    }

    private fun writeOutput(outputUri: Uri, write: (SequentialOutput) -> Unit): OutputWriteResult {
        return try {
            gateway.openOutput(outputUri).use { output -> write(output) }
            OutputWriteResult.Success
        } catch (error: Exception) {
            OutputWriteResult.Failure(error)
        }
    }

    private fun cleanupFailedOutput(outputUri: Uri, error: Exception): OperationResult.Failure {
        val deleted = try {
            gateway.delete(outputUri)
        } catch (_: Exception) {
            false
        }
        return failure(mapError(error), outputUri = if (deleted) null else outputUri)
    }

    private fun cleanupInvalidSaveAsRevealOutput(outputUri: Uri): OperationResult.Failure {
        val deleted = try {
            gateway.delete(outputUri)
        } catch (_: Exception) {
            false
        }
        return failure(
            OperationErrorCode.INVALID_LEGACY_FORMAT,
            "文件结构不符合 Legacy V1",
            outputUri = if (deleted) null else outputUri,
        )
    }

    private fun finishRenameAfterContent(source: DocumentInfo, record: OperationJournal): OperationResult {
        val desiredName = record.targetDisplayName
        if (desiredName.isNullOrBlank() || desiredName == source.displayName) {
            completeJournalQuietly(record.withPhase(JournalPhase.DONE))
            return OperationResult.Success(source.uri, source.displayName, contentCommitted = true, renamePending = false)
        }
        return try {
            val renamed = gateway.rename(source.uri, desiredName)
            completeJournalQuietly(record.withPhase(JournalPhase.DONE).copy(uri = renamed.toString()))
            OperationResult.Success(renamed, desiredName, contentCommitted = true, renamePending = false)
        } catch (_: Exception) {
            try {
                journal.write(record.withPhase(JournalPhase.RENAME_PENDING))
            } catch (_: Exception) {
                // The prior CONTENT_COMMITTED record remains recoverable; never rewrite user content here.
            }
            OperationResult.Success(source.uri, source.displayName, contentCommitted = true, renamePending = true)
        }
    }

    private fun openSaveAsInput(document: DocumentInfo, stagingOperationId: String): OpenedInput {
        val direct = gateway.openReader(document.uri)
        try {
            val size = direct.size
            if (size > 0) {
                direct.readFullyAt(0, ByteArray(1), 0, 1)
                return OpenedInput(direct)
            }
            // A zero fstat size is ambiguous for a pipe. Probe positionally: EOF means a true empty
            // seekable file; a successful byte means the provider must be staged because its size is not stable.
            try {
                direct.readFullyAt(0, ByteArray(1), 0, 1)
            } catch (_: UnexpectedEof) {
                if (document.size == null || document.size == 0L) return OpenedInput(direct)
                direct.close()
                val staged = stagingStore.materialize(stagingOperationId, document.uri, document.size)
                return OpenedInput(stagingStore.openReader(staged)) { stagingStore.cleanup(staged.operationId) }
            }
            direct.close()
        } catch (error: PosixOperationException) {
            direct.close()
            if (error.errnoCode !in setOf(OsConstants.ESPIPE, OsConstants.EINVAL)) throw error
        } catch (error: Exception) {
            direct.close()
            throw error
        }
        val staged = stagingStore.materialize(stagingOperationId, document.uri, document.size)
        return OpenedInput(stagingStore.openReader(staged)) { stagingStore.cleanup(staged.operationId) }
    }

    private fun accessReason(capability: AccessCapability): String = when (capability) {
        AccessCapability.IN_PLACE_READY -> ""
        AccessCapability.UNKNOWN -> "尚未检测文件能力"
        is AccessCapability.SAVE_AS_ONLY -> capability.reason
        is AccessCapability.READ_ONLY -> capability.reason
        is AccessCapability.UNAVAILABLE -> capability.reason
    }

    private fun disguiseTargetName(source: DocumentInfo, extension: String): String? =
        source.displayName?.let { name -> if (extension.isEmpty()) name else name + extension }

    private fun revealTargetName(source: DocumentInfo): String? = source.displayName?.let { name ->
        val lastDot = name.lastIndexOf('.')
        if (lastDot > 0) name.substring(0, lastDot) else "$name.restored"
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

    private fun com.apate.android.core.CodecProgress.toOperationProgress(): OperationProgress =
        OperationProgress(stage, completedBytes, totalBytes)

    private fun mapError(error: Exception): OperationError = when (error) {
        is JournalUnavailable -> OperationError(OperationErrorCode.JOURNAL_UNAVAILABLE, "无法建立或读取安全操作记录")
        is InvalidLegacyFormat, is InvalidMaskLength -> OperationError(OperationErrorCode.INVALID_LEGACY_FORMAT, "文件结构不符合 Legacy V1")
        is VerificationFailure -> OperationError(OperationErrorCode.VERIFICATION_FAILURE, "文件写入校验失败")
        is StorageFailure -> when (error.kind) {
            StorageFailureKind.PERMISSION_DENIED -> OperationError(OperationErrorCode.PERMISSION_DENIED, "权限不足")
            StorageFailureKind.RANDOM_ACCESS_UNSUPPORTED -> OperationError(OperationErrorCode.RANDOM_ACCESS_UNSUPPORTED, "随机访问不受支持")
            StorageFailureKind.INSUFFICIENT_SPACE -> OperationError(OperationErrorCode.INSUFFICIENT_SPACE, "空间不足")
            StorageFailureKind.STORAGE_UNAVAILABLE -> OperationError(OperationErrorCode.STORAGE_UNAVAILABLE, "存储已断开")
            StorageFailureKind.OUTPUT_VERIFICATION_UNAVAILABLE -> OperationError(OperationErrorCode.OUTPUT_VERIFICATION_UNAVAILABLE, "输出无法验证")
            StorageFailureKind.RENAME_FAILED -> OperationError(OperationErrorCode.RENAME_PENDING, "内容已完成，文件名未修改")
            else -> OperationError(OperationErrorCode.READ_WRITE_FAILURE, "读写失败")
        }
        is PosixOperationException -> when (error.errnoCode) {
            OsConstants.EACCES, OsConstants.EPERM -> OperationError(OperationErrorCode.PERMISSION_DENIED, "权限不足")
            OsConstants.ENOSPC -> OperationError(OperationErrorCode.INSUFFICIENT_SPACE, "空间不足")
            OsConstants.EIO, OsConstants.ENODEV -> OperationError(OperationErrorCode.STORAGE_UNAVAILABLE, "存储已断开")
            OsConstants.ESPIPE, OsConstants.EINVAL -> OperationError(OperationErrorCode.RANDOM_ACCESS_UNSUPPORTED, "随机访问不受支持")
            else -> OperationError(OperationErrorCode.READ_WRITE_FAILURE, "读写失败")
        }
        is ReadFailure, is WriteFailure, is LegacyException -> OperationError(OperationErrorCode.READ_WRITE_FAILURE, "读写失败")
        else -> OperationError(OperationErrorCode.READ_WRITE_FAILURE, "读写失败")
    }

    private fun failure(
        code: OperationErrorCode,
        detail: String,
        recoveryAvailable: Boolean = false,
        outputUri: Uri? = null,
    ): OperationResult.Failure = OperationResult.Failure(OperationError(code, detail), recoveryAvailable, outputUri)

    private fun failure(
        error: OperationError,
        recoveryAvailable: Boolean = false,
        outputUri: Uri? = null,
    ): OperationResult.Failure = OperationResult.Failure(error, recoveryAvailable, outputUri)

    private fun deleteJournalQuietly() {
        try {
            journal.delete()
        } catch (_: Exception) {
            // No user-file mutation happened; the next launch can safely discard PREPARED.
        }
    }

    private fun completeJournalQuietly(record: OperationJournal) {
        try {
            journal.write(record)
            journal.delete()
        } catch (_: Exception) {
            // Content is already committed. Retain the preceding durable journal for recovery UI.
        }
    }
}

private sealed interface OutputWriteResult {
    data object Success : OutputWriteResult
    data class Failure(val error: Exception) : OutputWriteResult
}

private class OpenedInput(
    val reader: com.apate.android.core.RandomAccessReader,
    private val cleanup: (() -> Unit)? = null,
) : Closeable {
    override fun close() {
        try {
            reader.close()
        } finally {
            cleanup?.invoke()
        }
    }
}
