package com.apate.android.core

import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

/**
 * Windows Apate Legacy V1 codec. This class intentionally knows nothing about Android URIs,
 * journals, names, or UI. Every successful output is byte-for-byte Legacy V1.
 */
class LegacyApateCodec {
    fun layoutFor(originalLength: Long, maskLength: Int): LegacyLayout {
        if (originalLength < 0) throw InvalidLegacyFormat("Negative original length")
        validateMaskLength(maskLength.toLong())
        val maskLengthLong = maskLength.toLong()
        val savedHeadLength = min(originalLength, maskLengthLong).toInt()
        val tailStart = max(originalLength, maskLengthLong)
        val disguisedLength = checkedAdd(checkedAdd(originalLength, maskLengthLong), LegacyConstants.TRAILER_LENGTH.toLong())
        if (checkedAdd(checkedAdd(tailStart, savedHeadLength.toLong()), LegacyConstants.TRAILER_LENGTH.toLong()) != disguisedLength) {
            throw LengthOverflow("Legacy V1 layout arithmetic overflow")
        }
        return LegacyLayout(
            originalLength = originalLength,
            maskLength = maskLength,
            savedHeadLength = savedHeadLength,
            tailStart = tailStart,
            disguisedLength = disguisedLength,
        )
    }

    fun inspect(reader: RandomAccessReader): LegacyInspection {
        val disguisedLength = readerSize(reader)
        if (disguisedLength < LegacyConstants.TRAILER_LENGTH + 1L) {
            throw InvalidLegacyFormat("Legacy V1 file must be at least five bytes")
        }
        val trailer = ByteArray(LegacyConstants.TRAILER_LENGTH)
        read(reader, disguisedLength - LegacyConstants.TRAILER_LENGTH, trailer, 0, trailer.size)
        val maskLength = LegacyConstants.decodeMaskLengthLe(trailer)
        if (maskLength < 0) throw InvalidLegacyFormat("Legacy V1 mask length trailer is negative")
        validateMaskLength(maskLength.toLong())
        val originalLength = checkedSubtract(
            checkedSubtract(disguisedLength, maskLength.toLong()),
            LegacyConstants.TRAILER_LENGTH.toLong(),
        )
        if (originalLength < 0) throw InvalidLegacyFormat("Legacy V1 original length is negative")
        val layout = layoutFor(originalLength, maskLength)
        if (layout.disguisedLength != disguisedLength) {
            throw InvalidLegacyFormat("Legacy V1 length equation does not hold")
        }
        val recognized = recognizeMask(reader, maskLength)
        return LegacyInspection(
            disguisedLength = disguisedLength,
            maskLength = maskLength,
            originalLength = originalLength,
            savedHeadLength = layout.savedHeadLength,
            tailStart = layout.tailStart,
            confidence = if (recognized == null) LegacyConfidence.STRUCTURE_ONLY else LegacyConfidence.KNOWN_MASK,
            recognizedMask = recognized,
        )
    }

    fun disguiseInPlace(
        handle: RandomAccessFileHandle,
        maskReader: RandomAccessReader,
        checkpoint: (LegacyCheckpoint) -> Unit,
        progress: (CodecProgress) -> Unit = {},
    ) {
        val layout = layoutFor(readerSize(handle), maskLength(maskReader))
        checkpoint(LegacyCheckpoint.RECOVERY_WRITING)
        writeReversedRange(
            source = handle,
            sourceOffset = 0,
            length = layout.savedHeadLength.toLong(),
            destination = handle,
            destinationOffset = layout.tailStart,
            stage = "写入恢复数据",
            progress = progress,
        )
        write(handle, layout.disguisedLength - LegacyConstants.TRAILER_LENGTH, LegacyConstants.encodeMaskLengthLe(layout.maskLength), 0, LegacyConstants.TRAILER_LENGTH)
        truncate(handle, layout.disguisedLength)
        sync(handle)
        verifySavedHead(handle, handle, layout)
        verifyTrailer(handle, layout)
        checkpoint(LegacyCheckpoint.RECOVERY_DURABLE)

        writeDisguiseHeader(handle, maskReader, layout, checkpoint, progress)
    }

