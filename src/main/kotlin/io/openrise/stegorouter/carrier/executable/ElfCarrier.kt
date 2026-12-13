package io.openrise.stegorouter.carrier.executable

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.FileType

class ElfCarrier : ExecutableOverlayCarrier() {
    companion object {
        private val ELF_MAGIC = byteArrayOf(0x7F, 0x45, 0x4C, 0x46)
        private const val ELF_CLASS_32 = 1
        private const val ELF_CLASS_64 = 2
        private const val ELF_HEADER_SIZE_32 = 52
        private const val ELF_HEADER_SIZE_64 = 64
    }

    override fun validateHeaderAndMinSize(carrier: ByteArray): Int {
        require(carrier.size >= ELF_HEADER_SIZE_32) { "Invalid ELF file: header too short" }
        require(BinaryCodec.matchesAt(carrier, 0, ELF_MAGIC)) { "Invalid ELF signature" }

        val eiClass = carrier[4].toInt() and 0xFF
        val eiData = carrier[5].toInt() and 0xFF
        require(eiData == 1 || eiData == 2) { "Invalid ELF endianness field: $eiData" }

        val minHeaderSize =
            when (eiClass) {
                ELF_CLASS_32 -> ELF_HEADER_SIZE_32
                ELF_CLASS_64 -> ELF_HEADER_SIZE_64
                else -> throw IllegalArgumentException("Invalid ELF class: $eiClass")
            }
        require(carrier.size >= minHeaderSize) { "Invalid ELF file: truncated header" }
        return minHeaderSize
    }

    override fun supportedType(): FileType = FileType.ELF
}
