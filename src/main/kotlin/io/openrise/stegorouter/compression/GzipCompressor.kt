package io.openrise.stegorouter.compression

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object GzipCompressor {
    const val DEFAULT_MAX_DECOMPRESSED_BYTES = 64 * 1024 * 1024

    fun compress(data: ByteArray): ByteArray {
        if (data.isEmpty()) return ByteArray(0)

        ByteArrayOutputStream().use { byteStream ->
            GZIPOutputStream(byteStream).use { gzipStream ->
                gzipStream.write(data)
            }
            return byteStream.toByteArray()
        }
    }

    fun decompress(
        data: ByteArray,
        maxDecompressedBytes: Int = DEFAULT_MAX_DECOMPRESSED_BYTES
    ): ByteArray {
        require(maxDecompressedBytes > 0) { "Maximum decompressed size must be positive" }
        if (data.isEmpty()) return ByteArray(0)

        ByteArrayInputStream(data).use { byteStream ->
            GZIPInputStream(byteStream).use { gzipStream ->
                val buffer = ByteArrayOutputStream()
                val tempBuffer = ByteArray(8192)
                var totalRead = 0L
                var bytesRead: Int

                while (gzipStream.read(tempBuffer).also { bytesRead = it } != -1) {
                    totalRead += bytesRead
                    require(totalRead <= maxDecompressedBytes) {
                        "Decompressed data exceeds maximum allowed size of $maxDecompressedBytes bytes"
                    }
                    buffer.write(tempBuffer, 0, bytesRead)
                }

                return buffer.toByteArray()
            }
        }
    }
}
