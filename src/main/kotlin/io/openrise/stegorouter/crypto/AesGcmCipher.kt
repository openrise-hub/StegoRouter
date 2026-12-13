package io.openrise.stegorouter.crypto

import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.modes.GCMBlockCipher
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.security.SecureRandom

object AesGcmCipher {
    const val IV_LENGTH_BYTES = 12
    const val TAG_LENGTH_BYTES = 16
    const val TAG_LENGTH_BITS = 128
    const val KEY_LENGTH_BYTES = 32
    const val MIN_CIPHERTEXT_BYTES = IV_LENGTH_BYTES + TAG_LENGTH_BYTES

    fun encrypt(
        data: ByteArray,
        key: ByteArray,
        associatedData: ByteArray = ByteArray(0)
    ): ByteArray {
        require(key.size == KEY_LENGTH_BYTES) { "AES-256 key must be exactly $KEY_LENGTH_BYTES bytes" }

        val iv = ByteArray(IV_LENGTH_BYTES)
        SecureRandom().nextBytes(iv)

        val cipher = GCMBlockCipher.newInstance(AESEngine.newInstance())
        val parameters = AEADParameters(KeyParameter(key), TAG_LENGTH_BITS, iv, associatedData)
        cipher.init(true, parameters)

        val ciphertext = ByteArray(cipher.getOutputSize(data.size))
        var offset = cipher.processBytes(data, 0, data.size, ciphertext, 0)
        offset += cipher.doFinal(ciphertext, offset)

        return iv + ciphertext.copyOf(offset)
    }

    fun decrypt(
        encryptedData: ByteArray,
        key: ByteArray,
        associatedData: ByteArray = ByteArray(0)
    ): ByteArray {
        require(key.size == KEY_LENGTH_BYTES) { "AES-256 key must be exactly $KEY_LENGTH_BYTES bytes" }
        require(encryptedData.size >= MIN_CIPHERTEXT_BYTES) {
            "Encrypted data too short: minimum $MIN_CIPHERTEXT_BYTES bytes required"
        }

        val iv = encryptedData.copyOfRange(0, IV_LENGTH_BYTES)
        val ciphertext = encryptedData.copyOfRange(IV_LENGTH_BYTES, encryptedData.size)

        val cipher = GCMBlockCipher.newInstance(AESEngine.newInstance())
        val parameters = AEADParameters(KeyParameter(key), TAG_LENGTH_BITS, iv, associatedData)
        cipher.init(false, parameters)

        val outputSize = cipher.getOutputSize(ciphertext.size)
        require(outputSize >= 0) { "Invalid encrypted data size" }

        val plaintext = ByteArray(outputSize)
        var offset = cipher.processBytes(ciphertext, 0, ciphertext.size, plaintext, 0)
        offset += cipher.doFinal(plaintext, offset)

        return plaintext.copyOf(offset)
    }
}
