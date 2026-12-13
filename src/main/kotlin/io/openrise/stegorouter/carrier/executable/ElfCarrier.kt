package io.openrise.stegorouter.carrier.executable

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.CarrierAlgorithm
import io.openrise.stegorouter.carrier.FileType

class ElfCarrier : CarrierAlgorithm {
    companion object {
        private val ELF_MAGIC = byteArrayOf(0x7F, 0x45, 0x4C, 0x46)
        private val STEGO_MAGIC = byteArrayOf(0x53, 0x54, 0x47, 0x52)
    }

    override fun embed(
        carrier: ByteArray,
        payload: ByteArray
    ): ByteArray {
        require(carrier.size >= 4) { "Invalid ELF file" }
        require(carrier.copyOfRange(0, 4).contentEquals(ELF_MAGIC)) { "Invalid ELF signature" }

        val result = ByteArray(carrier.size + payload.size + 8)
        System.arraycopy(carrier, 0, result, 0, carrier.size)
        System.arraycopy(payload, 0, result, carrier.size, payload.size)

        BinaryCodec.writeIntLE(result, carrier.size + payload.size, payload.size)
        System.arraycopy(STEGO_MAGIC, 0, result, carrier.size + payload.size + 4, 4)

        return result
    }

    override fun extract(carrier: ByteArray): ByteArray {
        require(carrier.size >= 4) { "Invalid ELF file" }
        require(carrier.copyOfRange(0, 4).contentEquals(ELF_MAGIC)) { "Invalid ELF signature" }
        require(carrier.size >= 8) { "File too small to contain payload" }

        val magicOffset = carrier.size - 4
        if (!carrier.copyOfRange(magicOffset, magicOffset + 4).contentEquals(STEGO_MAGIC)) {
            return ByteArray(0)
        }

        val payloadLength = BinaryCodec.readIntLE(carrier, carrier.size - 8)
        require(payloadLength >= 0 && payloadLength <= carrier.size - 8) {
            "Invalid payload length"
        }

        val payloadStart = carrier.size - 8 - payloadLength
        return carrier.copyOfRange(payloadStart, payloadStart + payloadLength)
    }

    override fun calculateCapacity(carrier: ByteArray): Long {
        require(carrier.size >= 4) { "Invalid ELF file" }
        require(carrier.copyOfRange(0, 4).contentEquals(ELF_MAGIC)) { "Invalid ELF signature" }

        return Int.MAX_VALUE.toLong()
    }

    override fun supportedType(): FileType = FileType.ELF
}
