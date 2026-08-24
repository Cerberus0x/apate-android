package com.apate.android.core

import java.io.File
import java.security.MessageDigest
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** Byte-level compatibility oracle for user-confirmed Windows Apate v1.4.2 synthetic outputs. */
class WindowsGoldenCompatibilityTest {
    private val codec = LegacyApateCodec()

    @Test
    fun `every Windows v1 4 2 golden reveals to its original bytes`() {
        standardCases.forEach { fixture ->
            val source = resourceBytes(fixture.sourcePath)
            val golden = resourceBytes(fixture.goldenPath)
            assertFixtureHashes(fixture, source, golden)

            val disguised = ByteArrayRandomAccessHandle(golden)
            val inspection = codec.inspect(disguised)
            assertEquals("${fixture.id} M", fixture.maskLength, inspection.maskLength)
            assertEquals("${fixture.id} N", fixture.sourceSize, inspection.originalLength)
            assertEquals("${fixture.id} L", fixture.goldenSize, inspection.disguisedLength)
            val restored = ByteArraySequentialOutput()
            codec.revealTo(disguised, inspection, restored)

            assertBytes("${fixture.id} Windows → Android reveal", source, restored.content())
            assertEquals("${fixture.id} restored SHA-256", fixture.sourceSha256, sha256(restored.content()))
        }
    }

    @Test
    fun `every Android disguise output is byte identical to its Windows v1 4 2 golden`() {
        standardCases.forEach { fixture ->
            val source = resourceBytes(fixture.sourcePath)
            val mask = maskBytes(fixture)
            val golden = resourceBytes(fixture.goldenPath)
            assertEquals("${fixture.id} mask length", fixture.maskLength, mask.size)
            assertEquals("${fixture.id} mask SHA-256", fixture.maskSha256, sha256(mask))

            val androidOutput = ByteArraySequentialOutput()
            codec.disguiseTo(
                inputReader = ByteArrayRandomAccessHandle(source),
                maskReader = ByteArrayRandomAccessHandle(mask),
                output = androidOutput,
            )

            assertBytes("${fixture.id} Android → Windows byte equality", golden, androidOutput.content())
            assertEquals("${fixture.id} Android output SHA-256", fixture.goldenSha256, sha256(androidOutput.content()))
        }
    }

    @Test
    fun `nested Windows golden is exact in both directions one layer at a time`() {
        val source = resourceBytes("sources/cases/10-nested/nested.bin")
        val intermediate = resourceBytes("outputs/cases/10-nested/nested.bin.jpg")
        val final = resourceBytes("outputs/cases/10-nested/nested.bin.jpg.exe")
        val jpg = LegacyConstants.JPG_HEADER.copyOf()
        val exe = LegacyConstants.EXE_HEADER.copyOf()

        assertEquals(4096, source.size)
        assertEquals("d67c656e01756650d77717b0839985a056ec28ffe174601d690fc407a2ceffca", sha256(source))
        assertEquals(4104, intermediate.size)
        assertEquals("5cf2a4deb0697a6629abfe1216574c97f6e88ba2b6377956c89b42f2f87cb38a", sha256(intermediate))
        assertEquals(4236, final.size)
        assertEquals("faf7cbd3f8fc770f701c044bbc02bb7bda0f7b33796dfffe855f1efa6deffcf2", sha256(final))

        val finalReader = ByteArrayRandomAccessHandle(final)
        val oneLayer = ByteArraySequentialOutput()
        codec.revealTo(finalReader, codec.inspect(finalReader), oneLayer)
        assertBytes("nested final Windows → Android one layer", intermediate, oneLayer.content())

        val intermediateReader = ByteArrayRandomAccessHandle(intermediate)
        val original = ByteArraySequentialOutput()
        codec.revealTo(intermediateReader, codec.inspect(intermediateReader), original)
        assertBytes("nested intermediate Windows → Android one layer", source, original.content())

        val androidIntermediate = ByteArraySequentialOutput()
        codec.disguiseTo(ByteArrayRandomAccessHandle(source), ByteArrayRandomAccessHandle(jpg), androidIntermediate)
        assertBytes("nested source + JPG Android → Windows", intermediate, androidIntermediate.content())

        val androidFinal = ByteArraySequentialOutput()
        codec.disguiseTo(ByteArrayRandomAccessHandle(intermediate), ByteArrayRandomAccessHandle(exe), androidFinal)
        assertBytes("nested intermediate + EXE Android → Windows", final, androidFinal.content())
    }