    /** Resume a disguise after a durable recovery tail has been recorded. */
    fun finishDisguiseHeader(
        handle: RandomAccessFileHandle,
        maskReader: RandomAccessReader,
        originalLength: Long,
        checkpoint: (LegacyCheckpoint) -> Unit,
        progress: (CodecProgress) -> Unit = {},
    ) {
        val layout = layoutFor(originalLength, maskLength(maskReader))
        if (readerSize(handle) != layout.disguisedLength) {
            throw VerificationFailure("Recovery-durable file length does not match its journal")
        }
        verifySavedHead(handle, handle, layout)
        verifyTrailer(handle, layout)
        writeDisguiseHeader(handle, maskReader, layout, checkpoint, progress)
    }

    fun revealInPlace(
        handle: RandomAccessFileHandle,
        inspection: LegacyInspection,
        checkpoint: (LegacyCheckpoint) -> Unit,
        progress: (CodecProgress) -> Unit = {},
    ) {
        verifyInspectionMatches(handle, inspection)
        checkpoint(LegacyCheckpoint.HEADER_RESTORE_WRITING)
        writeRestoredHead(
            disguised = handle,
            inspection = inspection,
            destination = handle,
            stage = "还原文件头",
            progress = progress,
        )
        sync(handle)
        verifyRestoredHead(handle, handle, inspection)
        checkpoint(LegacyCheckpoint.HEADER_RESTORED_DURABLE)

        checkpoint(LegacyCheckpoint.TRUNCATING)
        truncate(handle, inspection.originalLength)
        sync(handle)
        if (readerSize(handle) != inspection.originalLength) {
            throw VerificationFailure("Legacy V1 reveal truncate did not produce the expected length")
        }
        checkpoint(LegacyCheckpoint.CONTENT_COMMITTED)
    }

    fun disguiseTo(
        inputReader: RandomAccessReader,
        maskReader: RandomAccessReader,
        output: SequentialOutput,
        progress: (CodecProgress) -> Unit = {},
    ) {
        val layout = layoutFor(readerSize(inputReader), maskLength(maskReader))
        var written = 0L
        written += writeRange(maskReader, 0, layout.maskLength.toLong(), output, "写入面具", progress)
        if (layout.originalLength > layout.maskLength) {
            written += writeRange(
                inputReader,
                layout.maskLength.toLong(),
                layout.originalLength - layout.maskLength,
                output,
                "复制原始负载",
                progress,
            )
        }
        written += writeReversedRangeTo(
            inputReader,
            0,
            layout.savedHeadLength.toLong(),
            output,
            "写入恢复数据",
            progress,
        )
        val trailer = LegacyConstants.encodeMaskLengthLe(layout.maskLength)
        write(output, trailer, 0, trailer.size)
        written = checkedAdd(written, trailer.size.toLong())
        if (written != layout.disguisedLength) throw VerificationFailure("Legacy V1 disguise wrote an unexpected length")
        sync(output)
    }

    fun revealTo(
        inputReader: RandomAccessReader,
        inspection: LegacyInspection,
        output: SequentialOutput,
        progress: (CodecProgress) -> Unit = {},
    ) {
        verifyInspectionMatches(inputReader, inspection)
        var written = writeRestoredHead(
            disguised = inputReader,
            inspection = inspection,
            destination = output,
            stage = "还原文件头",
            progress = progress,
        )
        if (inspection.originalLength > inspection.savedHeadLength) {
            written += writeRange(
                inputReader,
                inspection.savedHeadLength.toLong(),
                inspection.originalLength - inspection.savedHeadLength,
                output,
                "复制原始负载",
                progress,
            )
        }
        if (written != inspection.originalLength) throw VerificationFailure("Legacy V1 reveal wrote an unexpected length")
        sync(output)
    }

