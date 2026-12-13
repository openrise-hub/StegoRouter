package io.openrise.stegorouter.carrier

object PayloadFraming {
    const val HEADER_SIZE = 8
    private val MAGIC = byteArrayOf(0x53, 0x52, 0x50, 0x46)

    fun frame(payload: ByteArray): ByteArray {
        val framed = ByteArray(HEADER_SIZE + payload.size)
        System.arraycopy(MAGIC, 0, framed, 0, MAGIC.size)
        BinaryCodec.writeIntBE(framed, MAGIC.size, payload.size)
        System.arraycopy(payload, 0, framed, HEADER_SIZE, payload.size)
        return framed
    }

    fun parsePayloadLength(
        header: ByteArray,
        maxPayloadLength: Long
    ): Int? {
        if (header.size < HEADER_SIZE) return null
        if (!BinaryCodec.matchesAt(header, 0, MAGIC)) return null
        val length = BinaryCodec.readIntBE(header, MAGIC.size)
        require(length >= 0 && length.toLong() <= maxPayloadLength) {
            "Corrupted framed payload length: $length (max $maxPayloadLength)"
        }
        return length
    }
}
