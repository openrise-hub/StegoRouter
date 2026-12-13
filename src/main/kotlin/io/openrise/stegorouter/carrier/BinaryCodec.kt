package io.openrise.stegorouter.carrier

object BinaryCodec {
    fun readShortLE(
        data: ByteArray,
        offset: Int
    ): Int {
        checkBounds(data, offset, 2)
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8)
    }

    fun writeShortLE(
        data: ByteArray,
        offset: Int,
        value: Int
    ) {
        checkBounds(data, offset, 2)
        data[offset] = value.toByte()
        data[offset + 1] = (value ushr 8).toByte()
    }

    fun readIntLE(
        data: ByteArray,
        offset: Int
    ): Int {
        checkBounds(data, offset, 4)
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }

    fun writeIntLE(
        data: ByteArray,
        offset: Int,
        value: Int
    ) {
        checkBounds(data, offset, 4)
        data[offset] = value.toByte()
        data[offset + 1] = (value ushr 8).toByte()
        data[offset + 2] = (value ushr 16).toByte()
        data[offset + 3] = (value ushr 24).toByte()
    }

    fun readIntBE(
        data: ByteArray,
        offset: Int
    ): Int {
        checkBounds(data, offset, 4)
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }

    fun writeIntBE(
        data: ByteArray,
        offset: Int,
        value: Int
    ) {
        checkBounds(data, offset, 4)
        data[offset] = (value ushr 24).toByte()
        data[offset + 1] = (value ushr 16).toByte()
        data[offset + 2] = (value ushr 8).toByte()
        data[offset + 3] = value.toByte()
    }

    fun matchesAt(
        data: ByteArray,
        offset: Int,
        expected: ByteArray
    ): Boolean {
        if (offset < 0 || offset.toLong() + expected.size.toLong() > data.size.toLong()) {
            return false
        }
        for (i in expected.indices) {
            if (data[offset + i] != expected[i]) return false
        }
        return true
    }

    private fun checkBounds(
        data: ByteArray,
        offset: Int,
        length: Int
    ) {
        require(offset >= 0 && offset.toLong() + length.toLong() <= data.size.toLong()) {
            "Binary read/write out of bounds: offset=$offset, length=$length, size=${data.size}"
        }
    }
}
