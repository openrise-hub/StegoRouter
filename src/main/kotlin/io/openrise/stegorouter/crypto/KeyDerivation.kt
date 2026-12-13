package io.openrise.stegorouter.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom

data class KdfParameters(
    val memoryKiB: Int = DEFAULT_MEMORY_KIB,
    val iterations: Int = DEFAULT_ITERATIONS,
    val parallelism: Int = DEFAULT_PARALLELISM
) {
    init {
        require(memoryKiB in MIN_MEMORY_KIB..MAX_MEMORY_KIB) {
            "Argon2 memory must be between $MIN_MEMORY_KIB and $MAX_MEMORY_KIB KiB"
        }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) {
            "Argon2 iterations must be between $MIN_ITERATIONS and $MAX_ITERATIONS"
        }
        require(parallelism in MIN_PARALLELISM..MAX_PARALLELISM) {
            "Argon2 parallelism must be between $MIN_PARALLELISM and $MAX_PARALLELISM"
        }
    }

    companion object {
        const val DEFAULT_MEMORY_KIB = 19456
        const val DEFAULT_ITERATIONS = 2
        const val DEFAULT_PARALLELISM = 1
        const val MIN_MEMORY_KIB = 1024
        const val MAX_MEMORY_KIB = 262144
        const val MIN_ITERATIONS = 1
        const val MAX_ITERATIONS = 20
        const val MIN_PARALLELISM = 1
        const val MAX_PARALLELISM = 8
    }
}

object KeyDerivation {
    const val KEY_LENGTH_BYTES = 32
    const val SALT_LENGTH_BYTES = 16

    fun generateSalt(): ByteArray {
        val salt = ByteArray(SALT_LENGTH_BYTES)
        SecureRandom().nextBytes(salt)
        return salt
    }

    fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        parameters: KdfParameters = KdfParameters()
    ): ByteArray {
        require(password.isNotEmpty()) { "Password must not be empty" }
        require(salt.size == SALT_LENGTH_BYTES) { "Salt must be exactly $SALT_LENGTH_BYTES bytes" }

        val passwordBytes = charsToUtf8Bytes(password)
        return try {
            val argon2Parameters =
                Argon2Parameters
                    .Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(salt)
                    .withMemoryAsKB(parameters.memoryKiB)
                    .withIterations(parameters.iterations)
                    .withParallelism(parameters.parallelism)
                    .build()

            val generator = Argon2BytesGenerator()
            generator.init(argon2Parameters)
            val key = ByteArray(KEY_LENGTH_BYTES)
            generator.generateBytes(passwordBytes, key)
            key
        } finally {
            wipe(passwordBytes)
        }
    }

    fun wipe(bytes: ByteArray) {
        bytes.fill(0)
    }

    fun wipe(chars: CharArray) {
        chars.fill('\u0000')
    }

    private fun charsToUtf8Bytes(chars: CharArray): ByteArray {
        val encoder =
            Charsets.UTF_8
                .newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
        val byteBuffer = encoder.encode(CharBuffer.wrap(chars))
        val result = ByteArray(byteBuffer.remaining())
        byteBuffer.get(result)
        if (byteBuffer.hasArray()) {
            byteBuffer.array().fill(0)
        }
        return result
    }
}
