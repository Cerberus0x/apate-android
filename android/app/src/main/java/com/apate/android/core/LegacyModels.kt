package com.apate.android.core

enum class BuiltInMask {
    ONE_KEY,
    JPG,
    MOV,
    MP4,
    EXE,
}

enum class LegacyConfidence {
    KNOWN_MASK,
    STRUCTURE_ONLY,
}

data class LegacyInspection(
    val disguisedLength: Long,
    val maskLength: Int,
    val originalLength: Long,
    val savedHeadLength: Int,
    val tailStart: Long,
    val confidence: LegacyConfidence,
    val recognizedMask: BuiltInMask?,
)

data class LegacyLayout(
    val originalLength: Long,
    val maskLength: Int,
    val savedHeadLength: Int,
    val tailStart: Long,
    val disguisedLength: Long,
)

enum class LegacyCheckpoint {
    RECOVERY_WRITING,
    RECOVERY_DURABLE,
    HEADER_WRITING,
    HEADER_RESTORE_WRITING,
    HEADER_RESTORED_DURABLE,
    TRUNCATING,
    CONTENT_COMMITTED,
}

data class CodecProgress(
    val stage: String,
    val completedBytes: Long,
    val totalBytes: Long,
)

sealed class LegacyException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class InvalidLegacyFormat(message: String) : LegacyException(message)

class InvalidMaskLength(val value: Long) :
    LegacyException("Invalid Legacy V1 mask length: $value")

class UnexpectedEof(
    val offset: Long,
    val expectedLength: Int,
    cause: Throwable? = null,
) : LegacyException("Unexpected EOF at offset $offset while reading $expectedLength bytes", cause)

class LengthOverflow(message: String) : LegacyException(message)

class ReadFailure(message: String, cause: Throwable? = null) : LegacyException(message, cause)

class WriteFailure(message: String, cause: Throwable? = null) : LegacyException(message, cause)

class VerificationFailure(message: String) : LegacyException(message)

class TruncateFailure(message: String, cause: Throwable? = null) : LegacyException(message, cause)
