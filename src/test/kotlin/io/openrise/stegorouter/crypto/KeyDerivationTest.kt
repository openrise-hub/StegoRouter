package io.openrise.stegorouter.crypto

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class KeyDerivationTest {
    private val fastParams = KdfParameters(memoryKiB = 1024, iterations = 1, parallelism = 1)

    @Test
    fun `generate salt produces 16 bytes`() {
        val salt = KeyDerivation.generateSalt()
        assertEquals(16, salt.size)
    }

    @Test
    fun `generate salt produces unique values`() {
        val salt1 = KeyDerivation.generateSalt()
        val salt2 = KeyDerivation.generateSalt()
        assertFalse(salt1.contentEquals(salt2))
    }

    @Test
    fun `derive key produces 32 bytes`() {
        val password = "test-password".toCharArray()
        val salt = KeyDerivation.generateSalt()
        val key = KeyDerivation.deriveKey(password, salt, fastParams)
        assertEquals(32, key.size)
    }

    @Test
    fun `derive key with same password and salt produces same key`() {
        val password = "test-password".toCharArray()
        val salt = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
        val key1 = KeyDerivation.deriveKey(password, salt, fastParams)
        val key2 = KeyDerivation.deriveKey(password, salt, fastParams)
        assertContentEquals(key1, key2)
    }

    @Test
    fun `derive key with different passwords produces different keys`() {
        val salt = KeyDerivation.generateSalt()
        val key1 = KeyDerivation.deriveKey("password1".toCharArray(), salt, fastParams)
        val key2 = KeyDerivation.deriveKey("password2".toCharArray(), salt, fastParams)
        assertFalse(key1.contentEquals(key2))
    }

    @Test
    fun `derive key with different salts produces different keys`() {
        val password = "test-password".toCharArray()
        val salt1 = KeyDerivation.generateSalt()
        val salt2 = KeyDerivation.generateSalt()
        val key1 = KeyDerivation.deriveKey(password, salt1, fastParams)
        val key2 = KeyDerivation.deriveKey(password, salt2, fastParams)
        assertFalse(key1.contentEquals(key2))
    }

    @Test
    fun `derive key rejects empty password`() {
        val salt = KeyDerivation.generateSalt()
        assertFailsWith<IllegalArgumentException> {
            KeyDerivation.deriveKey(CharArray(0), salt, fastParams)
        }
    }

    @Test
    fun `derive key rejects invalid salt length`() {
        assertFailsWith<IllegalArgumentException> {
            KeyDerivation.deriveKey("password".toCharArray(), ByteArray(8), fastParams)
        }
    }

    @Test
    fun `kdf parameters reject out of range values`() {
        assertFailsWith<IllegalArgumentException> { KdfParameters(memoryKiB = 512) }
        assertFailsWith<IllegalArgumentException> { KdfParameters(memoryKiB = 1_000_000) }
        assertFailsWith<IllegalArgumentException> { KdfParameters(iterations = 0) }
        assertFailsWith<IllegalArgumentException> { KdfParameters(iterations = 100) }
        assertFailsWith<IllegalArgumentException> { KdfParameters(parallelism = 0) }
        assertFailsWith<IllegalArgumentException> { KdfParameters(parallelism = 16) }
    }

    @Test
    fun `wipe zeroes byte and char arrays`() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val chars = "secret".toCharArray()

        KeyDerivation.wipe(bytes)
        KeyDerivation.wipe(chars)

        assertContentEquals(ByteArray(4), bytes)
        assertContentEquals(CharArray(6), chars)
    }
}
