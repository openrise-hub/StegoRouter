package io.openrise.stegorouter.ui

import io.openrise.stegorouter.crypto.KdfParameters
import io.openrise.stegorouter.engine.StegoEngine
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import javax.imageio.ImageIO

class StegoRouterAppCliTest {
    private val fastEngine = StegoEngine(kdfParameters = KdfParameters(memoryKiB = 1024, iterations = 1, parallelism = 1))

    private data class CliRun(
        val exitCode: Int,
        val stdout: String,
        val stderr: String
    )

    private fun executeCli(
        args: Array<String>,
        stdinText: String = "",
        consolePassword: CharArray? = null
    ): CliRun {
        val outBuf = ByteArrayOutputStream()
        val errBuf = ByteArrayOutputStream()
        val app =
            StegoRouterApp(
                engine = fastEngine,
                stdin = ByteArrayInputStream(stdinText.toByteArray(Charsets.UTF_8)),
                stdout = PrintStream(outBuf, true, Charsets.UTF_8),
                stderr = PrintStream(errBuf, true, Charsets.UTF_8),
                consolePasswordReader = { consolePassword?.copyOf() }
            )
        val exitCode = CommandLine(app).execute(*args)
        return CliRun(
            exitCode = exitCode,
            stdout = outBuf.toString(Charsets.UTF_8),
            stderr = errBuf.toString(Charsets.UTF_8)
        )
    }

    @Test
    fun `capacity command reports format and usable bytes`(
        @TempDir tempDir: File
    ) {
        val png = writeTestPng(File(tempDir, "cover.png"))
        val run = executeCli(arrayOf("--capacity", "-f", png.absolutePath))

        assertThat(run.exitCode).isEqualTo(0)
        assertThat(run.stdout).contains("cover.png: PNG")
        assertThat(run.stdout).contains("bytes usable")
    }

    @Test
    fun `embed and extract honor output flag and password-stdin without guessing payload files`(
        @TempDir tempDir: File
    ) {
        val png = writeTestPng(File(tempDir, "cover.png"))
        val localFileWithSameName = File(tempDir, "literal-name.txt").apply { writeText("DO NOT EXFILTRATE") }
        val stego = File(tempDir, "stego.png")
        val extracted = File(tempDir, "recovered.txt")

        val embed =
            executeCli(
                args =
                    arrayOf(
                        "--embed",
                        "-f",
                        png.absolutePath,
                        "--payload-text",
                        localFileWithSameName.absolutePath,
                        "--password-stdin",
                        "-o",
                        stego.absolutePath
                    ),
                stdinText = "cli-secret-pass\n"
            )
        assertThat(embed.exitCode).isEqualTo(0)
        assertThat(stego).exists()

        val extract =
            executeCli(
                args =
                    arrayOf(
                        "--extract",
                        "-f",
                        stego.absolutePath,
                        "--password-stdin",
                        "-o",
                        extracted.absolutePath
                    ),
                stdinText = "cli-secret-pass\n"
            )
        assertThat(extract.exitCode).isEqualTo(0)
        assertThat(extracted.readText()).isEqualTo(localFileWithSameName.absolutePath)
    }

