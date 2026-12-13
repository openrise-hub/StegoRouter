package io.openrise.stegorouter.engine

import io.openrise.stegorouter.carrier.FileType
import java.io.File

sealed class StegoError(
    val message: String
) {
    class InvalidInput(
        message: String
    ) : StegoError(message)

    class FileNotFound(
        val path: String
    ) : StegoError("File not found: $path")

    class NotAFile(
        val path: String
    ) : StegoError("Expected a regular file, not a directory: $path")

    class PathTraversal(
        val path: String
    ) : StegoError("Unsafe output path rejected: $path")

    class OutputAlreadyExists(
        val path: String
    ) : StegoError("Output file already exists (use --force to overwrite): $path")

    class UnsupportedCarrier(
        message: String
    ) : StegoError(message)

    class CapacityExceeded(
        val requiredBytes: Long,
        val availableBytes: Long,
        val format: String
    ) : StegoError("Payload too large for $format: $requiredBytes bytes > $availableBytes bytes capacity")

    class AuthenticationFailed(
        message: String
    ) : StegoError(message)

    class PayloadFormatError(
        message: String
    ) : StegoError(message)

    class IoError(
        message: String
    ) : StegoError(message)
}

sealed class StegoResult<out T> {
    data class Success<T>(
        val value: T
    ) : StegoResult<T>()

    data class Failure(
        val error: StegoError
    ) : StegoResult<Nothing>()
}

data class CapacityReport(
    val carrierFile: File,
    val fileType: FileType,
    val usableBytes: Long,
    val fileSizeBytes: Long
)

data class EmbedOutcome(
    val carrierFile: File,
    val outputFile: File,
    val fileType: FileType,
    val payloadSize: Long,
    val encodedPayloadSize: Long,
    val capacityBytes: Long,
    val elapsedMs: Long
)

data class ExtractOutcome(
    val carrierFile: File,
    val outputFile: File,
    val fileType: FileType,
    val payloadSize: Long,
    val elapsedMs: Long
)