    /** Verifies all Legacy-relevant written mask and recovery bytes without scanning the payload. */
    fun verifyDisguisedOutput(
        original: RandomAccessReader,
        maskReader: RandomAccessReader,
        output: RandomAccessReader,
    ) {
        val layout = layoutFor(readerSize(original), maskLength(maskReader))
        if (readerSize(output) != layout.disguisedLength) {
            throw VerificationFailure("Save-as disguise output has an unexpected length")
        }
        verifyMask(output, maskReader, layout.maskLength)
        verifySavedHead(original, output, layout)
        verifyTrailer(output, layout)
    }

    /** Verifies the restored head and final length without hashing the unchanged payload. */
    fun verifyRevealedOutput(
        disguised: RandomAccessReader,
        inspection: LegacyInspection,
        output: RandomAccessReader,
    ) {
        verifyInspectionMatches(disguised, inspection)
        if (readerSize(output) != inspection.originalLength) {
            throw VerificationFailure("Save-as reveal output has an unexpected length")
        }
        verifyRestoredHead(disguised, output, inspection)
    }

    /**
     * Verifies the restored head while a recovery handle intentionally still retains its Legacy
     * tail. Recovery separately checks the final length after truncate and fsync.
     */
    fun verifyRestoredHeadForRecovery(
        disguised: RandomAccessReader,
        inspection: LegacyInspection,
        restored: RandomAccessReader,
    ) {
        verifyInspectionMatches(disguised, inspection)
        verifyRestoredHead(disguised, restored, inspection)
    }

    /**
     * Hashes the recovery tail as the canonical original-order head it restores. This is bounded
     * to the Legacy 1 MiB block size and intentionally never reads the unchanged payload.
     */
    fun sha256RestoredHead(
        disguised: RandomAccessReader,
        inspection: LegacyInspection,
    ): String {
        verifyInspectionMatches(disguised, inspection)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        val headLength = inspection.savedHeadLength.toLong()
        var restored = 0L
        while (restored < headLength) {
            val count = min(headLength - restored, buffer.size.toLong()).toInt()
            val tailOffset = checkedAdd(inspection.tailStart, headLength - restored - count)
            read(disguised, tailOffset, buffer, 0, count)
            reverse(buffer, count)
            digest.update(buffer, 0, count)
            restored += count
        }
        return LegacyConstants.hex(digest.digest())
    }

