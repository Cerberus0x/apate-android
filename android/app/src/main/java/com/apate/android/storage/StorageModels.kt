package com.apate.android.storage

import android.net.Uri
import com.apate.android.core.BuiltInMask
import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.RandomAccessReader
import com.apate.android.core.SequentialOutput
import java.io.Closeable

data class DocumentInfo(
    val uri: Uri,
    val displayName: String?,
    val size: Long?,
    val providerDescription: String,
)

/**
 * Narrow boundary used by operation/recovery code. The Android implementation remains the sole
 * place that talks to ContentResolver and DocumentsContract.
 */
interface DocumentGateway {
    fun captureDocument(uri: Uri): DocumentInfo

    fun query(uri: Uri): DocumentInfo

    fun probeInPlace(uri: Uri): AccessCapability

    fun openReader(uri: Uri): RandomAccessReader

    fun openReadWrite(uri: Uri): RandomAccessFileHandle

    fun openOutput(uri: Uri): SequentialOutput

    fun rename(uri: Uri, displayName: String): Uri

    fun delete(uri: Uri): Boolean
}

/** Minimal mask source boundary for operation and recovery tests. */
interface MaskSource {
    fun open(reference: MaskReference, operationId: String): OpenedMask
}

/** Minimal private staging boundary for non-seekable Save As inputs. */
interface StagingInputStore {
    fun materialize(operationId: String, uri: Uri, expectedSize: Long?): StagedFile

    fun openReader(stagedFile: StagedFile): RandomAccessReader

    fun cleanup(operationId: String): Boolean
}

sealed interface AccessCapability {
    data object UNKNOWN : AccessCapability
    data object IN_PLACE_READY : AccessCapability
    data class SAVE_AS_ONLY(val reason: String) : AccessCapability
    data class READ_ONLY(val reason: String) : AccessCapability
    data class UNAVAILABLE(val reason: String) : AccessCapability
}

enum class StorageFailureKind {
    PERMISSION_DENIED,
    RANDOM_ACCESS_UNSUPPORTED,
    INSUFFICIENT_SPACE,
    STORAGE_UNAVAILABLE,
    OUTPUT_VERIFICATION_UNAVAILABLE,
    RENAME_FAILED,
    DOCUMENT_NOT_FOUND,
    IO,
}

class StorageFailure(
    val kind: StorageFailureKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class PosixOperationException(
    val operation: String,
    val errnoCode: Int?,
    cause: Throwable,
) : Exception("POSIX $operation failed${errnoCode?.let { " (errno $it)" } ?: ""}", cause)

sealed interface MaskReference {
    data class BuiltIn(val kind: BuiltInMask) : MaskReference
    data class Custom(val document: DocumentInfo) : MaskReference
}

data class MaskDescriptor(
    val kind: BuiltInMask?,
    val length: Int,
    val sha256: String?,
    val defaultExtension: String,
)

class OpenedMask(
    val reader: com.apate.android.core.RandomAccessReader,
    val descriptor: MaskDescriptor,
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