    @Test
    fun `payload-file, password-file, console prompt, and overwrite force work cleanly`(
        @TempDir tempDir: File
    ) {
        val png = writeTestPng(File(tempDir, "cover.png"))
        val payloadFile = File(tempDir, "payload.bin").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6)) }
        val pwFile = File(tempDir, "pw.txt").apply { writeText("file-password\n") }
        val stego = File(tempDir, "out.png")
        val extracted = File(tempDir, "out.bin")

        val embed =
            executeCli(
                args =
                    arrayOf(
                        "-e",
                        "-f",
                        png.absolutePath,
                        "--payload-file",
                        payloadFile.absolutePath,
                        "--password-file",
                        pwFile.absolutePath,
                        "-o",
                        stego.absolutePath
                    )
            )
        assertThat(embed.exitCode).isEqualTo(0)

        val overwriteBlocked =
            executeCli(
                args =
                    arrayOf(
                        "-e",
                        "-f",
                        png.absolutePath,
                        "--payload-file",
                        payloadFile.absolutePath,
                        "--password-file",
                        pwFile.absolutePath,
                        "-o",
                        stego.absolutePath
                    )
            )
        assertThat(overwriteBlocked.exitCode).isEqualTo(1)
        assertThat(overwriteBlocked.stderr).contains("--force")

        val overwriteAllowed =
            executeCli(
                args =
                    arrayOf(
                        "-e",
                        "-f",
                        png.absolutePath,
                        "--payload-file",
                        payloadFile.absolutePath,
                        "--password-file",
                        pwFile.absolutePath,
                        "-o",
                        stego.absolutePath,
                        "--force"
                    )
            )
        assertThat(overwriteAllowed.exitCode).isEqualTo(0)

        val extractViaPrompt =
            executeCli(
                args = arrayOf("-x", "-f", stego.absolutePath, "-o", extracted.absolutePath),
                consolePassword = "file-password".toCharArray()
            )
        assertThat(extractViaPrompt.exitCode).isEqualTo(0)
        assertThat(extracted.readBytes()).isEqualTo(payloadFile.readBytes())
    }

    @Test
    fun `batch mode processes multiple files for embed, extract, and capacity`(
        @TempDir tempDir: File
    ) {
        val png1 = writeTestPng(File(tempDir, "a.png"))
        val png2 = writeTestPng(File(tempDir, "b.png"))
        val embeddedDir = File(tempDir, "embedded")
        val extractedDir = File(tempDir, "extracted")

        val capRun = executeCli(arrayOf("--capacity", "--batch", png1.absolutePath, png2.absolutePath))
        assertThat(capRun.exitCode).isEqualTo(0)
        assertThat(capRun.stdout).contains("a.png: PNG").contains("b.png: PNG")

        val embedRun =
            executeCli(
                args =
                    arrayOf(
                        "--embed",
                        "--batch",
                        png1.absolutePath,
                        png2.absolutePath,
                        "--payload-text",
                        "batch-secret",
                        "--password-stdin",
                        "--output-dir",
                        embeddedDir.absolutePath
                    ),
                stdinText = "batch-pw\n"
            )
        assertThat(embedRun.exitCode).isEqualTo(0)
        val out1 = File(embeddedDir, "a_stego.png")
        val out2 = File(embeddedDir, "b_stego.png")
        assertThat(out1).exists()
        assertThat(out2).exists()

        val extractRun =
            executeCli(
                args =
                    arrayOf(
                        "--extract",
                        "--batch",
                        out1.absolutePath,
                        out2.absolutePath,
                        "--password-stdin",
                        "--output-dir",
                        extractedDir.absolutePath
                    ),
                stdinText = "batch-pw\n"
            )
        assertThat(extractRun.exitCode).isEqualTo(0)
        assertThat(File(extractedDir, "a_stego_extracted.bin").readText()).isEqualTo("batch-secret")
        assertThat(File(extractedDir, "b_stego_extracted.bin").readText()).isEqualTo("batch-secret")
    }

    @Test
    fun `reject conflicting CLI options`(
        @TempDir tempDir: File
    ) {
        val png = writeTestPng(File(tempDir, "cover.png"))

        val bothModes = executeCli(arrayOf("--embed", "--extract", "-f", png.absolutePath))
        assertThat(bothModes.exitCode).isEqualTo(1)

        val bothPayloads =
            executeCli(
                arrayOf(
                    "--embed",
                    "-f",
                    png.absolutePath,
                    "--payload-text",
                    "hi",
                    "--payload-file",
                    png.absolutePath,
                    "--password-stdin"
                ),
                stdinText = "pw\n"
            )
        assertThat(bothPayloads.exitCode).isEqualTo(1)

        val batchWithSingleOutput =
            executeCli(
                arrayOf(
                    "--embed",
                    "--batch",
                    png.absolutePath,
                    png.absolutePath,
                    "--payload-text",
                    "hi",
                    "--password-stdin",
                    "-o",
                    File(tempDir, "single.png").absolutePath
                ),
                stdinText = "pw\n"
            )
        assertThat(batchWithSingleOutput.exitCode).isEqualTo(1)
    }

    private fun writeTestPng(file: File): File {
        val image = BufferedImage(48, 48, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 48) {
            for (x in 0 until 48) {
                image.setRGB(x, y, ((x * 5) shl 16) or ((y * 5) shl 8) or 90)
            }
        }
        ImageIO.write(image, "png", file)
        return file
    }
}