    fun sha256Range(reader: RandomAccessReader, offset: Long = 0, length: Long = readerSize(reader)): String {
        if (offset < 0 || length < 0 || checkedAdd(offset, length) > readerSize(reader)) {
            throw InvalidLegacyFormat("SHA-256 range is outside the reader")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        var cursor = offset
        var remaining = length
        while (remaining > 0) {
            val count = min(remaining, buffer.size.toLong()).toInt()
            read(reader, cursor, buffer, 0, count)
            digest.update(buffer, 0, count)
            cursor = checkedAdd(cursor, count.toLong())
            remaining -= count
        }
        return LegacyConstants.hex(digest.digest())
    }

    private fun writeDisguiseHeader(
        handle: RandomAccessFileHandle,
        maskReader: RandomAccessReader,
        layout: LegacyLayout,
        checkpoint: (LegacyCheckpoint) -> Unit,
        progress: (CodecProgress) -> Unit,
    ) {
        checkpoint(LegacyCheckpoint.HEADER_WRITING)
        writeRangeToHandle(maskReader, 0, layout.maskLength.toLong(), handle, 0, "写入面具", progress)
        sync(handle)
        verifyMask(handle, maskReader, layout.maskLength)
        checkpoint(LegacyCheckpoint.CONTENT_COMMITTED)
    }

    private fun writeReversedRange(
        source: RandomAccessReader,
        sourceOffset: Long,
        length: Long,
        destination: RandomAccessFileHandle,
        destinationOffset: Long,
        stage: String,
        progress: (CodecProgress) -> Unit,
    ) {
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        var remaining = length
        var destinationCursor = destinationOffset
        while (remaining > 0) {
            val count = min(remaining, buffer.size.toLong()).toInt()
            val sourceCursor = checkedAdd(sourceOffset, remaining - count)
            read(source, sourceCursor, buffer, 0, count)
            reverse(buffer, count)
            write(destination, destinationCursor, buffer, 0, count)
            remaining -= count
            destinationCursor = checkedAdd(destinationCursor, count.toLong())
            progress(CodecProgress(stage, length - remaining, length))
        }
    }

    private fun writeReversedRangeTo(
        source: RandomAccessReader,
        sourceOffset: Long,
        length: Long,
        destination: SequentialOutput,
        stage: String,
        progress: (CodecProgress) -> Unit,
    ): Long {
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        var remaining = length
        while (remaining > 0) {
            val count = min(remaining, buffer.size.toLong()).toInt()
            val sourceCursor = checkedAdd(sourceOffset, remaining - count)
            read(source, sourceCursor, buffer, 0, count)
            reverse(buffer, count)
            write(destination, buffer, 0, count)
            remaining -= count
            progress(CodecProgress(stage, length - remaining, length))
        }
        return length
    }

    private fun writeRestoredHead(
        disguised: RandomAccessReader,
        inspection: LegacyInspection,
        destination: RandomAccessFileHandle,
        stage: String,
        progress: (CodecProgress) -> Unit,
    ) {
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        val headLength = inspection.savedHeadLength.toLong()
        var restored = 0L
        while (restored < headLength) {
            val count = min(headLength - restored, buffer.size.toLong()).toInt()
            val tailOffset = checkedAdd(inspection.tailStart, headLength - restored - count)
            read(disguised, tailOffset, buffer, 0, count)
            reverse(buffer, count)
            write(destination, restored, buffer, 0, count)
            restored += count
            progress(CodecProgress(stage, restored, headLength))
        }
    }

    private fun writeRestoredHead(
        disguised: RandomAccessReader,
        inspection: LegacyInspection,
        destination: SequentialOutput,
        stage: String,
        progress: (CodecProgress) -> Unit,
    ): Long {
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        val headLength = inspection.savedHeadLength.toLong()
        var restored = 0L
        while (restored < headLength) {
            val count = min(headLength - restored, buffer.size.toLong()).toInt()
            val tailOffset = checkedAdd(inspection.tailStart, headLength - restored - count)
            read(disguised, tailOffset, buffer, 0, count)
            reverse(buffer, count)
            write(destination, buffer, 0, count)
            restored += count
            progress(CodecProgress(stage, restored, headLength))
        }
        return restored
    }

    private fun writeRangeToHandle(
        source: RandomAccessReader,
        sourceOffset: Long,
        length: Long,
        destination: RandomAccessFileHandle,
        destinationOffset: Long,
        stage: String,
        progress: (CodecProgress) -> Unit,
    ): Long {
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        var copied = 0L
        while (copied < length) {
            val count = min(length - copied, buffer.size.toLong()).toInt()
            read(source, checkedAdd(sourceOffset, copied), buffer, 0, count)
            write(destination, checkedAdd(destinationOffset, copied), buffer, 0, count)
            copied += count
            progress(CodecProgress(stage, copied, length))
        }
        return copied
    }

    private fun writeRange(
        source: RandomAccessReader,
        sourceOffset: Long,
        length: Long,
        destination: SequentialOutput,
        stage: String,
        progress: (CodecProgress) -> Unit,
    ): Long {
        val buffer = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        var copied = 0L
        while (copied < length) {
            val count = min(length - copied, buffer.size.toLong()).toInt()
            read(source, checkedAdd(sourceOffset, copied), buffer, 0, count)
            write(destination, buffer, 0, count)
            copied += count
            progress(CodecProgress(stage, copied, length))
        }
        return copied
    }

    private fun verifySavedHead(original: RandomAccessReader, disguised: RandomAccessReader, layout: LegacyLayout) {
        val expected = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        val actual = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        var verified = 0L
        val length = layout.savedHeadLength.toLong()
        while (verified < length) {
            val count = min(length - verified, expected.size.toLong()).toInt()
            read(original, verified, expected, 0, count)
            val tailOffset = checkedAdd(layout.tailStart, length - verified - count)
            read(disguised, tailOffset, actual, 0, count)
            reverse(actual, count)
            if (!sameBytes(expected, actual, count)) {
                throw VerificationFailure("Legacy V1 saved head verification failed at offset $verified")
            }
            verified += count
        }
    }

    private fun verifyRestoredHead(disguised: RandomAccessReader, restored: RandomAccessReader, inspection: LegacyInspection) {
        val expected = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        val actual = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        val length = inspection.savedHeadLength.toLong()
        var verified = 0L
        while (verified < length) {
            val count = min(length - verified, expected.size.toLong()).toInt()
            val tailOffset = checkedAdd(inspection.tailStart, length - verified - count)
            read(disguised, tailOffset, expected, 0, count)
            reverse(expected, count)
            read(restored, verified, actual, 0, count)
            if (!sameBytes(expected, actual, count)) {
                throw VerificationFailure("Legacy V1 restored head verification failed at offset $verified")
            }
            verified += count
        }
    }

    private fun verifyMask(disguised: RandomAccessReader, maskReader: RandomAccessReader, maskLength: Int) {
        val expected = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        val actual = ByteArray(LegacyConstants.BLOCK_SIZE_BYTES)
        var verified = 0L
        val length = maskLength.toLong()
        while (verified < length) {
            val count = min(length - verified, expected.size.toLong()).toInt()
            read(maskReader, verified, expected, 0, count)
            read(disguised, verified, actual, 0, count)
            if (!sameBytes(expected, actual, count)) {
                throw VerificationFailure("Legacy V1 mask verification failed at offset $verified")
            }
            verified += count
        }
    }

    private fun verifyTrailer(disguised: RandomAccessReader, layout: LegacyLayout) {
        val actual = ByteArray(LegacyConstants.TRAILER_LENGTH)
        read(disguised, layout.disguisedLength - LegacyConstants.TRAILER_LENGTH, actual, 0, actual.size)
        if (LegacyConstants.decodeMaskLengthLe(actual) != layout.maskLength) {
            throw VerificationFailure("Legacy V1 mask length trailer verification failed")
        }
    }

    private fun verifyInspectionMatches(reader: RandomAccessReader, inspection: LegacyInspection) {
        val currentLength = readerSize(reader)
        if (currentLength != inspection.disguisedLength) {
            throw VerificationFailure("Legacy V1 inspection length no longer matches the file")
        }
        val layout = layoutFor(inspection.originalLength, inspection.maskLength)
        if (
            layout.savedHeadLength != inspection.savedHeadLength ||
            layout.tailStart != inspection.tailStart ||
            layout.disguisedLength != inspection.disguisedLength
        ) {
            throw InvalidLegacyFormat("Legacy V1 inspection fields are inconsistent")
        }
        verifyTrailer(reader, layout)
    }

    private fun recognizeMask(reader: RandomAccessReader, maskLength: Int): BuiltInMask? {
        for (definition in LegacyConstants.builtInMasks()) {
            if (definition.length != maskLength) continue
            val fixedBytes = definition.fixedBytes
            if (fixedBytes != null) {
                val actual = ByteArray(fixedBytes.size)
                read(reader, 0, actual, 0, actual.size)
                if (actual.contentEquals(fixedBytes)) return definition.kind
            } else if (sha256Range(reader, 0, maskLength.toLong()) == definition.sha256) {
                return definition.kind
            }
        }
        return null
    }

    private fun maskLength(maskReader: RandomAccessReader): Int {
        val value = readerSize(maskReader)
        validateMaskLength(value)
        return value.toInt()
    }

    private fun validateMaskLength(value: Long) {
        if (value < 1 || value >= LegacyConstants.MAX_MASK_LENGTH_EXCLUSIVE.toLong()) {
            throw InvalidMaskLength(value)
        }
    }

    private fun readerSize(reader: RandomAccessReader): Long = try {
        reader.size.also { if (it < 0) throw InvalidLegacyFormat("Negative reader size") }
    } catch (error: LegacyException) {
        throw error
    } catch (error: Throwable) {
        throw ReadFailure("Unable to obtain reader size", error)
    }

    private fun read(reader: RandomAccessReader, offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
        if (offset < 0 || targetOffset < 0 || length < 0 || targetOffset + length > target.size) {
            throw ReadFailure("Invalid Legacy V1 read range")
        }
        try {
            reader.readFullyAt(offset, target, targetOffset, length)
        } catch (error: LegacyException) {
            throw error
        } catch (error: Throwable) {
            throw ReadFailure("Legacy V1 read failed at offset $offset", error)
        }
    }

    private fun write(handle: RandomAccessFileHandle, offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
        if (offset < 0 || sourceOffset < 0 || length < 0 || sourceOffset + length > source.size) {
            throw WriteFailure("Invalid Legacy V1 write range")
        }
        try {
            handle.writeFullyAt(offset, source, sourceOffset, length)
        } catch (error: LegacyException) {
            throw error
        } catch (error: Throwable) {
            throw WriteFailure("Legacy V1 write failed at offset $offset", error)
        }
    }

    private fun write(output: SequentialOutput, source: ByteArray, offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset + length > source.size) {
            throw WriteFailure("Invalid Legacy V1 sequential write range")
        }
        try {
            output.write(source, offset, length)
        } catch (error: LegacyException) {
            throw error
        } catch (error: Throwable) {
            throw WriteFailure("Legacy V1 sequential write failed", error)
        }
    }

