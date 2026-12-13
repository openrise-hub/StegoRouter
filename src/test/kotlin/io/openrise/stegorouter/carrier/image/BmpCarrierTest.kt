package io.openrise.stegorouter.carrier.image

import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.carrier.PayloadCapacityException
import io.openrise.stegorouter.carrier.PayloadFraming
import io.openrise.stegorouter.config.ImageStegoConfig
import io.openrise.stegorouter.crypto.KdfParameters
import io.openrise.stegorouter.payload.PayloadProcessor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

class BmpCarrierTest {
    @Test
    fun `embed and extract with default config`() {
        val carrier = createMinimalBmp(10, 10, 24)
        val payload = "Hello, BMP!".toByteArray()
        val bmpCarrier = BmpCarrier()

        val embedded = bmpCarrier.embed(carrier, payload)
        val extracted = bmpCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `embed and extract with LSB replacement mode`() {
        val carrier = createMinimalBmp(10, 10, 24)
        val payload = "Test".toByteArray()
        val config = ImageStegoConfig(lsbMode = LsbMode.REPLACEMENT, bitsPerChannel = 1)
        val bmpCarrier = BmpCarrier(config)

        val embedded = bmpCarrier.embed(carrier, payload)
        val extracted = bmpCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `embed and extract with LSB matching mode`() {
        val carrier = createMinimalBmp(10, 10, 24)
        val payload = "Test".toByteArray()
        val config = ImageStegoConfig(lsbMode = LsbMode.MATCHING, bitsPerChannel = 1)
        val bmpCarrier = BmpCarrier(config)

        val embedded = bmpCarrier.embed(carrier, payload)
        val extracted = bmpCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `embed and extract with 2 bits per channel`() {
        val carrier = createMinimalBmp(10, 10, 24)
        val payload = "Test".toByteArray()
        val config = ImageStegoConfig(bitsPerChannel = 2)
        val bmpCarrier = BmpCarrier(config)

        val embedded = bmpCarrier.embed(carrier, payload)
        val extracted = bmpCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `embed and extract with 32-bit BMP`() {
        val carrier = createMinimalBmp(10, 10, 32)
        val payload = "Test".toByteArray()
        val bmpCarrier = BmpCarrier()

        val embedded = bmpCarrier.embed(carrier, payload)
        val extracted = bmpCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `calculate capacity returns correct value for 24-bit`() {
        val carrier = createMinimalBmp(100, 100, 24)
        val bmpCarrier = BmpCarrier()

        val capacity = bmpCarrier.calculateCapacity(carrier)

        assertThat(capacity).isEqualTo(100L * 100 * 3 / 8 - PayloadFraming.HEADER_SIZE)
    }

    @Test
    fun `calculate capacity returns correct value for 32-bit`() {
        val carrier = createMinimalBmp(100, 100, 32)
        val bmpCarrier = BmpCarrier()

        val capacity = bmpCarrier.calculateCapacity(carrier)

        assertThat(capacity).isEqualTo(100L * 100 * 4 / 8 - PayloadFraming.HEADER_SIZE)
    }

    @Test
    fun `embed throws exception when payload too large`() {
        val carrier = createMinimalBmp(2, 2, 24)
        val payload = ByteArray(100)
        val bmpCarrier = BmpCarrier()

        assertThatThrownBy { bmpCarrier.embed(carrier, payload) }
            .isInstanceOf(PayloadCapacityException::class.java)
    }

    @Test
    fun `embed throws exception for invalid BMP`() {
        val invalidCarrier = ByteArray(100)
        val payload = "Test".toByteArray()
        val bmpCarrier = BmpCarrier()

        assertThatThrownBy { bmpCarrier.embed(invalidCarrier, payload) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `supported type returns BMP`() {
        val bmpCarrier = BmpCarrier()

        assertThat(bmpCarrier.supportedType()).isEqualTo(FileType.BMP)
    }

    @Test
    fun `byte level verification - embedded data differs from original`() {
        val carrier = createMinimalBmp(10, 10, 24)
        val payload = "Test".toByteArray()
        val bmpCarrier = BmpCarrier()

        val embedded = bmpCarrier.embed(carrier, payload)

        assertThat(embedded).isNotEqualTo(carrier)
    }

    @Test
    fun `full encrypted payload round trip and ImageIO validity`() {
        val carrier = createMinimalBmp(40, 40, 24)
        val password = "bmp-secret".toCharArray()
        val secret = "Secret inside BMP!".toByteArray()
        val prepared = PayloadProcessor.prepare(secret, password, KdfParameters(1024, 1, 1))

        val bmpCarrier = BmpCarrier(ImageStegoConfig(lsbMode = LsbMode.MATCHING, bitsPerChannel = 2))
        val embedded = bmpCarrier.embed(carrier, prepared)
        val decoded = ImageIO.read(ByteArrayInputStream(embedded))
        assertThat(decoded).isNotNull()
        assertThat(decoded.width).isEqualTo(40)
        assertThat(decoded.height).isEqualTo(40)

        val extracted = bmpCarrier.extract(embedded)
        val recovered = PayloadProcessor.recover(extracted, password)
        assertThat(recovered).isEqualTo(secret)
    }

    @Test
    fun `reject Int MIN_VALUE height, 1-bpp, and truncated BMP`() {
        val bmpCarrier = BmpCarrier()

        val minHeight = createMinimalBmp(10, 10, 24)
        writeIntLE(minHeight, 22, Int.MIN_VALUE)
        assertThatThrownBy { bmpCarrier.extract(minHeight) }
            .isInstanceOf(IllegalArgumentException::class.java)

        val oneBpp = createMinimalBmp(10, 10, 24)
        writeShortLE(oneBpp, 28, 1)
        assertThatThrownBy { bmpCarrier.calculateCapacity(oneBpp) }
            .isInstanceOf(IllegalArgumentException::class.java)

        val truncated = createMinimalBmp(10, 10, 24).copyOf(60)
        assertThatThrownBy { bmpCarrier.embed(truncated, "hi".toByteArray()) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `support 32-bit BI_BITFIELDS and top-down negative height BMP`() {
        val carrier = createMinimalBmp(16, 16, 32)
        writeIntLE(carrier, 22, -16)
        writeIntLE(carrier, 30, 3)

        val payload = "bitfields-topdown".toByteArray()
        val bmpCarrier = BmpCarrier()
        val embedded = bmpCarrier.embed(carrier, payload)
        assertThat(bmpCarrier.extract(embedded)).isEqualTo(payload)
    }

    @Test
    fun `extract from unmodified BMP returns empty byte array`() {
        val carrier = createMinimalBmp(10, 10, 24)
        assertThat(BmpCarrier().extract(carrier)).isEmpty()
    }

    private fun createMinimalBmp(
        width: Int,
        height: Int,
        bitsPerPixel: Int
    ): ByteArray {
        val channels = bitsPerPixel / 8
        val rowSize = ((width * channels + 3) / 4) * 4
        val pixelDataSize = rowSize * height
        val fileSize = 54 + pixelDataSize

        val bmp = ByteArray(fileSize)

        bmp[0] = 0x42
        bmp[1] = 0x4D
        writeIntLE(bmp, 2, fileSize)
        writeIntLE(bmp, 10, 54)

        writeIntLE(bmp, 14, 40)
        writeIntLE(bmp, 18, width)
        writeIntLE(bmp, 22, height)
        writeShortLE(bmp, 26, 1)
        writeShortLE(bmp, 28, bitsPerPixel)
        writeIntLE(bmp, 30, 0)
        writeIntLE(bmp, 34, pixelDataSize)

        for (i in 54 until fileSize) {
            bmp[i] = ((i - 54) % 256).toByte()
        }

        return bmp
    }

    private fun writeIntLE(
        data: ByteArray,
        offset: Int,
        value: Int
    ) {
        data[offset] = value.toByte()
        data[offset + 1] = (value shr 8).toByte()
        data[offset + 2] = (value shr 16).toByte()
        data[offset + 3] = (value shr 24).toByte()
    }

    private fun writeShortLE(
        data: ByteArray,
        offset: Int,
        value: Int
    ) {
        data[offset] = value.toByte()
        data[offset + 1] = (value shr 8).toByte()
    }
}
