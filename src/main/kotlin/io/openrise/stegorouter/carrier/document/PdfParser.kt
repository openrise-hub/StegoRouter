package io.openrise.stegorouter.carrier.document

class PdfParser {
    data class PdfTrailerInfo(
        val version: String,
        val prevXrefOffset: Long,
        val nextObjectNumber: Int,
        val rootReference: String,
        val infoReference: String?,
        val idEntry: String?
    )

    companion object {
        private val STARTXREF_REGEX = Regex("""startxref\s+(\d+)""")
        private val SIZE_REGEX = Regex("""/Size\s+(\d+)""")
        private val ROOT_REGEX = Regex("""/Root\s+(\d+\s+\d+\s+R)""")
        private val INFO_REGEX = Regex("""/Info\s+(\d+\s+\d+\s+R)""")
        private val ID_REGEX = Regex("""/ID\s*(\[[^]]*])""")
        private val OBJ_NUMBER_REGEX = Regex("""(\d+)\s+\d+\s+obj\b""")
    }

    fun parseTrailer(data: ByteArray): PdfTrailerInfo {
        val text = String(data, Charsets.ISO_8859_1)
        require(text.startsWith("%PDF-")) { "Invalid PDF file" }

        val lineEnd = text.indexOfAny(charArrayOf('\r', '\n'))
        val version =
            if (lineEnd > 5) {
                text.substring(5, lineEnd).trim()
            } else {
                "1.4"
            }

        val lastStartXref = text.lastIndexOf("startxref")
        require(lastStartXref >= 0) { "PDF startxref not found" }

        val xrefMatch = requireNotNull(STARTXREF_REGEX.find(text, lastStartXref)) { "Invalid PDF startxref offset" }
        val prevXrefOffset = requireNotNull(xrefMatch.groupValues[1].toLongOrNull()) { "Invalid PDF startxref offset" }
        require(prevXrefOffset in 0L until data.size.toLong()) {
            "PDF startxref offset out of bounds: $prevXrefOffset"
        }

        val dictionaryText = extractTrailerDictionary(text, lastStartXref, prevXrefOffset.toInt())
        val rootReference =
            requireNotNull(
                ROOT_REGEX.find(dictionaryText)?.groupValues?.get(1)
                    ?: ROOT_REGEX
                        .findAll(text)
                        .lastOrNull()
                        ?.groupValues
                        ?.get(1)
            ) { "PDF trailer missing /Root reference" }

        val maxObjectNumber =
            OBJ_NUMBER_REGEX
                .findAll(text)
                .mapNotNull { it.groupValues[1].toIntOrNull() }
                .maxOrNull() ?: 0
        val declaredSize =
            SIZE_REGEX
                .find(dictionaryText)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull() ?: 0
        val nextObjectNumber = maxOf(declaredSize, maxObjectNumber + 1, 1)

        val infoReference = INFO_REGEX.find(dictionaryText)?.groupValues?.get(1)
        val idEntry = ID_REGEX.find(dictionaryText)?.groupValues?.get(1)

        return PdfTrailerInfo(
            version = version,
            prevXrefOffset = prevXrefOffset,
            nextObjectNumber = nextObjectNumber,
            rootReference = rootReference,
            infoReference = infoReference,
            idEntry = idEntry
        )
    }

    private fun extractTrailerDictionary(
        text: String,
        lastStartXref: Int,
        prevXrefOffset: Int
    ): String {
        val lastTrailer = text.lastIndexOf("trailer", lastStartXref)
        if (lastTrailer >= 0) {
            val dictStart = text.indexOf("<<", lastTrailer)
            if (dictStart in 0 until lastStartXref) {
                return text.substring(dictStart, lastStartXref)
            }
        }

        val xrefDictStart = text.indexOf("<<", prevXrefOffset)
        if (xrefDictStart in 0 until lastStartXref) {
            val streamPos = text.indexOf("stream", xrefDictStart)
            val endPos = if (streamPos in xrefDictStart until lastStartXref) streamPos else lastStartXref
            return text.substring(xrefDictStart, endPos)
        }

        return ""
    }
}