    private fun truncate(handle: RandomAccessFileHandle, newSize: Long) {
        try {
            handle.truncate(newSize)
        } catch (error: LegacyException) {
            throw error
        } catch (error: Throwable) {
            throw TruncateFailure("Legacy V1 truncate failed", error)
        }
    }

    private fun sync(handle: RandomAccessFileHandle) {
        try {
            handle.sync()
        } catch (error: LegacyException) {
            throw error
        } catch (error: Throwable) {
            throw WriteFailure("Legacy V1 fsync failed", error)
        }
    }

    private fun sync(output: SequentialOutput) {
        try {
            output.sync()
        } catch (error: LegacyException) {
            throw error
        } catch (error: Throwable) {
            throw WriteFailure("Legacy V1 output fsync failed", error)
        }
    }

    private fun reverse(buffer: ByteArray, length: Int) {
        var left = 0
        var right = length - 1
        while (left < right) {
            val value = buffer[left]
            buffer[left] = buffer[right]
            buffer[right] = value
            left++
            right--
        }
    }

    private fun sameBytes(first: ByteArray, second: ByteArray, length: Int): Boolean {
        for (index in 0 until length) if (first[index] != second[index]) return false
        return true
    }

    private fun checkedAdd(left: Long, right: Long): Long {
        if (right > 0 && left > Long.MAX_VALUE - right) throw LengthOverflow("Legacy V1 length overflow")
        if (right < 0 && left < Long.MIN_VALUE - right) throw LengthOverflow("Legacy V1 length overflow")
        return left + right
    }

    private fun checkedSubtract(left: Long, right: Long): Long {
        if (right == Long.MIN_VALUE) throw LengthOverflow("Legacy V1 length overflow")
        return checkedAdd(left, -right)
    }
}
