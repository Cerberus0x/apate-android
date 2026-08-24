package com.apate.android.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

internal open class ByteArrayRandomAccessHandle(initial: ByteArray) : RandomAccessFileHandle {
    private var bytes = initial.copyOf()
    private var logicalSize = initial.size

    override val size: Long
        get() = logicalSize.toLong()

    override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
        if (offset < 0 || targetOffset < 0 || length < 0 || offset > logicalSize - length) {
            throw UnexpectedEof(offset, length)
        }
        System.arraycopy(bytes, offset.toInt(), target, targetOffset, length)
    }

    override fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
        if (offset < 0 || sourceOffset < 0 || length < 0 || sourceOffset + length > source.size) {
            throw WriteFailure("Invalid test write")
        }
        val end = offset + length
        if (end > Int.MAX_VALUE) throw LengthOverflow("Test handle is limited to Int bytes")
        if (end > bytes.size) bytes = bytes.copyOf(end.toInt())
        System.arraycopy(source, sourceOffset, bytes, offset.toInt(), length)
        if (end > logicalSize) logicalSize = end.toInt()
    }

    override fun truncate(newSize: Long) {
        if (newSize < 0 || newSize > Int.MAX_VALUE) throw TruncateFailure("Invalid test truncate")
        if (newSize.toInt() > bytes.size) bytes = bytes.copyOf(newSize.toInt())
        logicalSize = newSize.toInt()
    }

    override fun sync() = Unit

    override fun close() = Unit

    fun content(): ByteArray = bytes.copyOf(logicalSize)
}

internal class ByteArraySequentialOutput : SequentialOutput {
    private val output = ByteArrayOutputStream()

    override fun write(source: ByteArray, offset: Int, length: Int) {
        output.write(source, offset, length)
    }

    override fun sync() = Unit

    override fun close() = Unit

    fun content(): ByteArray = output.toByteArray()
}

internal class FaultInjectingHandle(
    initial: ByteArray,
    private var failOnWrite: Int? = null,
    private var failOnTruncate: Boolean = false,
) : RandomAccessFileHandle {
    private val delegate = ByteArrayRandomAccessHandle(initial)
    private var writeCount = 0

    override val size: Long
        get() = delegate.size

    override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) =
        delegate.readFullyAt(offset, target, targetOffset, length)

    override fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int) {
        writeCount++
        if (failOnWrite == writeCount) throw WriteFailure("Injected write failure $writeCount")
        delegate.writeFullyAt(offset, source, sourceOffset, length)
    }

    override fun truncate(newSize: Long) {
        if (failOnTruncate) throw TruncateFailure("Injected truncate failure")
        delegate.truncate(newSize)
    }

    override fun sync() = Unit

    override fun close() = Unit

    fun disableFailures() {
        failOnWrite = null
        failOnTruncate = false
    }

    fun content(): ByteArray = delegate.content()
}

internal class FileRandomAccessReader(file: File) : RandomAccessReader {
    private val randomAccessFile = RandomAccessFile(file, "r")

    override val size: Long
        get() = randomAccessFile.length()

    override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
        if (offset < 0 || targetOffset < 0 || length < 0 || targetOffset + length > target.size) {
            throw ReadFailure("Invalid file reader range")
        }
        randomAccessFile.seek(offset)
        try {
            randomAccessFile.readFully(target, targetOffset, length)
        } catch (error: java.io.EOFException) {
            throw UnexpectedEof(offset, length, error)
        }
    }

    override fun close() = randomAccessFile.close()
}

internal class FileSequentialOutput(file: File) : SequentialOutput {
    private val stream = FileOutputStream(file)

    override fun write(source: ByteArray, offset: Int, length: Int) = stream.write(source, offset, length)

    override fun sync() = stream.fd.sync()

    override fun close() = stream.close()
}

internal fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    FileInputStream(file).use { input ->
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return LegacyConstants.hex(digest.digest())
}
