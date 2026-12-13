package io.openrise.stegorouter.carrier.audio

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.BoundaryValidator
import io.openrise.stegorouter.carrier.CarrierAlgorithm
import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.carrier.PayloadFraming

class WavCarrier : CarrierAlgorithm {
    companion object {
        private val RIFF_MAGIC = byteArrayOf(0x52, 0x49, 0x46, 0x46)
        private val WAVE_MAGIC = byteArrayOf(0x57, 0x41, 0x56, 0x45)
        private const val MIN_WAV_SIZE = 44
        private const val PCM_AUDIO_FORMAT = 1
        private const val SUPPORTED_BITS_PER_SAMPLE = 16
        private const val BYTES_PER_SAMPLE = 2
    }

    private data class WavLayout(
        val sampleDataOffset: Int,
        val numSamples: Long
    )

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        val layout = parseAndValidateWav(carrier)
        val capacityBytes = usableCapacityBytes(layout)
        BoundaryValidator.validateCapacity(payload.size, capacityBytes, "WAV")

        val framedPayload = PayloadFraming.frame(payload)
        val result = carrier.clone()
        var sampleIndex = 0L

        for (byte in framedPayload) {
            for (bitPos in 7 downTo 0) {
                val sampleOffset = (layout.sampleDataOffset.toLong() + sampleIndex * BYTES_PER_SAMPLE).toInt()
                val bit = (byte.toInt() ushr bitPos) and 1
                val sample = BinaryCodec.readShortLE(result, sampleOffset)
                val modified = (sample and 0xFFFE) or bit
                BinaryCodec.writeShortLE(result, sampleOffset, modified)
                sampleIndex++
            }
        }

        return result
    }

    override fun extract(carrier: ByteArray): ByteArray {
        val layout = parseAndValidateWav(carrier)
        val rawCapacity = rawCapacityBytes(layout)
        if (rawCapacity < PayloadFraming.HEADER_SIZE) return ByteArray(0)

        val frameHeader = extractBytes(carrier, layout, 0, PayloadFraming.HEADER_SIZE)
        val payloadLength =
            PayloadFraming.parsePayloadLength(frameHeader, rawCapacity - PayloadFraming.HEADER_SIZE)
                ?: return ByteArray(0)

        return extractBytes(carrier, layout, PayloadFraming.HEADER_SIZE, payloadLength)
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        val layout = parseAndValidateWav(carrier)
        return usableCapacityBytes(layout)
    }

    override fun supportedType(): FileType = FileType.WAV

    private fun extractBytes(
        carrier: ByteArray,
        layout: WavLayout,
        startByteOffset: Int,
        length: Int
    ): ByteArray {
        val result = ByteArray(length)
        var sampleIndex = startByteOffset.toLong() * 8L

        for (byteIndex in 0 until length) {
            var currentByte = 0
            for (bitPos in 0 until 8) {
                val sampleOffset = (layout.sampleDataOffset.toLong() + sampleIndex * BYTES_PER_SAMPLE).toInt()
                val sample = BinaryCodec.readShortLE(carrier, sampleOffset)
                currentByte = (currentByte shl 1) or (sample and 1)
                sampleIndex++
            }
            result[byteIndex] = currentByte.toByte()
        }

        return result
    }

    private fun rawCapacityBytes(layout: WavLayout): Long = layout.numSamples / 8L

    private fun usableCapacityBytes(layout: WavLayout): Long = maxOf(0L, rawCapacityBytes(layout) - PayloadFraming.HEADER_SIZE)

    private fun parseAndValidateWav(carrier: ByteArray): WavLayout {
        require(carrier.size >= MIN_WAV_SIZE) { "Invalid WAV file" }
        require(BinaryCodec.matchesAt(carrier, 0, RIFF_MAGIC)) { "Invalid RIFF signature" }
        require(BinaryCodec.matchesAt(carrier, 8, WAVE_MAGIC)) { "Invalid WAVE signature" }

        var fmtOffset = -1
        var fmtSize = -1
        var dataOffset = -1
        var dataSize = -1
        var offset = 12L
        val totalSize = carrier.size.toLong()

        while (offset + 8L <= totalSize) {
            val chunkId = String(carrier, offset.toInt(), 4, Charsets.US_ASCII)
            val chunkSize = BinaryCodec.readIntLE(carrier, (offset + 4L).toInt())
            require(chunkSize >= 0) { "Invalid negative WAV chunk size: $chunkSize" }

            val chunkDataStart = offset + 8L
            val chunkDataEnd = chunkDataStart + chunkSize.toLong()
            require(chunkDataEnd <= totalSize) { "WAV chunk '$chunkId' exceeds file bounds" }

            if (chunkId == "fmt " && fmtOffset < 0) {
                fmtOffset = chunkDataStart.toInt()
                fmtSize = chunkSize
            } else if (chunkId == "data" && dataOffset < 0) {
                dataOffset = chunkDataStart.toInt()
                dataSize = chunkSize
            }

            offset = chunkDataEnd + (chunkSize.toLong() and 1L)
        }

        require(fmtOffset >= 0 && fmtSize >= 16) { "Valid WAV fmt chunk not found" }
        val audioFormat = BinaryCodec.readShortLE(carrier, fmtOffset)
        val numChannels = BinaryCodec.readShortLE(carrier, fmtOffset + 2)
        val bitsPerSample = BinaryCodec.readShortLE(carrier, fmtOffset + 14)

        require(audioFormat == PCM_AUDIO_FORMAT) { "Only PCM WAV supported" }
        require(numChannels >= 1) { "Invalid WAV channel count: $numChannels" }
        require(bitsPerSample == SUPPORTED_BITS_PER_SAMPLE) { "Only 16-bit WAV supported" }

        require(dataOffset >= 0 && dataSize >= 0) { "WAV data chunk not found" }
        val numSamples = dataSize.toLong() / BYTES_PER_SAMPLE.toLong()
        return WavLayout(sampleDataOffset = dataOffset, numSamples = numSamples)
    }
}
