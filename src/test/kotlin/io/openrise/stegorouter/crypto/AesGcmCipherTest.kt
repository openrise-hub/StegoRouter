package io.openrise.stegorouter.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class AesGcmCipherTest {
    private val fastParams = KdfParameters(memoryKiB = 1024, iterations = 1, parallelism = 1)

    private fun testKey(password: String = "password"): ByteArray =
        KeyDerivation.deriveKey(password.toCharArray(), KeyDerivation.generateSalt(), fastParams)

    @Test
    fun `encrypt and decrypt empty data`() {
        val data = ByteArray(0)
        val key = testKey()
        val encrypted = AesGcmCipher.encrypt(data, key)
        val decrypted = AesGcmCipher.decrypt(encrypted, key)
        assertContentEquals(data, decrypted)
    }

    @Test
    fun `encrypt and decrypt text data`() {
        val data = "Hello, AES-GCM!".toByteArray()
        val key = testKey()
        val encrypted = AesGcmCipher.encrypt(data, key)
        val decrypted = AesGcmCipher.decrypt(encrypted, key)
        assertContentEquals(data, decrypted)
    }

    @Test
    fun `encrypt and decrypt binary data`() {
        val data = ByteArray(1024) { it.toByte() }
        val key = testKey()
        val encrypted = AesGcmCipher.encrypt(data, key)
        val decrypted = AesGcmCipher.decrypt(encrypted, key)
        assertContentEquals(data, decrypted)
    }

    @Test
    fun `encrypt and decrypt large payload`() {
        val data = ByteArray(1024 * 1024) { (it % 256).toByte() }
        val key = testKey()
        val encrypted = AesGcmCipher.encrypt(data, key)
        val decrypted = AesGcmCipher.decrypt(encrypted, key)
        assertContentEquals(data, decrypted)
    }

    @Test
    fun `encrypted data includes IV and tag`() {
        val data = "test".toByteArray()
        val key = testKey()
        val encrypted = AesGcmCipher.encrypt(data, key)
        assert(encrypted.size == AesGcmCipher.MIN_CIPHERTEXT_BYTES + data.size)
    }

    @Test
    fun `multiple encryptions produce different ciphertexts`() {
        val data = "test".toByteArray()
        val key = testKey()
        val encrypted1 = AesGcmCipher.encrypt(data, key)
        val encrypted2 = AesGcmCipher.encrypt(data, key)
        assertFalse(encrypted1.contentEquals(encrypted2))
    }

    @Test
    fun `decrypt with wrong key fails`() {
        val data = "test".toByteArray()
        val key1 = testKey("password1")
        val key2 = testKey("password2")
        val encrypted = AesGcmCipher.encrypt(data, key1)
        assertFailsWith<Exception> {
            AesGcmCipher.decrypt(encrypted, key2)
        }
    }

    @Test
    fun `decrypt tampered data fails`() {
        val data = "test".toByteArray()
        val key = testKey()
        val encrypted = AesGcmCipher.encrypt(data, key)
        encrypted[encrypted.size - 1] = (encrypted[encrypted.size - 1].toInt() xor 0xFF).toByte()
        assertFailsWith<Exception> {
            AesGcmCipher.decrypt(encrypted, key)
        }
    }

    @Test
    fun `decrypt with mismatched associated data fails`() {
        val data = "authenticated".toByteArray()
        val key = testKey()
        val aad = "header-v1".toByteArray()
        val encrypted = AesGcmCipher.encrypt(data, key, aad)

        assertContentEquals(data, AesGcmCipher.decrypt(encrypted, key, aad))
        assertFailsWith<Exception> {
            AesGcmCipher.decrypt(encrypted, key, "header-v2".toByteArray())
        }
    }

    @Test
    fun `decrypt invalid data fails`() {
        val key = testKey()
        val invalidData = ByteArray(10)
        assertFailsWith<IllegalArgumentException> {
            AesGcmCipher.decrypt(invalidData, key)
        }
    }

    @Test
    fun `decrypt truncated ciphertext shorter than iv plus tag throws IllegalArgumentException`() {
        val key = testKey()
        for (size in 0 until AesGcmCipher.MIN_CIPHERTEXT_BYTES) {
            assertFailsWith<IllegalArgumentException> {
                AesGcmCipher.decrypt(ByteArray(size), key)
            }
        }
    }

    @Test
    fun `encrypt and decrypt reject invalid key sizes`() {
        assertFailsWith<IllegalArgumentException> {
            AesGcmCipher.encrypt("test".toByteArray(), ByteArray(16))
        }
        assertFailsWith<IllegalArgumentException> {
            AesGcmCipher.decrypt(ByteArray(AesGcmCipher.MIN_CIPHERTEXT_BYTES), ByteArray(16))
        }
    }
}
