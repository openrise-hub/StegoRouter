package io.openrise.stegorouter.validation

import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.routing.UnsupportedFileTypeException

object MagicByteValidator {
    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val BMP_MAGIC = byteArrayOf(0x42, 0x4D)
    private val ZIP_LOCAL_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val ZIP_EMPTY_MAGIC = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
    private val ZIP_SPANNED_MAGIC = byteArrayOf(0x50, 0x4B, 0x07, 0x08)
    private val PDF_MAGIC = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D)
    private val EXE_MAGIC = byteArrayOf(0x4D, 0x5A)
    private val PE_MAGIC = byteArrayOf(0x50, 0x45, 0x00, 0x00)
    private val ELF_MAGIC = byteArrayOf(0x7F, 0x45, 0x4C, 0x46)
    private val RIFF_MAGIC = byteArrayOf(0x52, 0x49, 0x46, 0x46)
    private val WAVE_MAGIC = byteArrayOf(0x57, 0x41, 0x56, 0x45)
    private val VALID_BMP_DIB_HEADER_SIZES = setOf(12, 40, 52, 56, 108, 124)
    private const val SVG_INSPECTION_PREFIX_BYTES = 1024
    private const val MIN_BMP_SIZE = 26
    private const val MIN_PE_SIZE = 64
    private const val PE_OFFSET_FIELD = 60

    fun validate(data: ByteArray): FileType {
        if (data.size < 4) {
            throw UnsupportedFileTypeException("Data too short to identify file type")
        }

        if (matches(data, PNG_MAGIC)) return FileType.PNG
        if (isZip(data)) return FileType.ZIP
        if (matches(data, PDF_MAGIC)) return FileType.PDF
        if (matches(data, ELF_MAGIC)) return FileType.ELF
        if (matches(data, RIFF_MAGIC) && data.size >= 12 && matchesAt(data, 8, WAVE_MAGIC)) {
            return FileType.WAV
        }
        if (isBmp(data)) return FileType.BMP
        if (isExe(data)) return FileType.EXE
        if (isSvg(data)) return FileType.SVG

        throw UnsupportedFileTypeException("Unrecognized file type")
    }

    private fun isZip(data: ByteArray): Boolean =
        matches(data, ZIP_LOCAL_MAGIC) ||
            matches(data, ZIP_EMPTY_MAGIC) ||
            matches(data, ZIP_SPANNED_MAGIC)

    private fun isBmp(data: ByteArray): Boolean {
        if (data.size < MIN_BMP_SIZE || !matches(data, BMP_MAGIC)) return false
        val reservedZero = data[6].toInt() == 0 && data[7].toInt() == 0 && data[8].toInt() == 0 && data[9].toInt() == 0
        if (!reservedZero) return false
        val dibHeaderSize = readIntLE(data, 14)
        return dibHeaderSize in VALID_BMP_DIB_HEADER_SIZES
    }

    private fun isExe(data: ByteArray): Boolean {
        if (data.size < MIN_PE_SIZE || !matches(data, EXE_MAGIC)) return false
        val peOffset = readIntLE(data, PE_OFFSET_FIELD)
        if (peOffset < MIN_PE_SIZE || peOffset.toLong() + PE_MAGIC.size > data.size.toLong()) {
            return false
        }
        return matchesAt(data, peOffset, PE_MAGIC)
    }

    private fun matches(
        data: ByteArray,
        magic: ByteArray
    ): Boolean {
        if (data.size < magic.size) return false
        for (i in magic.indices) {
            if (data[i] != magic[i]) return false
        }
        return true
    }

    private fun matchesAt(
        data: ByteArray,
        offset: Int,
        magic: ByteArray
    ): Boolean {
        if (offset < 0 || offset.toLong() + magic.size > data.size.toLong()) return false
        for (i in magic.indices) {
            if (data[offset + i] != magic[i]) return false
        }
        return true
    }

    private fun readIntLE(
        data: ByteArray,
        offset: Int
    ): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun isSvg(data: ByteArray): Boolean {
        val prefixLength = minOf(data.size, SVG_INSPECTION_PREFIX_BYTES)
        val prefix = String(data, 0, prefixLength, Charsets.UTF_8)
        var pos = if (prefix.startsWith("\uFEFF")) 1 else 0

        while (pos < prefix.length) {
            while (pos < prefix.length && prefix[pos].isWhitespace()) {
                pos++
            }
            if (pos >= prefix.length) return false

            if (prefix.startsWith("<?xml", pos, ignoreCase = true)) {
                val end = prefix.indexOf("?>", pos)
                if (end < 0) return false
                pos = end + 2
                continue
            }
            if (prefix.startsWith("<!--", pos)) {
                val end = prefix.indexOf("-->", pos + 4)
                if (end < 0) return false
                pos = end + 3
                continue
            }
            if (prefix.startsWith("<!DOCTYPE", pos, ignoreCase = true)) {
                val end = prefix.indexOf('>', pos)
                if (end < 0) return false
                pos = end + 1
                continue
            }
            break
        }

        if (!prefix.startsWith("<svg", pos, ignoreCase = true)) return false
        val afterTag = pos + 4
        if (afterTag >= prefix.length) return false
        val delimiter = prefix[afterTag]
        return delimiter.isWhitespace() || delimiter == '>' || delimiter == '/'
    }
}
