package io.openrise.stegorouter.carrier.image

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.BoundaryValidator
import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.carrier.PayloadFraming
import io.openrise.stegorouter.config.ImageStegoConfig
import kotlin.math.abs

class BmpCarrier(
    config: ImageStegoConfig = ImageStegoConfig()
) : ImageCarrierAlgorithm(config) {
    companion object {
        private val BMP_SIGNATURE = byteArrayOf(0x42, 0x4D)
        private const val MIN_BMP_HEADER_SIZE = 54
        private const val COMPRESSION_BI_RGB = 0
        private const val COMPRESSION_BI_BITFIELDS = 3
    }

    private data class BmpHeader(
        val pixelOffset: Int,
        val width: Long,
        val height: Long,
        val topDown: Boolean,
        val channels: Int,
        val rowDataBytes: Long,
        val rowStride: Long
    )

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        val header = parseAndValidateHeader(carrier)
        val capacityBytes = usableCapacityBytes(header)
        BoundaryValidator.validateCapacity(payload.size, capacityBytes, "BMP")

        val framedPayload = PayloadFraming.frame(payload)
        val result = carrier.clone()
        val bitsPerChannel = config.bitsPerChannel.toLong()
        var bitIndex = 0L

        for (byte in framedPayload) {
            for (bitPos in 7 downTo 0) {
                val pixelIndex = bitIndex / bitsPerChannel
                val channelBit = (bitIndex % bitsPerChannel).toInt()
                val offset = pixelByteOffset(header, pixelIndex)
                val bit = (byte.toInt() ushr bitPos) and 1
                result[offset] = modifyPixelValue(result[offset], bit, channelBit)
                bitIndex++
            }
        }

        return result
    }

    override fun extract(carrier: ByteArray): ByteArray {
        val header = parseAndValidateHeader(carrier)
        val rawCapacity = rawCapacityBytes(header)
        if (rawCapacity < PayloadFraming.HEADER_SIZE) return ByteArray(0)

        val frameHeader = extractBytes(carrier, header, 0, PayloadFraming.HEADER_SIZE)
        val payloadLength =
            PayloadFraming.parsePayloadLength(frameHeader, rawCapacity - PayloadFraming.HEADER_SIZE)
                ?: return ByteArray(0)

        return extractBytes(carrier, header, PayloadFraming.HEADER_SIZE, payloadLength)
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        val header = parseAndValidateHeader(carrier)
        return usableCapacityBytes(header)
    }

    override fun supportedType(): FileType = FileType.BMP

    private fun extractBytes(
        carrier: ByteArray,
        header: BmpHeader,
        startByteOffset: Int,
        length: Int
    ): ByteArray {
        val result = ByteArray(length)
        val bitsPerChannel = config.bitsPerChannel.toLong()
        var bitIndex = startByteOffset.toLong() * 8L

        for (byteIndex in 0 until length) {
            var currentByte = 0
            for (bitPos in 0 until 8) {
                val pixelIndex = bitIndex / bitsPerChannel
                val channelBit = (bitIndex % bitsPerChannel).toInt()
                val offset = pixelByteOffset(header, pixelIndex)
                val bit = extractBit(carrier[offset], channelBit)
                currentByte = (currentByte shl 1) or bit
                bitIndex++
            }
            result[byteIndex] = currentByte.toByte()
        }

        return result
    }

    private fun pixelByteOffset(
        header: BmpHeader,
        pixelByteIndex: Long
    ): Int {
        val row = pixelByteIndex / header.rowDataBytes
        val col = pixelByteIndex % header.rowDataBytes
        val yOffset = if (header.topDown) row else header.height - 1L - row
        return (header.pixelOffset.toLong() + yOffset * header.rowStride + col).toInt()
    }

    private fun rawCapacityBytes(header: BmpHeader): Long = calculateCapacityBits(header.width, header.height, header.channels) / 8L

    private fun usableCapacityBytes(header: BmpHeader): Long = maxOf(0L, rawCapacityBytes(header) - PayloadFraming.HEADER_SIZE)

    private fun parseAndValidateHeader(carrier: ByteArray): BmpHeader {
        require(carrier.size >= MIN_BMP_HEADER_SIZE) { "Invalid BMP file" }
        require(BinaryCodec.matchesAt(carrier, 0, BMP_SIGNATURE)) { "Invalid BMP signature" }

        val pixelOffset = BinaryCodec.readIntLE(carrier, 10)
        val dibHeaderSize = BinaryCodec.readIntLE(carrier, 14)
        val width = BinaryCodec.readIntLE(carrier, 18)
        val rawHeight = BinaryCodec.readIntLE(carrier, 22)
        val bitsPerPixel = BinaryCodec.readShortLE(carrier, 28)
        val compression = BinaryCodec.readIntLE(carrier, 30)

        require(dibHeaderSize >= 40) { "Unsupported BMP DIB header size: $dibHeaderSize" }
        require(width > 0) { "Invalid BMP width: $width" }
        require(rawHeight != 0 && rawHeight != Int.MIN_VALUE) { "Invalid BMP height: $rawHeight" }
        require(bitsPerPixel == 24 || bitsPerPixel == 32) { "Only 24/32-bit BMP supported" }

        val validCompression =
            compression == COMPRESSION_BI_RGB ||
                (bitsPerPixel == 32 && compression == COMPRESSION_BI_BITFIELDS)
        require(validCompression) { "Unsupported BMP compression: $compression" }

        val channels = bitsPerPixel / 8
        val absHeight = abs(rawHeight.toLong())
        val rowDataBytes = width.toLong() * channels.toLong()
        val rowStride = ((rowDataBytes + 3L) / 4L) * 4L
        val requiredPixelBytes = rowStride * absHeight

        require(pixelOffset >= MIN_BMP_HEADER_SIZE) { "Invalid BMP pixel data offset: $pixelOffset" }
        require(pixelOffset.toLong() + requiredPixelBytes <= carrier.size.toLong()) {
            "Truncated BMP pixel data"
        }

        return BmpHeader(
            pixelOffset = pixelOffset,
            width = width.toLong(),
            height = absHeight,
            topDown = rawHeight < 0,
            channels = channels,
            rowDataBytes = rowDataBytes,
            rowStride = rowStride
        )
    }
}
