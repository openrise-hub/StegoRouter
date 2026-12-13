package io.openrise.stegorouter.carrier.archive

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.BoundaryValidator
import io.openrise.stegorouter.carrier.CarrierAlgorithm
import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.config.ZipStegoConfig
import java.io.ByteArrayOutputStream

class ZipCarrier(
    private val config: ZipStegoConfig = ZipStegoConfig()
) : CarrierAlgorithm {
    companion object {
        private val LOCAL_HEADER_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val CD_HEADER_MAGIC = byteArrayOf(0x50, 0x4B, 0x01, 0x02)
        private val EOCD_MAGIC = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
        private val SPANNED_MAGIC = byteArrayOf(0x50, 0x4B, 0x07, 0x08)
        private const val STEGO_HEADER_ID = 0x5352
        private const val MIN_EOCD_SIZE = 22
        private const val MAX_ZIP_FIELD_BYTES = 65535
        private const val COMMENT_LENGTH_PREFIX_BYTES = 4
        private const val EXTRA_HEADER_BYTES = 4
        const val MAX_COMMENT_PAYLOAD_BYTES = MAX_ZIP_FIELD_BYTES - COMMENT_LENGTH_PREFIX_BYTES
    }

    private data class CentralDirectoryEntry(
        val cdRecordOffset: Int,
        val localHeaderOffset: Int
    )

    private data class ZipArchiveLayout(
        val eocdOffset: Int,
        val cdOffset: Int,
        val cdSize: Int,
        val entries: List<CentralDirectoryEntry>
    )

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        val layout = parseArchive(carrier)
        val capacityBytes = calculateCapacity(layout, carrier)
        BoundaryValidator.validateCapacity(payload.size, capacityBytes, "ZIP")

        return when (config.embeddingMode) {
            ZipEmbeddingMode.COMMENT -> embedInComment(carrier, payload, layout.eocdOffset)
            ZipEmbeddingMode.EXTRA_FIELD -> embedInExtraField(carrier, payload, layout)
            ZipEmbeddingMode.BOTH -> embedInBoth(carrier, payload, layout)
        }
    }

    override fun extract(carrier: ByteArray): ByteArray {
        val layout = parseArchive(carrier)
        val fromExtra = extractFromExtraField(carrier, layout)
        val fromComment = extractFromComment(carrier, layout.eocdOffset)

        return when (config.embeddingMode) {
            ZipEmbeddingMode.EXTRA_FIELD -> fromExtra
            ZipEmbeddingMode.COMMENT -> fromComment
            ZipEmbeddingMode.BOTH -> fromExtra + fromComment
        }
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        val layout = parseArchive(carrier)
        return calculateCapacity(layout, carrier)
    }

    override fun supportedType(): FileType = FileType.ZIP

    private fun calculateCapacity(
        layout: ZipArchiveLayout,
        carrier: ByteArray
    ): Long {
        val commentCapacity = MAX_COMMENT_PAYLOAD_BYTES.toLong()
        val extraCapacity = calculateExtraFieldCapacity(carrier, layout)

        return when (config.embeddingMode) {
            ZipEmbeddingMode.COMMENT -> commentCapacity
            ZipEmbeddingMode.EXTRA_FIELD -> extraCapacity
            ZipEmbeddingMode.BOTH -> extraCapacity + commentCapacity
        }
    }

    private fun parseArchive(carrier: ByteArray): ZipArchiveLayout {
        require(carrier.size >= MIN_EOCD_SIZE) { "Invalid ZIP file" }
        val validSignature =
            BinaryCodec.matchesAt(carrier, 0, LOCAL_HEADER_MAGIC) ||
                BinaryCodec.matchesAt(carrier, 0, EOCD_MAGIC) ||
                BinaryCodec.matchesAt(carrier, 0, SPANNED_MAGIC)
        require(validSignature) { "Invalid ZIP signature" }

        val eocdOffset = findEocd(carrier)
        require(eocdOffset >= 0) { "End of central directory not found" }

        val cdSize = BinaryCodec.readIntLE(carrier, eocdOffset + 12)
        val cdOffset = BinaryCodec.readIntLE(carrier, eocdOffset + 16)
        require(cdSize >= 0 && cdOffset >= 0 && cdOffset.toLong() + cdSize.toLong() <= eocdOffset.toLong()) {
            "Invalid ZIP central directory bounds"
        }

        val entries = mutableListOf<CentralDirectoryEntry>()
        var cdPos = cdOffset.toLong()
        val cdEnd = cdOffset.toLong() + cdSize.toLong()

        while (cdPos < cdEnd) {
            require(cdPos + 46L <= cdEnd) { "Truncated ZIP central directory header" }
            val posInt = cdPos.toInt()
            require(BinaryCodec.matchesAt(carrier, posInt, CD_HEADER_MAGIC)) {
                "Invalid ZIP central directory signature"
            }

            val nameLen = BinaryCodec.readShortLE(carrier, posInt + 28)
            val extraLen = BinaryCodec.readShortLE(carrier, posInt + 30)
            val commentLen = BinaryCodec.readShortLE(carrier, posInt + 32)
            val localHeaderOffset = BinaryCodec.readIntLE(carrier, posInt + 42)
            val nextCdPos = cdPos + 46L + nameLen.toLong() + extraLen.toLong() + commentLen.toLong()
            require(nextCdPos <= cdEnd) { "ZIP central directory entry exceeds bounds" }
            require(localHeaderOffset >= 0 && localHeaderOffset.toLong() + 30L <= cdOffset.toLong()) {
                "ZIP local file header offset out of bounds"
            }
            require(BinaryCodec.matchesAt(carrier, localHeaderOffset, LOCAL_HEADER_MAGIC)) {
                "Invalid ZIP local file header signature at offset $localHeaderOffset"
            }

            entries.add(CentralDirectoryEntry(cdRecordOffset = posInt, localHeaderOffset = localHeaderOffset))
            cdPos = nextCdPos
        }

        return ZipArchiveLayout(
            eocdOffset = eocdOffset,
            cdOffset = cdOffset,
            cdSize = cdSize,
            entries = entries
        )
    }

    private fun findEocd(data: ByteArray): Int {
        val minOffset = maxOf(0, data.size - MIN_EOCD_SIZE - MAX_ZIP_FIELD_BYTES)
        for (pos in data.size - MIN_EOCD_SIZE downTo minOffset) {
            if (!BinaryCodec.matchesAt(data, pos, EOCD_MAGIC)) continue
            val commentLength = BinaryCodec.readShortLE(data, pos + 20)
            if (pos + MIN_EOCD_SIZE + commentLength != data.size) continue
            val cdSize = BinaryCodec.readIntLE(data, pos + 12)
            val cdOffset = BinaryCodec.readIntLE(data, pos + 16)
            if (cdSize >= 0 && cdOffset >= 0 && cdOffset.toLong() + cdSize.toLong() <= pos.toLong()) {
                return pos
            }
        }
        return -1
    }

    private fun embedInComment(
        carrier: ByteArray,
        payload: ByteArray,
        eocdOffset: Int
    ): ByteArray {
        require(payload.size <= MAX_COMMENT_PAYLOAD_BYTES) {
            "ZIP comment payload exceeds maximum of $MAX_COMMENT_PAYLOAD_BYTES bytes"
        }

        val prefix = carrier.copyOfRange(0, eocdOffset + MIN_EOCD_SIZE)
        val payloadWithLength = ByteArray(COMMENT_LENGTH_PREFIX_BYTES + payload.size)
        BinaryCodec.writeIntLE(payloadWithLength, 0, payload.size)
        System.arraycopy(payload, 0, payloadWithLength, COMMENT_LENGTH_PREFIX_BYTES, payload.size)
        BinaryCodec.writeShortLE(prefix, eocdOffset + 20, payloadWithLength.size)
        return prefix + payloadWithLength
    }

    private fun extractFromComment(
        carrier: ByteArray,
        eocdOffset: Int
    ): ByteArray {
        val commentLength = BinaryCodec.readShortLE(carrier, eocdOffset + 20)
        if (commentLength < COMMENT_LENGTH_PREFIX_BYTES) return ByteArray(0)

        val commentStart = eocdOffset + MIN_EOCD_SIZE
        if (commentStart.toLong() + commentLength.toLong() > carrier.size.toLong()) return ByteArray(0)

        val payloadLength = BinaryCodec.readIntLE(carrier, commentStart)
        if (payloadLength < 0 || commentLength != COMMENT_LENGTH_PREFIX_BYTES + payloadLength) {
            return ByteArray(0)
        }

        val start = commentStart + COMMENT_LENGTH_PREFIX_BYTES
        return carrier.copyOfRange(start, start + payloadLength)
    }

    private fun embedInExtraField(
        carrier: ByteArray,
        payload: ByteArray,
        layout: ZipArchiveLayout
    ): ByteArray {
        require(layout.entries.isNotEmpty()) { "ZIP archive has no file entries for extra-field embedding" }
        val targetEntry = layout.entries.first()
        val localOffset = targetEntry.localHeaderOffset

        val fileNameLength = BinaryCodec.readShortLE(carrier, localOffset + 26)
        val existingExtraLength = BinaryCodec.readShortLE(carrier, localOffset + 28)
        val extraRecordSize = EXTRA_HEADER_BYTES + payload.size
        val newExtraLength = existingExtraLength + extraRecordSize
        require(newExtraLength <= MAX_ZIP_FIELD_BYTES) {
            "ZIP extra field exceeds 65535-byte limit"
        }

        val insertionPoint = localOffset + 30 + fileNameLength + existingExtraLength
        require(insertionPoint <= layout.cdOffset) { "ZIP local header extra field exceeds bounds" }

        val extraRecord = ByteArray(extraRecordSize)
        BinaryCodec.writeShortLE(extraRecord, 0, STEGO_HEADER_ID)
        BinaryCodec.writeShortLE(extraRecord, 2, payload.size)
        System.arraycopy(payload, 0, extraRecord, EXTRA_HEADER_BYTES, payload.size)

        val output = ByteArrayOutputStream(carrier.size + extraRecordSize)
        output.write(carrier, 0, localOffset + 28)
        val newExtraLengthBytes = ByteArray(2)
        BinaryCodec.writeShortLE(newExtraLengthBytes, 0, newExtraLength)
        output.write(newExtraLengthBytes)
        output.write(carrier, localOffset + 30, fileNameLength + existingExtraLength)
        output.write(extraRecord)
        output.write(carrier, insertionPoint, carrier.size - insertionPoint)

        val rebuilt = output.toByteArray()
        for (entry in layout.entries) {
            if (entry.localHeaderOffset > localOffset) {
                val updatedCdOffset = entry.cdRecordOffset + extraRecordSize
                BinaryCodec.writeIntLE(rebuilt, updatedCdOffset + 42, entry.localHeaderOffset + extraRecordSize)
            }
        }
        val updatedEocdOffset = layout.eocdOffset + extraRecordSize
        BinaryCodec.writeIntLE(rebuilt, updatedEocdOffset + 16, layout.cdOffset + extraRecordSize)
        return rebuilt
    }

    private fun extractFromExtraField(
        carrier: ByteArray,
        layout: ZipArchiveLayout
    ): ByteArray {
        for (entry in layout.entries) {
            val offset = entry.localHeaderOffset
            val fileNameLength = BinaryCodec.readShortLE(carrier, offset + 26)
            val extraFieldLength = BinaryCodec.readShortLE(carrier, offset + 28)

            var extraOffset = offset.toLong() + 30L + fileNameLength.toLong()
            val extraEnd = extraOffset + extraFieldLength.toLong()
            if (extraEnd > layout.cdOffset.toLong()) continue

            while (extraOffset + EXTRA_HEADER_BYTES <= extraEnd) {
                val pos = extraOffset.toInt()
                val headerId = BinaryCodec.readShortLE(carrier, pos)
                val dataSize = BinaryCodec.readShortLE(carrier, pos + 2)
                val dataStart = extraOffset + EXTRA_HEADER_BYTES
                val dataEnd = dataStart + dataSize.toLong()
                if (dataEnd > extraEnd) break

                if (headerId == STEGO_HEADER_ID) {
                    return carrier.copyOfRange(dataStart.toInt(), dataEnd.toInt())
                }
                extraOffset = dataEnd
            }
        }
        return ByteArray(0)
    }

    private fun embedInBoth(
        carrier: ByteArray,
        payload: ByteArray,
        layout: ZipArchiveLayout
    ): ByteArray {
        val extraCapacity = calculateExtraFieldCapacity(carrier, layout).toInt()
        val commentCapacity = MAX_COMMENT_PAYLOAD_BYTES
        var extraPartSize = minOf(payload.size / 2, extraCapacity)
        if (payload.size - extraPartSize > commentCapacity) {
            extraPartSize = payload.size - commentCapacity
        }

        val firstPart = payload.copyOfRange(0, extraPartSize)
        val secondPart = payload.copyOfRange(extraPartSize, payload.size)

        val withExtra =
            if (firstPart.isNotEmpty()) {
                embedInExtraField(carrier, firstPart, layout)
            } else {
                carrier
            }
        val updatedEocdOffset = findEocd(withExtra)
        require(updatedEocdOffset >= 0) { "End of central directory not found after extra-field update" }
        return embedInComment(withExtra, secondPart, updatedEocdOffset)
    }

    private fun calculateExtraFieldCapacity(
        carrier: ByteArray,
        layout: ZipArchiveLayout
    ): Long {
        val firstEntry = layout.entries.firstOrNull() ?: return 0L
        val existingExtraLength = BinaryCodec.readShortLE(carrier, firstEntry.localHeaderOffset + 28)
        return maxOf(0L, (MAX_ZIP_FIELD_BYTES - existingExtraLength - EXTRA_HEADER_BYTES).toLong())
    }
}
