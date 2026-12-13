package io.openrise.stegorouter.payload

import io.openrise.stegorouter.compression.GzipCompressor
import io.openrise.stegorouter.crypto.AesGcmCipher
import io.openrise.stegorouter.crypto.KdfParameters
import io.openrise.stegorouter.crypto.KeyDerivation

object PayloadProcessor {
    private val ENVELOPE_MAGIC = byteArrayOf(0x53, 0x52)
    const val ENVELOPE_VERSION: Byte = 1
    const val KDF_ARGON2ID: Byte = 1
    const val HEADER_LENGTH = 11
    const val HEADER_AND_SALT_LENGTH = HEADER_LENGTH + KeyDerivation.SALT_LENGTH_BYTES
    const val MIN_ENVELOPE_LENGTH = HEADER_AND_SALT_LENGTH + AesGcmCipher.MIN_CIPHERTEXT_BYTES

    fun prepare(
        data: ByteArray,
        password: CharArray,
        kdfParameters: KdfParameters = KdfParameters()
    ): ByteArray {
        require(password.isNotEmpty()) { "Password must not be empty" }

        val compressed = GzipCompressor.compress(data)
        val salt = KeyDerivation.generateSalt()
        val headerAndSalt = encodeHeaderAndSalt(kdfParameters, salt)
        val key = KeyDerivation.deriveKey(password, salt, kdfParameters)
        return try {
            val encrypted = AesGcmCipher.encrypt(compressed, key, headerAndSalt)
            headerAndSalt + encrypted
        } finally {
            KeyDerivation.wipe(key)
            KeyDerivation.wipe(compressed)
        }
    }

    fun recover(
        data: ByteArray,
        password: CharArray,
        maxDecompressedBytes: Int = GzipCompressor.DEFAULT_MAX_DECOMPRESSED_BYTES
    ): ByteArray {
        require(password.isNotEmpty()) { "Password must not be empty" }
        require(data.size >= MIN_ENVELOPE_LENGTH) { "Invalid payload envelope: data too short" }
        require(data[0] == ENVELOPE_MAGIC[0] && data[1] == ENVELOPE_MAGIC[1]) {
            "Invalid payload envelope: unrecognized magic header"
        }
        require(data[2] == ENVELOPE_VERSION) {
            "Unsupported payload envelope version: ${data[2].toInt() and 0xFF}"
        }
        require(data[3] == KDF_ARGON2ID) {
            "Unsupported KDF identifier: ${data[3].toInt() and 0xFF}"
        }

        val kdfParameters = decodeKdfParameters(data)
        val headerAndSalt = data.copyOfRange(0, HEADER_AND_SALT_LENGTH)
        val salt = data.copyOfRange(HEADER_LENGTH, HEADER_AND_SALT_LENGTH)
        val encrypted = data.copyOfRange(HEADER_AND_SALT_LENGTH, data.size)

        val key = KeyDerivation.deriveKey(password, salt, kdfParameters)
        val decrypted =
            try {
                AesGcmCipher.decrypt(encrypted, key, headerAndSalt)
            } finally {
                KeyDerivation.wipe(key)
            }

        return try {
            GzipCompressor.decompress(decrypted, maxDecompressedBytes)
        } finally {
            KeyDerivation.wipe(decrypted)
        }
    }

    private fun encodeHeaderAndSalt(
        kdfParameters: KdfParameters,
        salt: ByteArray
    ): ByteArray {
        val buffer = ByteArray(HEADER_AND_SALT_LENGTH)
        buffer[0] = ENVELOPE_MAGIC[0]
        buffer[1] = ENVELOPE_MAGIC[1]
        buffer[2] = ENVELOPE_VERSION
        buffer[3] = KDF_ARGON2ID
        buffer[4] = (kdfParameters.memoryKiB ushr 24).toByte()
        buffer[5] = (kdfParameters.memoryKiB ushr 16).toByte()
        buffer[6] = (kdfParameters.memoryKiB ushr 8).toByte()
        buffer[7] = kdfParameters.memoryKiB.toByte()
        buffer[8] = (kdfParameters.iterations ushr 8).toByte()
        buffer[9] = kdfParameters.iterations.toByte()
        buffer[10] = kdfParameters.parallelism.toByte()
        System.arraycopy(salt, 0, buffer, HEADER_LENGTH, salt.size)
        return buffer
    }

    private fun decodeKdfParameters(data: ByteArray): KdfParameters {
        val memoryKiB =
            ((data[4].toInt() and 0xFF) shl 24) or
                ((data[5].toInt() and 0xFF) shl 16) or
                ((data[6].toInt() and 0xFF) shl 8) or
                (data[7].toInt() and 0xFF)
        val iterations = ((data[8].toInt() and 0xFF) shl 8) or (data[9].toInt() and 0xFF)
        val parallelism = data[10].toInt() and 0xFF
        return KdfParameters(
            memoryKiB = memoryKiB,
            iterations = iterations,
            parallelism = parallelism
        )
    }
}
