package io.openrise.stegorouter.carrier.image

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.BoundaryValidator
import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.carrier.PayloadFraming
import io.openrise.stegorouter.config.ImageStegoConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.math.abs

class PngCarrier(
    config: ImageStegoConfig = ImageStegoConfig()
) : ImageCarrierAlgorithm(config) {
    companion object {
        const val MAX_DECOMPRESSED_IMAGE_BYTES = 64 * 1024 * 1024
        private val PNG_SIGNATURE =
            byteArrayOf(
                0x89.toByte(),
                0x50,
                0x4E,
                0x47,
                0x0D,
                0x0A,
                0x1A,
                0x0A
            )
    }

    private data class Chunk(
        val type: String,
        val data: ByteArray
    )

    private data class PngHeader(
        val width: Int,
        val height: Int,
        val channels: Int,
        val expectedRawBytes: Int
    )

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        val chunks = parseValidatedChunks(carrier)
        val header = parseAndValidateHeader(chunks)
        val capacityBytes = usableCapacityBytes(header)
        BoundaryValidator.validateCapacity(payload.size, capacityBytes, "PNG")

        val compressedIdat = assembleIdat(chunks)
        val scanlines = decompress(compressedIdat, header.expectedRawBytes)
        require(scanlines.size == header.expectedRawBytes) {
            "Truncated or malformed PNG image stream"
        }

        val filterTypes = ByteArray(header.height)
        val pixels = unfilterScanlines(scanlines, header.width, header.height, header.channels, filterTypes)
        val framedPayload = PayloadFraming.frame(payload)
        embedIntoPixels(pixels, framedPayload)

        val refiltered = refilterScanlines(pixels, header.width, header.height, header.channels, filterTypes)
        val recompressed = compress(refiltered)

        val result = ByteArrayOutputStream()
        result.write(PNG_SIGNATURE)
        var wroteIdat = false
        for (chunk in chunks) {
            if (chunk.type == "IDAT") {
                if (!wroteIdat) {
                    writeChunk(result, "IDAT", recompressed)
                    wroteIdat = true
                }
            } else {
                writeChunk(result, chunk.type, chunk.data)
            }
        }
        return result.toByteArray()
    }

    override fun extract(carrier: ByteArray): ByteArray {
        val chunks = parseValidatedChunks(carrier)
        val header = parseAndValidateHeader(chunks)
        val rawCapacityBytes = rawCapacityBytes(header)
        if (rawCapacityBytes < PayloadFraming.HEADER_SIZE) return ByteArray(0)

        val compressedIdat = assembleIdat(chunks)
        val scanlines = decompress(compressedIdat, header.expectedRawBytes)
        require(scanlines.size == header.expectedRawBytes) {
            "Truncated or malformed PNG image stream"
        }

        val pixels = unfilterScanlines(scanlines, header.width, header.height, header.channels, null)
        val frameHeader = extractFromPixels(pixels, 0, PayloadFraming.HEADER_SIZE)
        val payloadLength =
            PayloadFraming.parsePayloadLength(frameHeader, rawCapacityBytes - PayloadFraming.HEADER_SIZE)
                ?: return ByteArray(0)

        return extractFromPixels(pixels, PayloadFraming.HEADER_SIZE, payloadLength)
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        val chunks = parseValidatedChunks(carrier)
        val header = parseAndValidateHeader(chunks)
        return usableCapacityBytes(header)
    }

    override fun supportedType(): FileType = FileType.PNG

    private fun rawCapacityBytes(header: PngHeader): Long =
        calculateCapacityBits(header.width.toLong(), header.height.toLong(), header.channels) / 8L

    private fun usableCapacityBytes(header: PngHeader): Long = maxOf(0L, rawCapacityBytes(header) - PayloadFraming.HEADER_SIZE)

    private fun parseValidatedChunks(carrier: ByteArray): List<Chunk> {
        require(carrier.size >= 8 && BinaryCodec.matchesAt(carrier, 0, PNG_SIGNATURE)) {
            "Invalid PNG signature"
        }

        val chunks = mutableListOf<Chunk>()
        var offset = 8L
        val totalSize = carrier.size.toLong()

        while (offset < totalSize) {
            require(offset + 12L <= totalSize) { "Truncated PNG chunk header" }
            val length = BinaryCodec.readIntBE(carrier, offset.toInt())
            require(length >= 0) { "Invalid negative PNG chunk length: $length" }
            val nextOffset = offset + 12L + length.toLong()
            require(nextOffset <= totalSize) { "PNG chunk exceeds file bounds" }

            val type = String(carrier, (offset + 4L).toInt(), 4, Charsets.US_ASCII)
            val dataStart = (offset + 8L).toInt()
            val chunkData = carrier.copyOfRange(dataStart, dataStart + length)
            chunks.add(Chunk(type, chunkData))
            offset = nextOffset
            if (type == "IEND") break
        }

        return chunks
    }

    private fun parseAndValidateHeader(chunks: List<Chunk>): PngHeader {
        val ihdr =
            chunks.firstOrNull { it.type == "IHDR" }
                ?: throw IllegalArgumentException("PNG missing IHDR chunk")
        require(ihdr.data.size == 13) { "Invalid PNG IHDR length: ${ihdr.data.size}" }

        val width = BinaryCodec.readIntBE(ihdr.data, 0)
        val height = BinaryCodec.readIntBE(ihdr.data, 4)
        val bitDepth = ihdr.data[8].toInt() and 0xFF
        val colorType = ihdr.data[9].toInt() and 0xFF
        val compressionMethod = ihdr.data[10].toInt() and 0xFF
        val filterMethod = ihdr.data[11].toInt() and 0xFF
        val interlaceMethod = ihdr.data[12].toInt() and 0xFF

        require(width > 0 && height > 0) { "Invalid PNG dimensions: ${width}x$height" }
        require(bitDepth == 8) { "Only 8-bit PNG supported" }
        require(compressionMethod == 0 && filterMethod == 0) { "Unsupported PNG compression or filter method" }
        require(interlaceMethod == 0) { "Interlaced PNG is not supported" }

        val channels =
            when (colorType) {
                0 -> 1
                2 -> 3
                4 -> 2
                6 -> 4
                else -> throw IllegalArgumentException("Unsupported PNG color type: $colorType")
            }

        val rowBytes = width.toLong() * channels.toLong()
        val expectedRawBytesLong = height.toLong() * (rowBytes + 1L)
        require(expectedRawBytesLong in 1L..MAX_DECOMPRESSED_IMAGE_BYTES.toLong()) {
            "PNG image dimensions exceed maximum supported byte size"
        }

        return PngHeader(width, height, channels, expectedRawBytesLong.toInt())
    }

    private fun assembleIdat(chunks: List<Chunk>): ByteArray {
        val output = ByteArrayOutputStream()
        var found = false
        for (chunk in chunks) {
            if (chunk.type == "IDAT") {
                output.write(chunk.data)
                found = true
            }
        }
        require(found) { "PNG missing IDAT chunk" }
        return output.toByteArray()
    }

    private fun unfilterScanlines(
        scanlines: ByteArray,
        width: Int,
        height: Int,
        bpp: Int,
        capturedFilterTypes: ByteArray?
    ): ByteArray {
        val rowBytes = width * bpp
        val stride = rowBytes + 1
        val pixels = ByteArray(height * rowBytes)

        for (row in 0 until height) {
            val scanlineStart = row * stride
            val filterType = scanlines[scanlineStart].toInt() and 0xFF
            capturedFilterTypes?.set(row, filterType.toByte())
            val rowOutStart = row * rowBytes

            for (col in 0 until rowBytes) {
                val filtered = scanlines[scanlineStart + 1 + col].toInt() and 0xFF
                val left = if (col >= bpp) pixels[rowOutStart + col - bpp].toInt() and 0xFF else 0
                val up = if (row > 0) pixels[rowOutStart - rowBytes + col].toInt() and 0xFF else 0
                val upLeft =
                    if (row > 0 && col >= bpp) {
                        pixels[rowOutStart - rowBytes + col - bpp].toInt() and 0xFF
                    } else {
                        0
                    }

                val recon =
                    when (filterType) {
                        0 -> filtered
                        1 -> (filtered + left) and 0xFF
                        2 -> (filtered + up) and 0xFF
                        3 -> (filtered + ((left + up) ushr 1)) and 0xFF
                        4 -> (filtered + paethPredictor(left, up, upLeft)) and 0xFF
                        else -> throw IllegalArgumentException("Unsupported PNG scanline filter type: $filterType")
                    }
                pixels[rowOutStart + col] = recon.toByte()
            }
        }

        return pixels
    }

    private fun refilterScanlines(
        pixels: ByteArray,
        width: Int,
        height: Int,
        bpp: Int,
        filterTypes: ByteArray
    ): ByteArray {
        val rowBytes = width * bpp
        val stride = rowBytes + 1
        val scanlines = ByteArray(height * stride)

        for (row in 0 until height) {
            val filterType = filterTypes[row].toInt() and 0xFF
            val scanlineStart = row * stride
            val rowStart = row * rowBytes
            scanlines[scanlineStart] = filterType.toByte()

            for (col in 0 until rowBytes) {
                val raw = pixels[rowStart + col].toInt() and 0xFF
                val left = if (col >= bpp) pixels[rowStart + col - bpp].toInt() and 0xFF else 0
                val up = if (row > 0) pixels[rowStart - rowBytes + col].toInt() and 0xFF else 0
                val upLeft =
                    if (row > 0 && col >= bpp) {
                        pixels[rowStart - rowBytes + col - bpp].toInt() and 0xFF
                    } else {
                        0
                    }

                val filtered =
                    when (filterType) {
                        0 -> raw
                        1 -> (raw - left) and 0xFF
                        2 -> (raw - up) and 0xFF
                        3 -> (raw - ((left + up) ushr 1)) and 0xFF
                        4 -> (raw - paethPredictor(left, up, upLeft)) and 0xFF
                        else -> raw
                    }
                scanlines[scanlineStart + 1 + col] = filtered.toByte()
            }
        }

        return scanlines
    }

    private fun paethPredictor(
        a: Int,
        b: Int,
        c: Int
    ): Int {
        val p = a + b - c
        val pa = abs(p - a)
        val pb = abs(p - b)
        val pc = abs(p - c)
        return when {
            pa <= pb && pa <= pc -> a
            pb <= pc -> b
            else -> c
        }
    }

    private fun embedIntoPixels(
        pixels: ByteArray,
        data: ByteArray
    ) {
        var bitIndex = 0L
        val bitsPerChannel = config.bitsPerChannel.toLong()
        for (byte in data) {
            for (bitPos in 7 downTo 0) {
                val pixelIndex = (bitIndex / bitsPerChannel).toInt()
                val channelBit = (bitIndex % bitsPerChannel).toInt()
                val bit = (byte.toInt() ushr bitPos) and 1
                pixels[pixelIndex] = modifyPixelValue(pixels[pixelIndex], bit, channelBit)
                bitIndex++
            }
        }
    }

    private fun extractFromPixels(
        pixels: ByteArray,
        startByteOffset: Int,
        length: Int
    ): ByteArray {
        val result = ByteArray(length)
        val bitsPerChannel = config.bitsPerChannel.toLong()
        var bitIndex = startByteOffset.toLong() * 8L
        for (byteIndex in 0 until length) {
            var currentByte = 0
            for (bitPos in 0 until 8) {
                val pixelIndex = (bitIndex / bitsPerChannel).toInt()
                val channelBit = (bitIndex % bitsPerChannel).toInt()
                val bit = extractBit(pixels[pixelIndex], channelBit)
                currentByte = (currentByte shl 1) or bit
                bitIndex++
            }
            result[byteIndex] = currentByte.toByte()
        }
        return result
    }

    private fun decompress(
        data: ByteArray,
        maxBytes: Int = MAX_DECOMPRESSED_IMAGE_BYTES
    ): ByteArray {
        val inflater = Inflater()
        return try {
            InflaterInputStream(ByteArrayInputStream(data), inflater).use { input ->
                val output = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var totalRead = 0L
                var bytesRead: Int
                while (input.read(chunk).also { bytesRead = it } != -1) {
                    totalRead += bytesRead
                    require(totalRead <= maxBytes.toLong()) {
                        "PNG decompressed image data exceeds maximum allowed size of $maxBytes bytes"
                    }
                    output.write(chunk, 0, bytesRead)
                }
                output.toByteArray()
            }
        } finally {
            inflater.end()
        }
    }

    private fun compress(data: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        val deflater = Deflater()
        try {
            DeflaterOutputStream(output, deflater).use { deflaterStream ->
                deflaterStream.write(data)
            }
        } finally {
            deflater.end()
        }
        return output.toByteArray()
    }

    private fun writeChunk(
        output: ByteArrayOutputStream,
        type: String,
        data: ByteArray
    ) {
        val lengthBytes = ByteArray(4)
        BinaryCodec.writeIntBE(lengthBytes, 0, data.size)
        output.write(lengthBytes)

        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        output.write(typeBytes)
        output.write(data)

        val crc32 = CRC32()
        crc32.update(typeBytes)
        crc32.update(data)
        val crcBytes = ByteArray(4)
        BinaryCodec.writeIntBE(crcBytes, 0, crc32.value.toInt())
        output.write(crcBytes)
    }
}
