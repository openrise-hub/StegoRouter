package io.openrise.stegorouter.carrier

import io.openrise.stegorouter.carrier.archive.ZipCarrier
import io.openrise.stegorouter.carrier.audio.WavCarrier
import io.openrise.stegorouter.carrier.document.PdfCarrier
import io.openrise.stegorouter.carrier.document.SvgCarrier
import io.openrise.stegorouter.carrier.executable.ElfCarrier
import io.openrise.stegorouter.carrier.executable.ExeCarrier
import io.openrise.stegorouter.carrier.image.BmpCarrier
import io.openrise.stegorouter.carrier.image.PngCarrier
import io.openrise.stegorouter.crypto.KdfParameters
import io.openrise.stegorouter.payload.PayloadProcessor
import io.openrise.stegorouter.validation.MagicByteValidator
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO

class AllCarriersRoundTripTest {
    private val fastParams = KdfParameters(memoryKiB = 1024, iterations = 1, parallelism = 1)

    @Test
    fun `every carrier completes full PayloadProcessor round trip byte for byte`() {
        val secret = "Top-secret binary payload \u0000\u0001\u00FF!".toByteArray()
        val password = "all-carriers-pass".toCharArray()
        val prepared = PayloadProcessor.prepare(secret, password, fastParams)

        val fixtures: List<Pair<CarrierAlgorithm, ByteArray>> =
            listOf(
                PngCarrier() to createPng(),
                BmpCarrier() to createBmp(),
                WavCarrier() to createWav(),
                ZipCarrier() to createZip(),
                PdfCarrier() to createPdf(),
                SvgCarrier() to createSvg(),
                ExeCarrier() to createExe(),
                ElfCarrier() to createElf()
            )

        for ((carrier, bytes) in fixtures) {
            assertThat(MagicByteValidator.validate(bytes)).isEqualTo(carrier.supportedType())
            val embedded = carrier.embed(bytes, prepared)
            assertThat(MagicByteValidator.validate(embedded)).isEqualTo(carrier.supportedType())
            val extracted = carrier.extract(embedded)
            val recovered = PayloadProcessor.recover(extracted, password)
            assertThat(recovered).`as`("Round-trip for ${carrier.supportedType()}").isEqualTo(secret)
        }
    }

    private fun createPng(): ByteArray {
        val image = BufferedImage(48, 48, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 48) {
            for (x in 0 until 48) {
                image.setRGB(x, y, ((x * 5) shl 16) or ((y * 5) shl 8) or 80)
            }
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    private fun createBmp(): ByteArray {
        val width = 48
        val height = 48
        val rowSize = ((width * 3 + 3) / 4) * 4
        val pixelSize = rowSize * height
        val fileSize = 54 + pixelSize
        val bmp = ByteArray(fileSize)
        bmp[0] = 0x42
        bmp[1] = 0x4D
        BinaryCodec.writeIntLE(bmp, 2, fileSize)
        BinaryCodec.writeIntLE(bmp, 10, 54)
        BinaryCodec.writeIntLE(bmp, 14, 40)
        BinaryCodec.writeIntLE(bmp, 18, width)
        BinaryCodec.writeIntLE(bmp, 22, height)
        BinaryCodec.writeShortLE(bmp, 26, 1)
        BinaryCodec.writeShortLE(bmp, 28, 24)
        BinaryCodec.writeIntLE(bmp, 30, 0)
        BinaryCodec.writeIntLE(bmp, 34, pixelSize)
        return bmp
    }

    private fun createWav(): ByteArray {
        val samples = 4000
        val dataSize = samples * 2
        val fileSize = 44 + dataSize
        val wav = ByteArray(fileSize)
        System.arraycopy("RIFF".toByteArray(Charsets.US_ASCII), 0, wav, 0, 4)
        BinaryCodec.writeIntLE(wav, 4, fileSize - 8)
        System.arraycopy("WAVE".toByteArray(Charsets.US_ASCII), 0, wav, 8, 4)
        System.arraycopy("fmt ".toByteArray(Charsets.US_ASCII), 0, wav, 12, 4)
        BinaryCodec.writeIntLE(wav, 16, 16)
        BinaryCodec.writeShortLE(wav, 20, 1)
        BinaryCodec.writeShortLE(wav, 22, 1)
        BinaryCodec.writeIntLE(wav, 24, 44100)
        BinaryCodec.writeIntLE(wav, 28, 88200)
        BinaryCodec.writeShortLE(wav, 32, 2)
        BinaryCodec.writeShortLE(wav, 34, 16)
        System.arraycopy("data".toByteArray(Charsets.US_ASCII), 0, wav, 36, 4)
        BinaryCodec.writeIntLE(wav, 40, dataSize)
        return wav
    }

    private fun createZip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("hello.txt"))
            zos.write("archive body".toByteArray())
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    private fun createPdf(): ByteArray {
        val pdf = StringBuilder()
        pdf.append("%PDF-1.4\n")
        pdf.append("1 0 obj\n")
        pdf.append("<< /Type /Catalog /Pages 2 0 R >>\n")
        pdf.append("endobj\n")
        pdf.append("2 0 obj\n")
        pdf.append("<< /Type /Pages /Kids [] /Count 0 >>\n")
        pdf.append("endobj\n")
        val xrefPos = pdf.length
        pdf.append("xref\n")
        pdf.append("0 3\n")
        pdf.append("0000000000 65535 f \n")
        pdf.append("0000000009 00000 n \n")
        pdf.append("0000000058 00000 n \n")
        pdf.append("trailer\n")
        pdf.append("<< /Size 3 /Root 1 0 R >>\n")
        pdf.append("startxref\n")
        pdf.append(xrefPos).append('\n')
        pdf.append("%%EOF\n")
        return pdf.toString().toByteArray(Charsets.ISO_8859_1)
    }

    private fun createSvg(): ByteArray =
        """<?xml version="1.0"?>
<svg xmlns="http://www.w3.org/2000/svg" width="100" height="100">
  <rect x="10" y="10" width="80" height="80" fill="blue"/>
</svg>""".toByteArray(Charsets.UTF_8)

    private fun createExe(): ByteArray {
        val exe = ByteArray(128)
        exe[0] = 0x4D
        exe[1] = 0x5A
        BinaryCodec.writeIntLE(exe, 60, 64)
        exe[64] = 0x50
        exe[65] = 0x45
        exe[66] = 0x00
        exe[67] = 0x00
        return exe
    }

    private fun createElf(): ByteArray {
        val elf = ByteArray(128)
        elf[0] = 0x7F
        elf[1] = 0x45
        elf[2] = 0x4C
        elf[3] = 0x46
        elf[4] = 2
        elf[5] = 1
        elf[6] = 1
        return elf
    }
}
