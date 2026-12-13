package io.openrise.stegorouter.carrier.document

import io.openrise.stegorouter.carrier.BoundaryValidator
import io.openrise.stegorouter.carrier.CarrierAlgorithm
import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.carrier.PayloadFraming
import io.openrise.stegorouter.config.SvgStegoConfig
import java.io.ByteArrayOutputStream

class SvgCarrier(
    private val config: SvgStegoConfig = SvgStegoConfig()
) : CarrierAlgorithm {
    companion object {
        private const val PAYLOAD_MARKER = "<!-- SR:"
        private const val PAYLOAD_END = "-->"
        private const val MAX_COMMENT_BYTES = 65535
        private val SVG_TAG_REGEX = Regex("""<svg(?=[\s>/])""", RegexOption.IGNORE_CASE)
        private val NUMERIC_ATTR_REGEX = Regex("""([A-Za-z_][\w-]*=")([0-9]+(?:\.[0-9]+)?)(")""")
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        val svgText = String(carrier, Charsets.UTF_8)
        val svgStart = findSvgStart(svgText)
        require(svgStart >= 0) { "Invalid SVG file" }

        val commentCap = if (config.useComments) MAX_COMMENT_BYTES else 0
        val whitespaceCap = if (config.useWhitespace) findWhitespacePositions(svgText, svgStart).size / 8 else 0
        val attributeCap = if (config.useAttributes) countNumericAttributes(svgText, svgStart) / 8 else 0
        val totalCapacity = maxOf(0L, commentCap.toLong() + whitespaceCap.toLong() + attributeCap.toLong() - PayloadFraming.HEADER_SIZE)

        BoundaryValidator.validateCapacity(payload.size, totalCapacity, "SVG")

        val framed = PayloadFraming.frame(payload)
        var offset = 0
        var result = svgText

        if (config.useComments && offset < framed.size) {
            val chunkLen = minOf(commentCap, framed.size - offset)
            val chunk = framed.copyOfRange(offset, offset + chunkLen)
            result = embedInComments(result, chunk)
            offset += chunkLen
        }

        if (config.useWhitespace && offset < framed.size) {
            val chunkLen = minOf(whitespaceCap, framed.size - offset)
            val chunk = framed.copyOfRange(offset, offset + chunkLen)
            val currentSvgStart = findSvgStart(result)
            result = embedInWhitespace(result, currentSvgStart, chunk)
            offset += chunkLen
        }

        if (config.useAttributes && offset < framed.size) {
            val chunkLen = minOf(attributeCap, framed.size - offset)
            val chunk = framed.copyOfRange(offset, offset + chunkLen)
            val currentSvgStart = findSvgStart(result)
            result = embedInAttributes(result, currentSvgStart, chunk)
            offset += chunkLen
        }

        require(offset == framed.size) { "SVG capacity exhausted while embedding payload" }
        return result.toByteArray(Charsets.UTF_8)
    }

    override fun extract(carrier: ByteArray): ByteArray {
        val svgText = String(carrier, Charsets.UTF_8)
        val svgStart = findSvgStart(svgText)
        require(svgStart >= 0) { "Invalid SVG file" }

        val combined = ByteArrayOutputStream()
        if (config.useComments) {
            combined.write(extractFromComments(svgText))
        }
        if (config.useWhitespace) {
            combined.write(extractFromWhitespace(svgText, svgStart))
        }
        if (config.useAttributes) {
            combined.write(extractFromAttributes(svgText, svgStart))
        }

        val rawBytes = combined.toByteArray()
        if (rawBytes.size < PayloadFraming.HEADER_SIZE) return ByteArray(0)

        val payloadLength =
            PayloadFraming.parsePayloadLength(rawBytes, (rawBytes.size - PayloadFraming.HEADER_SIZE).toLong())
                ?: return ByteArray(0)
        return rawBytes.copyOfRange(PayloadFraming.HEADER_SIZE, PayloadFraming.HEADER_SIZE + payloadLength)
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        val svgText = String(carrier, Charsets.UTF_8)
        val svgStart = findSvgStart(svgText)
        require(svgStart >= 0) { "Invalid SVG file" }

        var rawCapacity = 0L
        if (config.useComments) {
            rawCapacity += MAX_COMMENT_BYTES.toLong()
        }
        if (config.useWhitespace) {
            rawCapacity += (findWhitespacePositions(svgText, svgStart).size / 8).toLong()
        }
        if (config.useAttributes) {
            rawCapacity += (countNumericAttributes(svgText, svgStart) / 8).toLong()
        }
        return maxOf(0L, rawCapacity - PayloadFraming.HEADER_SIZE)
    }

    override fun supportedType(): FileType = FileType.SVG

    private fun findSvgStart(svgText: String): Int = SVG_TAG_REGEX.find(svgText)?.range?.first ?: -1

    private fun embedInComments(
        svgText: String,
        payload: ByteArray
    ): String {
        val comment = "$PAYLOAD_MARKER${encodeHex(payload)}$PAYLOAD_END"
        val closingPos = svgText.lastIndexOf("</svg>", ignoreCase = true)
        if (closingPos >= 0) {
            return svgText.substring(0, closingPos) + comment + svgText.substring(closingPos)
        }

        val svgStart = findSvgStart(svgText)
        val selfClosePos = svgText.indexOf("/>", svgStart)
        require(selfClosePos >= 0) { "Malformed SVG root element" }
        return svgText.substring(0, selfClosePos) + ">" + comment + "</svg>" + svgText.substring(selfClosePos + 2)
    }

    private fun extractFromComments(svgText: String): ByteArray {
        val startMarker = svgText.lastIndexOf(PAYLOAD_MARKER)
        if (startMarker < 0) return ByteArray(0)

        val endMarker = svgText.indexOf(PAYLOAD_END, startMarker + PAYLOAD_MARKER.length)
        if (endMarker < 0) return ByteArray(0)

        val hex = svgText.substring(startMarker + PAYLOAD_MARKER.length, endMarker).trim()
        return decodeHex(hex)
    }

    private fun findWhitespacePositions(
        svgText: String,
        svgStart: Int
    ): List<Int> {
        val closingSvgPos = svgText.lastIndexOf("</svg>", ignoreCase = true)
        if (closingSvgPos < 0) return emptyList()

        val positions = mutableListOf<Int>()
        var pos = svgStart
        while (pos < closingSvgPos) {
            if (svgText.startsWith("<!--", pos)) {
                val commentEnd = svgText.indexOf("-->", pos + 4)
                if (commentEnd < 0) break
                pos = commentEnd + 3
                continue
            }
            if (svgText[pos] == '>') {
                positions.add(pos)
            }
            pos++
        }
        return positions
    }

    private fun embedInWhitespace(
        svgText: String,
        svgStart: Int,
        payload: ByteArray
    ): String {
        val positions = findWhitespacePositions(svgText, svgStart)
        val bits = toBits(payload)
        require(positions.size >= bits.size) { "Insufficient SVG whitespace capacity" }

        val targetMap = HashMap<Int, Char>(bits.size)
        for (i in bits.indices) {
            targetMap[positions[i]] = if (bits[i] == 1) '\t' else ' '
        }

        val builder = StringBuilder(svgText.length + bits.size)
        var i = 0
        while (i < svgText.length) {
            builder.append(svgText[i])
            val marker = targetMap[i]
            if (marker != null) {
                builder.append(marker)
                if (i + 1 < svgText.length && (svgText[i + 1] == ' ' || svgText[i + 1] == '\t')) {
                    i++
                }
            }
            i++
        }
        return builder.toString()
    }

    private fun extractFromWhitespace(
        svgText: String,
        svgStart: Int
    ): ByteArray {
        val positions = findWhitespacePositions(svgText, svgStart)
        val bits = mutableListOf<Int>()
        for (pos in positions) {
            if (pos + 1 < svgText.length) {
                when (svgText[pos + 1]) {
                    '\t' -> bits.add(1)
                    ' ' -> bits.add(0)
                }
            }
        }
        return fromBits(bits)
    }

    private fun countNumericAttributes(
        svgText: String,
        svgStart: Int
    ): Int {
        val body = stripComments(svgText.substring(svgStart))
        return NUMERIC_ATTR_REGEX.findAll(body).count()
    }

    private fun embedInAttributes(
        svgText: String,
        svgStart: Int,
        payload: ByteArray
    ): String {
        val bits = toBits(payload)
        val prefix = svgText.substring(0, svgStart)
        val body = svgText.substring(svgStart)
        val commentRanges = findCommentRanges(body)

        var bitIndex = 0
        val updatedBody =
            NUMERIC_ATTR_REGEX.replace(body) { match ->
                val insideComment = commentRanges.any { match.range.first in it }
                if (insideComment || bitIndex >= bits.size) {
                    match.value
                } else {
                    val attrPrefix = match.groupValues[1]
                    val value = match.groupValues[2]
                    val attrSuffix = match.groupValues[3]
                    val bit = bits[bitIndex]
                    bitIndex++

                    val modified =
                        if (value.contains('.')) {
                            val lastDigit = value.last().digitToInt()
                            val newLastDigit = (lastDigit and 0xFE) or bit
                            "${value.dropLast(1)}$newLastDigit"
                        } else {
                            "$value.$bit"
                        }
                    "$attrPrefix$modified$attrSuffix"
                }
            }

        require(bitIndex == bits.size) { "Insufficient SVG attribute capacity" }
        return prefix + updatedBody
    }

    private fun extractFromAttributes(
        svgText: String,
        svgStart: Int
    ): ByteArray {
        val body = stripComments(svgText.substring(svgStart))
        val bits = mutableListOf<Int>()
        for (match in NUMERIC_ATTR_REGEX.findAll(body)) {
            val value = match.groupValues[2]
            if (value.contains('.')) {
                val lastDigit = value.last().digitToIntOrNull() ?: 0
                bits.add(lastDigit and 1)
            } else {
                bits.add(0)
            }
        }
        return fromBits(bits)
    }

    private fun findCommentRanges(text: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var pos = 0
        while (pos < text.length) {
            val start = text.indexOf("<!--", pos)
            if (start < 0) break
            val end = text.indexOf("-->", start + 4)
            if (end < 0) break
            ranges.add(start until (end + 3))
            pos = end + 3
        }
        return ranges
    }

    private fun stripComments(text: String): String {
        val ranges = findCommentRanges(text)
        if (ranges.isEmpty()) return text
        val builder = StringBuilder(text.length)
        var cursor = 0
        for (range in ranges) {
            builder.append(text, cursor, range.first)
            cursor = range.last + 1
        }
        builder.append(text, cursor, text.length)
        return builder.toString()
    }

    private fun toBits(bytes: ByteArray): IntArray {
        val bits = IntArray(bytes.size * 8)
        var idx = 0
        for (byte in bytes) {
            for (bitPos in 7 downTo 0) {
                bits[idx++] = (byte.toInt() ushr bitPos) and 1
            }
        }
        return bits
    }

    private fun fromBits(bits: List<Int>): ByteArray {
        val byteCount = bits.size / 8
        val result = ByteArray(byteCount)
        for (byteIndex in 0 until byteCount) {
            var current = 0
            val base = byteIndex * 8
            for (j in 0 until 8) {
                current = (current shl 1) or bits[base + j]
            }
            result[byteIndex] = current.toByte()
        }
        return result
    }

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
        require(hex.length % 2 == 0) { "Malformed SVG comment hex string: odd length ${hex.length}" }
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
            else -> throw IllegalArgumentException("Invalid hex character in SVG payload: '$ch'")
        }
}
