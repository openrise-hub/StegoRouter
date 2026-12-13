package io.openrise.stegorouter.carrier

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class BinaryCodecTest {
    @Test
    fun `round trip little and big endian reads and writes`() {
        val buf = ByteArray(10)
        BinaryCodec.writeShortLE(buf, 0, 0xABCD)
        BinaryCodec.writeIntLE(buf, 2, 0x12345678)
        BinaryCodec.writeIntBE(buf, 6, 0x76543210)

        assertThat(BinaryCodec.readShortLE(buf, 0)).isEqualTo(0xABCD)
        assertThat(BinaryCodec.readIntLE(buf, 2)).isEqualTo(0x12345678)
        assertThat(BinaryCodec.readIntBE(buf, 6)).isEqualTo(0x76543210)
    }

    @Test
    fun `reject out of bounds reads and writes`() {
        val buf = ByteArray(3)
        assertThatThrownBy { BinaryCodec.readIntLE(buf, 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { BinaryCodec.readIntBE(buf, -1) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { BinaryCodec.writeShortLE(buf, 2, 1) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `payload framing round trips and rejects corrupted lengths`() {
        val payload = "framed-data".toByteArray()
        val framed = PayloadFraming.frame(payload)
        assertThat(PayloadFraming.parsePayloadLength(framed, 100)).isEqualTo(payload.size)
        assertThat(PayloadFraming.parsePayloadLength(ByteArray(8), 100)).isNull()

        val corrupted = framed.copyOf()
        BinaryCodec.writeIntBE(corrupted, 4, 500)
        assertThatThrownBy { PayloadFraming.parsePayloadLength(corrupted, 100) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }
}
