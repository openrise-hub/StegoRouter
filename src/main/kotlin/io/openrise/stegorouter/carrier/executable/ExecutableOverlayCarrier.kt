package io.openrise.stegorouter.carrier.executable

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.BoundaryValidator
import io.openrise.stegorouter.carrier.CarrierAlgorithm

abstract class ExecutableOverlayCarrier : CarrierAlgorithm {
    companion object {
        private val STEGO_MAGIC = byteArrayOf(0x53, 0x54, 0x47, 0x52)
        private const val TRAILER_SIZE = 8
        const val MAX_OUTPUT_BYTES = 512L * 1024L * 1024L
    }

    protected abstract fun validateHeaderAndMinSize(carrier: ByteArray): Int

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        validateHeaderAndMinSize(carrier)
        val capacityBytes = calculateCapacity(carrier)
        BoundaryValidator.validateCapacity(payload.size, capacityBytes, supportedType().name)

        val totalSize = carrier.size.toLong() + payload.size.toLong() + TRAILER_SIZE.toLong()
        require(totalSize <= MAX_OUTPUT_BYTES && totalSize <= Int.MAX_VALUE.toLong()) {
            "Embedded executable exceeds maximum output size"
        }

        val result = ByteArray(totalSize.toInt())
        System.arraycopy(carrier, 0, result, 0, carrier.size)
        System.arraycopy(payload, 0, result, carrier.size, payload.size)
        BinaryCodec.writeIntLE(result, carrier.size + payload.size, payload.size)
        System.arraycopy(STEGO_MAGIC, 0, result, carrier.size + payload.size + 4, STEGO_MAGIC.size)
        return result
    }

    override fun extract(carrier: ByteArray): ByteArray {
        val minHeaderSize = validateHeaderAndMinSize(carrier)
        if (carrier.size.toLong() < minHeaderSize.toLong() + TRAILER_SIZE.toLong()) {
            return ByteArray(0)
        }

        val magicOffset = carrier.size - STEGO_MAGIC.size
        if (!BinaryCodec.matchesAt(carrier, magicOffset, STEGO_MAGIC)) {
            return ByteArray(0)
        }

        val payloadLength = BinaryCodec.readIntLE(carrier, carrier.size - TRAILER_SIZE)
        val payloadStart = carrier.size.toLong() - TRAILER_SIZE.toLong() - payloadLength.toLong()
        require(payloadLength >= 0 && payloadStart >= minHeaderSize.toLong()) {
            "Invalid overlay payload length: $payloadLength"
        }

        return carrier.copyOfRange(payloadStart.toInt(), payloadStart.toInt() + payloadLength)
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        validateHeaderAndMinSize(carrier)
        return maxOf(0L, MAX_OUTPUT_BYTES - carrier.size.toLong() - TRAILER_SIZE.toLong())
    }
}
