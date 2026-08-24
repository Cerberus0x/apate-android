package com.apate.android.core

import java.io.Closeable

/** Android-free random-access contracts used by the Legacy V1 codec. */
interface RandomAccessReader : Closeable {
    val size: Long

    /** Fills exactly [length] bytes or throws a typed failure. */
    fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int)
}

interface RandomAccessFileHandle : RandomAccessReader {
    /** Writes exactly [length] bytes or throws a typed failure. */
    fun writeFullyAt(offset: Long, source: ByteArray, sourceOffset: Int, length: Int)

    fun truncate(newSize: Long)

    fun sync()
}

interface SequentialOutput : Closeable {
    /** Writes exactly [length] bytes or throws a typed failure. */
    fun write(source: ByteArray, offset: Int, length: Int)

    fun sync()
}