    private fun assertFixtureHashes(fixture: GoldenCase, source: ByteArray, golden: ByteArray) {
        assertEquals("${fixture.id} source size", fixture.sourceSize, source.size.toLong())
        assertEquals("${fixture.id} source SHA-256", fixture.sourceSha256, sha256(source))
        assertEquals("${fixture.id} golden size", fixture.goldenSize, golden.size.toLong())
        assertEquals("${fixture.id} golden SHA-256", fixture.goldenSha256, sha256(golden))
    }

    private fun maskBytes(fixture: GoldenCase): ByteArray = when {
        fixture.customMaskPath != null -> resourceBytes(fixture.customMaskPath)
        fixture.mask == BuiltInMask.ONE_KEY -> File("src/main/assets/masks/apate_v1_4_2_one_key.mp4").readBytes()
        else -> LegacyConstants.definition(requireNotNull(fixture.mask)).fixedBytes!!.copyOf()
    }

    private fun resourceBytes(relativePath: String): ByteArray = requireNotNull(
        javaClass.classLoader?.getResourceAsStream("golden/windows-v1.4.2/$relativePath"),
    ) { "Missing Windows golden resource: $relativePath" }.use { input -> input.readBytes() }

    private fun sha256(bytes: ByteArray): String =
        LegacyConstants.hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun assertBytes(label: String, expected: ByteArray, actual: ByteArray) {
        if (expected.contentEquals(actual)) return
        val shared = min(expected.size, actual.size)
        val offset = (0 until shared).firstOrNull { expected[it] != actual[it] } ?: shared
        val expectedContext = hexContext(expected, offset)
        val actualContext = hexContext(actual, offset)
        fail("$label mismatch at offset $offset; expected=$expectedContext actual=$actualContext; expectedSize=${expected.size} actualSize=${actual.size}")
    }

