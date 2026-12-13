package io.openrise.stegorouter.carrier.document

import io.openrise.stegorouter.carrier.BoundaryValidator
import io.openrise.stegorouter.carrier.CarrierAlgorithm
import io.openrise.stegorouter.carrier.FileType
import java.io.ByteArrayOutputStream

class PdfCarrier : CarrierAlgorithm {
    private val parser = PdfParser()

    companion object {
        private const val PAYLOAD_MARKER = "/StegoRouter"
        private const val MAX_PDF_PAYLOAD_BYTES = 16L * 1024L * 1024L
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        val trailer = parser.parseTrailer(carrier)
        val capacityBytes = calculateCapacity(carrier)
        BoundaryValidator.validateCapacity(payload.size, capacityBytes, "PDF")

        val output = ByteArrayOutputStream(carrier.size + payload.size * 2 + 256)
        output.write(carrier)
        if (carrier.isNotEmpty() && carrier.last() != '\n'.code.toByte() && carrier.last() != '\r'.code.toByte()) {
            output.write('\n'.code)
        }

        val objectNumber = trailer.nextObjectNumber
        val objectOffset = output.size()
        val encodedHex = encodeHex(payload)
        val objectBody =
            buildString {
                append(objectNumber).append(" 0 obj\n")
                append("<< /Type /Metadata /Subtype /StegoRouter ")
                    .append(PAYLOAD_MARKER)
                    .append(" <")
                    .append(encodedHex)
                    .append("> >>\n")
                append("endobj\n")
            }
        output.write(objectBody.toByteArray(Charsets.ISO_8859_1))

        val xrefOffset = output.size()
        val xrefEntry = String.format("%010d 00000 n \n", objectOffset)
        val trailerEntries =
            buildString {
                append("/Size ${objectNumber + 1} ")
                append("/Root ${trailer.rootReference} ")
                append("/Prev ${trailer.prevXrefOffset}")
                if (trailer.infoReference != null) {
                    append(" /Info ${trailer.infoReference}")
                }
                if (trailer.idEntry != null) {
                    append(" /ID ${trailer.idEntry}")
                }
            }

        val incrementalFooter =
            buildString {
                append("xref\n")
                append("$objectNumber 1\n")
                append(xrefEntry)
                append("trailer\n")
                append("<< $trailerEntries >>\n")
                append("startxref\n")
                append("$xrefOffset\n")
                append("%%EOF\n")
            }
        output.write(incrementalFooter.toByteArray(Charsets.ISO_8859_1))
        return output.toByteArray()
    }

    override fun extract(carrier: ByteArray): ByteArray {
        val text = String(carrier, Charsets.ISO_8859_1)
        require(text.startsWith("%PDF-")) { "Invalid PDF file" }

        val markerIndex = text.lastIndexOf(PAYLOAD_MARKER)
        if (markerIndex < 0) return ByteArray(0)

        val startIndex = text.indexOf('<', markerIndex + PAYLOAD_MARKER.length)
        if (startIndex < 0) return ByteArray(0)
        val endIndex = text.indexOf('>', startIndex + 1)
        if (endIndex < 0) return ByteArray(0)

        val hex = text.substring(startIndex + 1, endIndex).filterNot { it.isWhitespace() }
        return decodeHex(hex)
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        parser.parseTrailer(carrier)
        return MAX_PDF_PAYLOAD_BYTES
    }

    override fun supportedType(): FileType = FileType.PDF

    private fun encodeHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[value ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[value and 0x0F]
        }
        return String(chars)
    }

    private fun decodeHex(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Malformed PDF payload hex string: odd length ${hex.length}" }
        val result = ByteArray(hex.length / 2)
        for (i in result.indices) {
            val hi = hexNibble(hex[i * 2])
            val lo = hexNibble(hex[i * 2 + 1])
            result[i] = ((hi shl 4) or lo).toByte()
        }
        return result
    }

    private fun hexNibble(ch: Char): Int =
        when (ch) {
            in '0'..'9' -> ch - '0'
            in 'a'..'f' -> ch - 'a' + 10
            in 'A'..'F' -> ch - 'A' + 10
            else -> throw IllegalArgumentException("Invalid hex character in PDF payload: '$ch'")
        }
}
