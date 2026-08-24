package com.apate.android.storage

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PosixFdHandleInstrumentedTest {
    private lateinit var file: File

    @Before
    fun setUp() {
        file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "pfd-${System.nanoTime()}.bin")
    }

    @After
    fun tearDown() {
        file.delete()
    }

    @Test
    fun pfdHandleWritesOffsetsSyncsTruncatesAndCloses() {
        val pfd = ParcelFileDescriptor.open(
            file,
            ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE,
        )
        PosixFdHandle.fromParcelFileDescriptor(pfd).use { handle ->
            handle.writeFullyAt(3, byteArrayOf(7, 8, 9), 0, 3)
            handle.sync()
            assertEquals(6, handle.size)
            val bytes = ByteArray(3)
            handle.readFullyAt(3, bytes, 0, bytes.size)
            assertArrayEquals(byteArrayOf(7, 8, 9), bytes)
            handle.truncate(4)
            handle.sync()
            assertEquals(4, handle.size)
            assertThrows(com.apate.android.core.UnexpectedEof::class.java) {
                handle.readFullyAt(3, ByteArray(2), 0, 2)
            }
        }
    }
}
