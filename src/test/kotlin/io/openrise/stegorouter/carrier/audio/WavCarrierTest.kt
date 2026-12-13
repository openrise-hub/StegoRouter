package io.openrise.stegorouter.carrier.audio

import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.carrier.PayloadCapacityException
import io.openrise.stegorouter.carrier.PayloadFraming
import io.openrise.stegorouter.crypto.KdfParameters
import io.openrise.stegorouter.payload.PayloadProcessor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.sound.sampled.AudioSystem

class WavCarrierTest {
    @Test
    fun `embed and extract with default config`() {
        val carrier = createMinimalWav(1000)
        val payload = "Hello, WAV!".toByteArray()
        val wavCarrier = WavCarrier()

        val embedded = wavCarrier.embed(carrier, payload)
        val extracted = wavCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `embed and extract with binary data`() {
        val carrier = createMinimalWav(1000)
        val payload = ByteArray(50) { it.toByte() }
        val wavCarrier = WavCarrier()

        val embedded = wavCarrier.embed(carrier, payload)
        val extracted = wavCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `calculate capacity returns correct value`() {
        val carrier = createMinimalWav(8000)
        val wavCarrier = WavCarrier()

        val capacity = wavCarrier.calculateCapacity(carrier)

        assertThat(capacity).isEqualTo(1000L - PayloadFraming.HEADER_SIZE)
    }

    @Test
    fun `embed throws exception when payload too large`() {
        val carrier = createMinimalWav(100)
        val payload = ByteArray(100)
        val wavCarrier = WavCarrier()

        assertThatThrownBy { wavCarrier.embed(carrier, payload) }
            .isInstanceOf(PayloadCapacityException::class.java)
    }

    @Test
    fun `embed throws exception for invalid WAV`() {
        val invalidCarrier = ByteArray(100)
        val payload = "Test".toByteArray()
        val wavCarrier = WavCarrier()

        assertThatThrownBy { wavCarrier.embed(invalidCarrier, payload) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `supported type returns WAV`() {
        val wavCarrier = WavCarrier()

        assertThat(wavCarrier.supportedType()).isEqualTo(FileType.WAV)
    }

    @Test
    fun `byte level verification - embedded data differs from original`() {
        val carrier = createMinimalWav(1000)
        val payload = "Test".toByteArray()
        val wavCarrier = WavCarrier()

        val embedded = wavCarrier.embed(carrier, payload)

        assertThat(embedded).isNotEqualTo(carrier)
    }

    @Test
    fun `embed and extract with stereo audio`() {
        val carrier = createMinimalWav(1000, numChannels = 2)
        val payload = "Stereo".toByteArray()
        val wavCarrier = WavCarrier()

        val embedded = wavCarrier.embed(carrier, payload)
        val extracted = wavCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `full encrypted payload round trip and AudioSystem validity`() {
        val carrier = createMinimalWav(4000)
        val password = "wav-secret".toCharArray()
        val secret = "Secret inside WAV!".toByteArray()
        val prepared = PayloadProcessor.prepare(secret, password, KdfParameters(1024, 1, 1))

        val wavCarrier = WavCarrier()
        val embedded = wavCarrier.embed(carrier, prepared)
        AudioSystem.getAudioInputStream(ByteArrayInputStream(embedded)).use { stream ->
            assertThat(stream.format.sampleSizeInBits).isEqualTo(16)
        }

        val extracted = wavCarrier.extract(embedded)
        val recovered = PayloadProcessor.recover(extracted, password)
        assertThat(recovered).isEqualTo(secret)
    }

    @Test
    fun `support WAV with leading odd-sized JUNK chunk before fmt`() {
        val junkPayload = "ODD".toByteArray(Charsets.US_ASCII)
        val numSamples = 2000
        val dataSize = numSamples * 2
        val baos = ByteArrayOutputStream()
        baos.write("RIFF".toByteArray(Charsets.US_ASCII))
        val fileBodySize = 4 + (8 + junkPayload.size + 1) + (8 + 16) + (8 + dataSize)
        val intBuf = ByteArray(4)
        val shortBuf = ByteArray(2)
        writeIntLE(intBuf, 0, fileBodySize)
        baos.write(intBuf)
        baos.write("WAVE".toByteArray(Charsets.US_ASCII))

        baos.write("JUNK".toByteArray(Charsets.US_ASCII))
        writeIntLE(intBuf, 0, junkPayload.size)
        baos.write(intBuf)
        baos.write(junkPayload)
        baos.write(0)

        baos.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLE(intBuf, 0, 16)
        baos.write(intBuf)
        writeShortLE(shortBuf, 0, 1)
        baos.write(shortBuf)
        writeShortLE(shortBuf, 0, 1)
        baos.write(shortBuf)
        writeIntLE(intBuf, 0, 44100)
        baos.write(intBuf)
        writeIntLE(intBuf, 0, 88200)
        baos.write(intBuf)
        writeShortLE(shortBuf, 0, 2)
        baos.write(shortBuf)
        writeShortLE(shortBuf, 0, 16)
        baos.write(shortBuf)

        baos.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLE(intBuf, 0, dataSize)
        baos.write(intBuf)
        baos.write(ByteArray(dataSize))

        val wavCarrier = WavCarrier()
        val payload = "JUNK-padded WAV".toByteArray()
        val embedded = wavCarrier.embed(baos.toByteArray(), payload)
        assertThat(wavCarrier.extract(embedded)).isEqualTo(payload)
    }

    @Test
    fun `reject oversized data chunk size on 44-byte WAV`() {
        val malicious = createMinimalWav(0)
        writeIntLE(malicious, 40, 256 * 1024 * 1024)
        val wavCarrier = WavCarrier()
        assertThatThrownBy { wavCarrier.extract(malicious) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `reject negative chunk size without infinite loop`() {
        val malicious = createMinimalWav(100)
        writeIntLE(malicious, 16, -8)
        assertThatThrownBy { WavCarrier().calculateCapacity(malicious) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `extract from unmodified WAV returns empty byte array`() {
        val carrier = createMinimalWav(1000)
        assertThat(WavCarrier().extract(carrier)).isEmpty()
    }

    private fun createMinimalWav(
        numSamples: Int,
        numChannels: Int = 1
    ): ByteArray {
        val bitsPerSample = 16
        val sampleRate = 44100
        val byteRate = sampleRate * numChannels * bitsPerSample / 8
        val blockAlign = numChannels * bitsPerSample / 8
        val dataSize = numSamples * blockAlign
        val fileSize = 44 + dataSize

        val wav = ByteArray(fileSize)

        wav[0] = 0x52
        wav[1] = 0x49
        wav[2] = 0x46
        wav[3] = 0x46
        writeIntLE(wav, 4, fileSize - 8)
        wav[8] = 0x57
        wav[9] = 0x41
        wav[10] = 0x56
        wav[11] = 0x45

        wav[12] = 0x66
        wav[13] = 0x6D
        wav[14] = 0x74
        wav[15] = 0x20
        writeIntLE(wav, 16, 16)
        writeShortLE(wav, 20, 1)
        writeShortLE(wav, 22, numChannels)
        writeIntLE(wav, 24, sampleRate)
        writeIntLE(wav, 28, byteRate)
        writeShortLE(wav, 32, blockAlign)
        writeShortLE(wav, 34, bitsPerSample)

        wav[36] = 0x64
        wav[37] = 0x61
        wav[38] = 0x74
        wav[39] = 0x61
        writeIntLE(wav, 40, dataSize)

        for (i in 44 until fileSize step 2) {
            val sample = ((i - 44) % 1000) - 500
            writeShortLE(wav, i, sample)
        }

        return wav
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