    private fun hexContext(bytes: ByteArray, offset: Int): String {
        val start = (offset - 8).coerceAtLeast(0)
        val end = (offset + 9).coerceAtMost(bytes.size)
        return bytes.copyOfRange(start, end).joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private data class GoldenCase(
        val id: String,
        val mask: BuiltInMask?,
        val customMaskPath: String?,
        val sourcePath: String,
        val sourceSize: Long,
        val sourceSha256: String,
        val goldenPath: String,
        val goldenSize: Long,
        val goldenSha256: String,
        val maskLength: Int,
        val maskSha256: String,
    )

    private val standardCases = listOf(
        GoldenCase("01-empty-jpg", BuiltInMask.JPG, null, "sources/cases/01-empty-jpg/empty.bin", 0, "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "outputs/cases/01-empty-jpg/empty.bin.jpg", 8, "3978e94133539075fac6c34941fff12beee19e57e370b5e1cf3ddda146aabfa5", 4, "f57139da457f21f5b0048400ddfb9e5b051fd393b43f6e371ad5a0e9987bf80e"),
        GoldenCase("02-three-jpg", BuiltInMask.JPG, null, "sources/cases/02-three-jpg/three.bin", 3, "ae4b3280e56e2faf83f414a6e3dabe9d5fbe18976544c05fed121accb85b53fc", "outputs/cases/02-three-jpg/three.bin.jpg", 11, "ef1536f30e47fa4f1926ec98718db07c3092070ddc422ff39378003439070431", 4, "f57139da457f21f5b0048400ddfb9e5b051fd393b43f6e371ad5a0e9987bf80e"),
        GoldenCase("03-four-mov", BuiltInMask.MOV, null, "sources/cases/03-four-mov/four.bin", 4, "054edec1d0211f624fed0cbca9d4f9400b0e491c43742af2c5b0abebf0c990d8", "outputs/cases/03-four-mov/four.bin.mov", 12, "f380b4b9c774a228fe4be473f095d6868156ba446b948f07cfe947a195b259bf", 4, "b57891c72c8d6a2fc1e176a1732e1b477d937d63d30255fc7fbfec73e99a08d8"),
        GoldenCase("04-thirtyone-mp4", BuiltInMask.MP4, null, "sources/cases/04-thirtyone-mp4/thirtyone.bin", 31, "4f23c2ca8c5c962e50cd31e221bfb6d0adca19111dca8e0c62598ff146dd19c4", "outputs/cases/04-thirtyone-mp4/thirtyone.bin.mp4", 67, "2148da40ae6b98317f7fc5af839c76de76809d3a1e3e372f5dd32aa550587d0a", 32, "b1c35f1e6d75af66f96c70ff2572346caa6812dee411ad1134cffb50e33fba5c"),
        GoldenCase("05-one28-exe", BuiltInMask.EXE, null, "sources/cases/05-one28-exe/one28.bin", 128, "471fb943aa23c511f6f72f8d1652d9c880cfa392ad80503120547703e56a2be5", "outputs/cases/05-one28-exe/one28.bin.exe", 260, "d593e927b045df05c6df3b0a1baea08574c6daa437d56afac3107fe37adbb766", 128, "bfdf5e72651b4ec588bd5fc6a9f17e9e0972248146bbacc10478f48d72f29b81"),
        GoldenCase("06-fourk-onekey", BuiltInMask.ONE_KEY, null, "sources/cases/06-fourk-onekey/fourk.bin", 4096, "d67c656e01756650d77717b0839985a056ec28ffe174601d690fc407a2ceffca", "outputs/cases/06-fourk-onekey/fourk.bin.mp4", 1179841, "66568821a2999559121c367a706245097b62d116f43985d047751a9b874041a0", 1175741, "2a21ca2dab1caaa34238accc403774224feec4e0b688b35db797e382c591f6d3"),
        GoldenCase("07-large-onekey", BuiltInMask.ONE_KEY, null, "sources/cases/07-large-onekey/large.bin", 1175998, "f6523de7b59e7e8ca80272d19e1d6476e97e8170f67af5f3dd09ad3b116b5997", "outputs/cases/07-large-onekey/large.bin.mp4", 2351743, "e8d08b97941438eb459b2cb4232173f2b087ad80fd3ba0ef3b4c14b36afe514a", 1175741, "2a21ca2dab1caaa34238accc403774224feec4e0b688b35db797e382c591f6d3"),
        GoldenCase("08-custom-n-gt-m", null, "sources/masks/mask.gif", "sources/cases/08-custom-n-gt-m/custom-large.bin", 257, "a2c6cad2ffa699b14538231fef914f45d30440389e6f8d79091efba836165a2b", "outputs/cases/08-custom-n-gt-m/custom-large.bin.gif", 298, "a38a2c63ccdd45c0b1a8d8c186955f99e6af48e4ad87ef7fad3c4902aa0f14c0", 37, "766845286c9b4f055b10d6499a5e7116b916df122fa0585f52f87b06133e92b2"),
        GoldenCase("09-custom-n-lt-m", null, "sources/masks/mask.webp", "sources/cases/09-custom-n-lt-m/custom-small.bin", 129, "5099c6a56203f9687f7d33f4bfdf576d31dc91f6b695ecea38b2770c87631135", "outputs/cases/09-custom-n-lt-m/custom-small.bin.webp", 646, "426cdacda9070be8fc3fcacb33dce2eba0b65d290c161e7fa5f1a5bb9a623008", 513, "46c1e717b5697a4d96c5196467a27bda50a9a4e4f8da75b7d5529374b74f2292"),
    )
}
