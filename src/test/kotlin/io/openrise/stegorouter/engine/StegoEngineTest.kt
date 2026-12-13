package io.openrise.stegorouter.engine

import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.crypto.KdfParameters
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class StegoEngineTest {
    private val engine = StegoEngine(kdfParameters = KdfParameters(memoryKiB = 1024, iterations = 1, parallelism = 1))

    @Test
    fun `embed, inspectCapacity, and extract round trip on PNG`(
        @TempDir tempDir: File
    ) {
        val carrierFile = writeTestPng(File(tempDir, "cover.png"))
        val outputFile = File(tempDir, "cover_stego.png")
        val extractedFile = File(tempDir, "secret.txt")
        val secret = "Engine round-trip secret!".toByteArray()

        val capacity = engine.inspectCapacity(carrierFile)
        assertThat(capacity).isInstanceOf(StegoResult.Success::class.java)
        val report = (capacity as StegoResult.Success).value
        assertThat(report.fileType).isEqualTo(FileType.PNG)
        assertThat(report.usableBytes).isGreaterThan(500L)

        val embedResult = engine.embed(carrierFile, secret, "pass123".toCharArray(), outputFile)
        assertThat(embedResult).isInstanceOf(StegoResult.Success::class.java)
        assertThat(outputFile).exists()

        val extractResult = engine.extract(outputFile, "pass123".toCharArray(), extractedFile)
        assertThat(extractResult).isInstanceOf(StegoResult.Success::class.java)
        assertThat(extractedFile.readBytes()).isEqualTo(secret)
    }

    @Test
    fun `extensionless carrier default output name has no trailing dot`(
        @TempDir tempDir: File
    ) {
        val elfFile = File(tempDir, "mybinary")
        val elf =
            ByteArray(128).apply {
                this[0] = 0x7F
                this[1] = 0x45
                this[2] = 0x4C
                this[3] = 0x46
                this[4] = 2
                this[5] = 1
                this[6] = 1
            }
        elfFile.writeBytes(elf)

        val defaultOut = StegoEngine.defaultEmbeddedOutputFile(elfFile)
        assertThat(defaultOut.name).isEqualTo("mybinary_stego")
        assertThat(defaultOut.name).doesNotEndWith(".")

        val embed = engine.embed(elfFile, "elf-payload".toByteArray(), "pw".toCharArray(), defaultOut)
        assertThat(embed).isInstanceOf(StegoResult.Success::class.java)
    }

    @Test
    fun `overwrite protection blocks without force and allows with force`(
        @TempDir tempDir: File
    ) {
        val carrierFile = writeTestPng(File(tempDir, "cover.png"))
        val outputFile = File(tempDir, "existing.png").apply { writeText("keep-me") }

        val blocked = engine.embed(carrierFile, "hello".toByteArray(), "pw".toCharArray(), outputFile, forceOverwrite = false)
        assertThat(blocked).isInstanceOf(StegoResult.Failure::class.java)
        assertThat((blocked as StegoResult.Failure).error).isInstanceOf(StegoError.OutputAlreadyExists::class.java)
        assertThat(outputFile.readText()).isEqualTo("keep-me")

        val forced = engine.embed(carrierFile, "hello".toByteArray(), "pw".toCharArray(), outputFile, forceOverwrite = true)
        assertThat(forced).isInstanceOf(StegoResult.Success::class.java)
    }

    @Test
    fun `errors map cleanly to sealed StegoError types`(
        @TempDir tempDir: File
    ) {
        val missing = File(tempDir, "missing.png")
        assertThat((engine.inspectCapacity(missing) as StegoResult.Failure).error)
            .isInstanceOf(StegoError.FileNotFound::class.java)

        assertThat((engine.inspectCapacity(tempDir) as StegoResult.Failure).error)
            .isInstanceOf(StegoError.NotAFile::class.java)

        val unknown = File(tempDir, "notes.txt").apply { writeText("plain text file") }
        assertThat((engine.inspectCapacity(unknown) as StegoResult.Failure).error)
            .isInstanceOf(StegoError.UnsupportedCarrier::class.java)

        val carrierFile = writeTestPng(File(tempDir, "tiny.png"), size = 12)
        val tooLarge = ByteArray(4096) { it.toByte() }
        val capFailure = engine.embed(carrierFile, tooLarge, "pw".toCharArray(), File(tempDir, "out.png"))
        assertThat((capFailure as StegoResult.Failure).error).isInstanceOf(StegoError.CapacityExceeded::class.java)

        val cover = writeTestPng(File(tempDir, "cover.png"))
        val stego = File(tempDir, "stego.png")
        engine.embed(cover, "secret".toByteArray(), "right".toCharArray(), stego)
        val authFailure = engine.extract(stego, "wrong".toCharArray(), File(tempDir, "out.bin"))
        assertThat((authFailure as StegoResult.Failure).error).isInstanceOf(StegoError.AuthenticationFailed::class.java)
    }

    @Test
    fun `resolveOutputFile rejects path traversal and accepts clean filenames`(
        @TempDir tempDir: File
    ) {
        val traversalCases = listOf("../escape.png", "..\\escape.png", "sub/file.png", ".", "..", "   ")
        for (badName in traversalCases) {
            val result = StegoEngine.resolveOutputFile(tempDir, badName)
            assertThat(result).isInstanceOf(StegoResult.Failure::class.java)
        }

        val ok = StegoEngine.resolveOutputFile(tempDir, "safe_stego.png")
        assertThat(ok).isInstanceOf(StegoResult.Success::class.java)
        assertThat((ok as StegoResult.Success).value.parentFile).isEqualTo(tempDir.canonicalFile)
    }

    private fun writeTestPng(
        file: File,
        size: Int = 48
    ): File {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until size) {
            for (x in 0 until size) {
                image.setRGB(x, y, ((x * 5) shl 16) or ((y * 5) shl 8) or 42)
            }
        }
        ImageIO.write(image, "png", file)
        return file
    }
}
