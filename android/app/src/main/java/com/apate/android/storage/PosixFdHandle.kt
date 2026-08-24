package com.apate.android.storage

import android.content.res.AssetFileDescriptor
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import com.apate.android.core.LengthOverflow
import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.UnexpectedEof
import com.apate.android.core.WriteFailure
import java.io.Closeable
import java.io.FileDescriptor

/** Single-owner PFD adapter. All reads and writes use positional POSIX calls. */
class PosixFdHandle private constructor(
    private val fileDescriptor: FileDescriptor,
    private val owner: Closeable,
    private val baseOffset: Long = 0,
    private val fixedLength: Long? = null,
) : RandomAccessFileHandle {
    private var closed = false

    override val size: Long
        get() = try {
            fixedLength ?: (Os.fstat(fileDescriptor).st_size - baseOffset).also {
                if (it < 0) throw PosixOperationException("fstat", null, IllegalStateException("Negative size"))
            }
        } catch (error: PosixOperationException) {
            throw error
        } catch (error: ErrnoException) {
            throw posixFailure("fstat", error)
        }

    override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
        validateRange(offset, target.size, targetOffset, length)
        requireWithinBound(offset, length)
        var completed = 0
        while (completed < length) {
            val count = try {
                Os.pread(
                    fileDescriptor,
                    target,
                    targetOffset + completed,
                    length - completed,
                    checkedAdd(baseOffset, offset + completed),
                )
            } catch (error: ErrnoException) {
                throw posixFailure("pread", error)
            }
            if (count <= 0) throw UnexpectedEof(offset + completed, length - completed)
            completed += count
        }
    }

    override fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
        if (fixedLength != null || baseOffset != 0L) {
            throw WriteFailure("Attempted to write through a bounded read-only descriptor")
        }
        validateRange(offset, source.size, sourceOffset, length)
        var completed = 0
        while (completed < length) {
            val count = try {
                Os.pwrite(
                    fileDescriptor,
                    source,
                    sourceOffset + completed,
                    length - completed,
                    offset + completed,
                )
            } catch (error: ErrnoException) {
                throw posixFailure("pwrite", error)
            }
            if (count <= 0) throw WriteFailure("POSIX pwrite completed zero bytes")
            completed += count
        }
    }

    override fun truncate(newSize: Long) {
        if (newSize < 0 || fixedLength != null || baseOffset != 0L) {
            throw WriteFailure("Attempted to truncate a bounded read-only descriptor")
        }
        try {
            Os.ftruncate(fileDescriptor, newSize)
        } catch (error: ErrnoException) {
            throw posixFailure("ftruncate", error)
        }
    }

    override fun sync() {
        try {
            Os.fsync(fileDescriptor)
        } catch (error: ErrnoException) {
            throw posixFailure("fsync", error)
        }
    }

    override fun close() {
        if (!closed) {
            closed = true
            owner.close()
        }
    }

    private fun validateRange(offset: Long, sourceSize: Int, sourceOffset: Int, length: Int) {
        if (offset < 0 || sourceOffset < 0 || length < 0 || sourceOffset > sourceSize - length) {
            throw IllegalArgumentException("Invalid positional I/O range")
        }
    }

    private fun requireWithinBound(offset: Long, length: Int) {
        val bound = fixedLength ?: return
        if (offset > bound || length.toLong() > bound - offset) {
            throw UnexpectedEof(offset, length)
        }
    }

    private fun checkedAdd(left: Long, right: Long): Long {
        if (right > 0 && left > Long.MAX_VALUE - right) throw LengthOverflow("PFD offset overflow")
        return left + right
    }

    private fun posixFailure(operation: String, error: ErrnoException): PosixOperationException =
        PosixOperationException(operation, error.errno, error)

    companion object {
        fun fromParcelFileDescriptor(parcelFileDescriptor: ParcelFileDescriptor): PosixFdHandle =
            PosixFdHandle(parcelFileDescriptor.fileDescriptor, parcelFileDescriptor)

        fun fromAssetFileDescriptor(assetFileDescriptor: AssetFileDescriptor): PosixFdHandle {
            val length = assetFileDescriptor.length
            require(length >= 0) { "One-key asset must have a fixed length" }
            return PosixFdHandle(
                fileDescriptor = assetFileDescriptor.parcelFileDescriptor.fileDescriptor,
                owner = assetFileDescriptor,
                baseOffset = assetFileDescriptor.startOffset,
                fixedLength = length,
            )
        }
    }
}

class PfdSequentialOutput(parcelFileDescriptor: ParcelFileDescriptor) : com.apate.android.core.SequentialOutput {
    private val stream = ParcelFileDescriptor.AutoCloseOutputStream(parcelFileDescriptor)
    var syncWasUnavailable: Boolean = false
        private set

    override fun write(source: ByteArray, offset: Int, length: Int) {
        stream.write(source, offset, length)
    }

    override fun sync() {
        try {
            stream.fd.sync()
        } catch (_: java.io.IOException) {
            // Pipes can reject fsync. The coordinator must close and fully re-open/verify before success.
            syncWasUnavailable = true
        }
    }

    override fun close() = stream.close()
}
