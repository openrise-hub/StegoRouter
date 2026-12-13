package io.openrise.stegorouter.payload

import io.openrise.stegorouter.crypto.KdfParameters
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PayloadProcessorTest {
    private val fastParams = KdfParameters(memoryKiB = 1024, iterations = 1, parallelism = 1)

    @Test
    fun `prepare and recover empty data`() {
        val data = ByteArray(0)
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password, fastParams)
        val recovered = PayloadProcessor.recover(prepared, password)
        assertContentEquals(data, recovered)
    }

    @Test
    fun `prepare and recover text data with default Argon2id parameters`() {
        val data = "Hello, PayloadProcessor!".toByteArray()
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password)
        val recovered = PayloadProcessor.recover(prepared, password)
        assertContentEquals(data, recovered)
    }

    @Test
    fun `prepare and recover binary data`() {
        val data = ByteArray(1024) { it.toByte() }
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password, fastParams)
        val recovered = PayloadProcessor.recover(prepared, password)
        assertContentEquals(data, recovered)
    }

    @Test
    fun `prepare and recover large payload`() {
        val data = ByteArray(1024 * 1024) { (it % 256).toByte() }
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password, fastParams)
        val recovered = PayloadProcessor.recover(prepared, password)
        assertContentEquals(data, recovered)
    }

    @Test
    fun `recover with wrong password fails`() {
        val data = "test".toByteArray()
        val prepared = PayloadProcessor.prepare(data, "password1".toCharArray(), fastParams)
        assertFailsWith<Exception> {
            PayloadProcessor.recover(prepared, "password2".toCharArray())
        }
    }

    @Test
    fun `recover invalid data fails`() {
        val invalidData = ByteArray(10)
        assertFailsWith<IllegalArgumentException> {
            PayloadProcessor.recover(invalidData, "password".toCharArray())
        }
    }

    @Test
    fun `prepare writes versioned binary header`() {
        val data = "test".toByteArray()
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password, fastParams)
        assert(prepared.size >= PayloadProcessor.MIN_ENVELOPE_LENGTH)
        assertEquals(0x53.toByte(), prepared[0])
        assertEquals(0x52.toByte(), prepared[1])
        assertEquals(PayloadProcessor.ENVELOPE_VERSION, prepared[2])
        assertEquals(PayloadProcessor.KDF_ARGON2ID, prepared[3])
    }

    @Test
    fun `tampering with header or salt fails authenticated decryption`() {
        val data = "sensitive".toByteArray()
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password, fastParams)

        val tamperedSalt = prepared.copyOf()
        tamperedSalt[PayloadProcessor.HEADER_LENGTH] = (tamperedSalt[PayloadProcessor.HEADER_LENGTH].toInt() xor 1).toByte()
        assertFailsWith<Exception> {
            PayloadProcessor.recover(tamperedSalt, password)
        }

        val tamperedIterations = prepared.copyOf()
        tamperedIterations[9] = 2
        assertFailsWith<Exception> {
            PayloadProcessor.recover(tamperedIterations, password)
        }
    }

    @Test
    fun `recover rejects malicious KDF parameters before running Argon2`() {
        val data = "test".toByteArray()
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password, fastParams)
        val hugeMemory = 1_000_000
        prepared[4] = (hugeMemory ushr 24).toByte()
        prepared[5] = (hugeMemory ushr 16).toByte()
        prepared[6] = (hugeMemory ushr 8).toByte()
        prepared[7] = hugeMemory.toByte()

        assertFailsWith<IllegalArgumentException> {
            PayloadProcessor.recover(prepared, password)
        }
    }

    @Test
    fun `recover enforces maxDecompressedBytes limit`() {
        val data = ByteArray(8192) { 0x41 }
        val password = "test-password".toCharArray()
        val prepared = PayloadProcessor.prepare(data, password, fastParams)

        assertFailsWith<IllegalArgumentException> {
            PayloadProcessor.recover(prepared, password, maxDecompressedBytes = 1024)
        }
    }

    @Test
    fun `multiple preparations produce different outputs`() {
        val data = "test".toByteArray()
        val password = "test-password".toCharArray()
        val prepared1 = PayloadProcessor.prepare(data, password, fastParams)
        val prepared2 = PayloadProcessor.prepare(data, password, fastParams)
        assert(!prepared1.contentEquals(prepared2))
    }
}
