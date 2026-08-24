package com.apate.android.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class RealFixtureCompatibilityTest {
    @Test
    fun `externally supplied Windows disguised video restores to declared hash`() {
        val inputPath = System.getProperty("apate.real.input")
        val expectedHash = System.getProperty("apate.real.expectedSha256")
        val expectedSize = System.getProperty("apate.real.expectedSize")
        assumeTrue(!inputPath.isNullOrBlank() && !expectedHash.isNullOrBlank() && !expectedSize.isNullOrBlank())

        val input = File(inputPath!!)
        assumeTrue(input.isFile)
        val outputDirectory = File("build/real-fixture").apply { mkdirs() }
        val restored = File(outputDirectory, "restored.bin")
        restored.delete()
        try {
            FileRandomAccessReader(input).use { reader ->
                val inspection = LegacyApateCodec().inspect(reader)
                FileSequentialOutput(restored).use { output ->
                    LegacyApateCodec().revealTo(reader, inspection, output)
                }
            }
            assertEquals(expectedSize!!.toLong(), restored.length())
            assertEquals(expectedHash!!.lowercase(), sha256(restored))
        } finally {
            restored.delete()
        }
    }
}
