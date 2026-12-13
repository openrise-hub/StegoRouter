package io.openrise.stegorouter.carrier.executable

import io.openrise.stegorouter.carrier.BinaryCodec
import io.openrise.stegorouter.carrier.FileType

class ExeCarrier : ExecutableOverlayCarrier() {
    companion object {
        private val DOS_MAGIC = byteArrayOf(0x4D, 0x5A)
        private val PE_MAGIC = byteArrayOf(0x50, 0x45, 0x00, 0x00)
        private const val MIN_DOS_HEADER_SIZE = 64
        private const val PE_POINTER_OFFSET = 60
    }

    override fun validateHeaderAndMinSize(carrier: ByteArray): Int {
        require(carrier.size >= MIN_DOS_HEADER_SIZE) { "Invalid EXE file: DOS header too short" }
        require(BinaryCodec.matchesAt(carrier, 0, DOS_MAGIC)) { "Invalid EXE signature" }

        val peOffset = BinaryCodec.readIntLE(carrier, PE_POINTER_OFFSET)
        require(peOffset >= MIN_DOS_HEADER_SIZE && peOffset.toLong() + PE_MAGIC.size.toLong() <= carrier.size.toLong()) {
            "Invalid PE header offset: $peOffset"
        }
        require(BinaryCodec.matchesAt(carrier, peOffset, PE_MAGIC)) { "Invalid PE signature" }
        return peOffset + PE_MAGIC.size
    }

    override fun supportedType(): FileType = FileType.EXE
}
