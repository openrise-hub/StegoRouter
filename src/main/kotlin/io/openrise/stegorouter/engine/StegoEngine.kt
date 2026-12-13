package io.openrise.stegorouter.engine

import io.openrise.stegorouter.capacity.CapacityCalculator
import io.openrise.stegorouter.carrier.CarrierAlgorithm
import io.openrise.stegorouter.carrier.PayloadCapacityException
import io.openrise.stegorouter.carrier.archive.ZipCarrier
import io.openrise.stegorouter.carrier.audio.WavCarrier
import io.openrise.stegorouter.carrier.document.PdfCarrier
import io.openrise.stegorouter.carrier.document.SvgCarrier
import io.openrise.stegorouter.carrier.executable.ElfCarrier
import io.openrise.stegorouter.carrier.executable.ExeCarrier
import io.openrise.stegorouter.carrier.image.BmpCarrier
import io.openrise.stegorouter.carrier.image.PngCarrier
import io.openrise.stegorouter.crypto.KdfParameters
import io.openrise.stegorouter.crypto.KeyDerivation
import io.openrise.stegorouter.payload.PayloadProcessor
import io.openrise.stegorouter.routing.RoutingFactory
import io.openrise.stegorouter.routing.UnsupportedFileTypeException
import io.openrise.stegorouter.validation.MagicByteValidator
import org.bouncycastle.crypto.InvalidCipherTextException
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class StegoEngine(
    private val kdfParameters: KdfParameters = KdfParameters(),
    carriers: List<CarrierAlgorithm> = defaultCarriers()
) {
    private val routingFactory = RoutingFactory()
    private val capacityCalculator = CapacityCalculator()

    init {
        for (carrier in carriers) {
            routingFactory.register(carrier)
            capacityCalculator.register(carrier)
        }
    }

    companion object {
        fun defaultCarriers(): List<CarrierAlgorithm> =
            listOf(
                PngCarrier(),
                BmpCarrier(),
                WavCarrier(),
                ZipCarrier(),
                PdfCarrier(),
                SvgCarrier(),
                ExeCarrier(),
                ElfCarrier()
            )

        fun defaultEmbeddedOutputFile(
            carrierFile: File,
            outputDir: File? = null
        ): File {
            val baseDir = outputDir ?: carrierFile.parentFile ?: File(".")
            val ext = carrierFile.extension
            val outputName =
                if (ext.isEmpty()) {
                    "${carrierFile.name}_stego"
                } else {
                    "${carrierFile.nameWithoutExtension}_stego.$ext"
                }
            return File(baseDir, outputName)
        }

        fun defaultExtractedOutputFile(
            carrierFile: File,
            outputDir: File? = null
        ): File {
            val baseDir = outputDir ?: carrierFile.parentFile ?: File(".")
            val baseName = carrierFile.nameWithoutExtension.ifEmpty { carrierFile.name }
            return File(baseDir, "${baseName}_extracted.bin")
        }

        fun resolveOutputFile(
            outputDir: File,
            filename: String
        ): StegoResult<File> {
            val trimmed = filename.trim()
            if (trimmed.isEmpty()) {
                return StegoResult.Failure(StegoError.InvalidInput("Output filename must not be blank"))
            }
            if (isUnsafeFilename(trimmed)) {
                return StegoResult.Failure(StegoError.PathTraversal(filename))
            }

            return try {
                val canonicalDir = outputDir.canonicalFile
                val resolved = File(canonicalDir, trimmed).canonicalFile
                if (resolved.parentFile != canonicalDir) {
                    StegoResult.Failure(StegoError.PathTraversal(filename))
                } else {
                    StegoResult.Success(resolved)
                }
            } catch (e: IOException) {
                StegoResult.Failure(StegoError.IoError("Failed to resolve output path: ${e.message}"))
            }
        }

        private fun isUnsafeFilename(name: String): Boolean {
            val isDotEntry = name == "." || name == ".."
            val hasSeparator = name.contains('/') || name.contains('\\')
            return isDotEntry || hasSeparator || File(name).isAbsolute
        }
    }

    fun inspectCapacity(carrierFile: File): StegoResult<CapacityReport> {
        val fileError = validateReadableFile(carrierFile)
        if (fileError != null) return StegoResult.Failure(fileError)

        return try {
            val carrierData = carrierFile.readBytes()
            val fileType = MagicByteValidator.validate(carrierData)
            val usableBytes = capacityCalculator.calculateCapacity(carrierData)
            StegoResult.Success(
                CapacityReport(
                    carrierFile = carrierFile,
                    fileType = fileType,
                    usableBytes = usableBytes,
                    fileSizeBytes = carrierData.size.toLong()
                )
            )
        } catch (e: Exception) {
            StegoResult.Failure(mapException(e))
        }
    }

    fun embed(
        carrierFile: File,
        payload: ByteArray,
        password: CharArray,
        outputFile: File,
        forceOverwrite: Boolean = false,
        progress: (Double, String) -> Unit = { _, _ -> }
    ): StegoResult<EmbedOutcome> {
        val startTime = System.currentTimeMillis()
        val fileError = validateReadableFile(carrierFile)
        if (fileError != null) return StegoResult.Failure(fileError)
        if (password.isEmpty()) return StegoResult.Failure(StegoError.InvalidInput("Password must not be empty"))
        val outputError = validateOutputTarget(outputFile, forceOverwrite)
        if (outputError != null) return StegoResult.Failure(outputError)

        var preparedPayload: ByteArray? = null
        return try {
            progress(0.1, "Reading carrier file...")
            val carrierData = carrierFile.readBytes()

            progress(0.25, "Detecting carrier format...")
            val algorithm = routingFactory.resolve(carrierData)
            val fileType = algorithm.supportedType()
            val capacityBytes = capacityCalculator.calculateCapacity(carrierData)

            progress(0.45, "Compressing and encrypting payload...")
            val encoded = PayloadProcessor.prepare(payload, password, kdfParameters)
            preparedPayload = encoded

            progress(0.7, "Embedding payload into $fileType carrier...")
            val embeddedBytes = algorithm.embed(carrierData, encoded)

            progress(0.9, "Writing output atomically...")
            when (val writeResult = writeAtomically(outputFile, embeddedBytes, forceOverwrite)) {
                is StegoResult.Failure -> writeResult
                is StegoResult.Success -> {
                    progress(1.0, "Complete")
                    StegoResult.Success(
                        EmbedOutcome(
                            carrierFile = carrierFile,
                            outputFile = writeResult.value,
                            fileType = fileType,
                            payloadSize = payload.size.toLong(),
                            encodedPayloadSize = encoded.size.toLong(),
                            capacityBytes = capacityBytes,
                            elapsedMs = System.currentTimeMillis() - startTime
                        )
                    )
                }
            }
        } catch (e: Exception) {
            StegoResult.Failure(mapException(e))
        } finally {
            preparedPayload?.let { KeyDerivation.wipe(it) }
        }
    }

    fun extract(
        carrierFile: File,
        password: CharArray,
        outputFile: File,
        forceOverwrite: Boolean = false,
        progress: (Double, String) -> Unit = { _, _ -> }
    ): StegoResult<ExtractOutcome> {
        val startTime = System.currentTimeMillis()
        val fileError = validateReadableFile(carrierFile)
        if (fileError != null) return StegoResult.Failure(fileError)
        if (password.isEmpty()) return StegoResult.Failure(StegoError.InvalidInput("Password must not be empty"))
        val outputError = validateOutputTarget(outputFile, forceOverwrite)
        if (outputError != null) return StegoResult.Failure(outputError)

        var recoveredPayload: ByteArray? = null
        return try {
            progress(0.15, "Reading carrier file...")
            val carrierData = carrierFile.readBytes()

            progress(0.3, "Detecting carrier format...")
            val algorithm = routingFactory.resolve(carrierData)
            val fileType = algorithm.supportedType()

            progress(0.55, "Extracting embedded bytes...")
            val extractedData = algorithm.extract(carrierData)
            if (extractedData.isEmpty()) {
                return StegoResult.Failure(StegoError.PayloadFormatError("No embedded payload found in ${carrierFile.name}"))
            }

            progress(0.75, "Decrypting and decompressing payload...")
            val recovered = PayloadProcessor.recover(extractedData, password)
            recoveredPayload = recovered

            progress(0.9, "Writing extracted payload atomically...")
            when (val writeResult = writeAtomically(outputFile, recovered, forceOverwrite)) {
                is StegoResult.Failure -> writeResult
                is StegoResult.Success -> {
                    progress(1.0, "Complete")
                    StegoResult.Success(
                        ExtractOutcome(
                            carrierFile = carrierFile,
                            outputFile = writeResult.value,
                            fileType = fileType,
                            payloadSize = recovered.size.toLong(),
                            elapsedMs = System.currentTimeMillis() - startTime
                        )
                    )
                }
            }
        } catch (e: Exception) {
            StegoResult.Failure(mapException(e))
        } finally {
            recoveredPayload?.let { KeyDerivation.wipe(it) }
        }
    }

    private fun validateReadableFile(file: File): StegoError? =
        when {
            !file.exists() -> StegoError.FileNotFound(file.path)
            !file.isFile -> StegoError.NotAFile(file.path)
            else -> null
        }

    private fun validateOutputTarget(
        outputFile: File,
        forceOverwrite: Boolean
    ): StegoError? =
        when {
            outputFile.exists() && outputFile.isDirectory -> StegoError.NotAFile(outputFile.path)
            outputFile.exists() && !forceOverwrite -> StegoError.OutputAlreadyExists(outputFile.path)
            else -> null
        }

    private fun writeAtomically(
        outputFile: File,
        data: ByteArray,
        forceOverwrite: Boolean
    ): StegoResult<File> {
        val outputError = validateOutputTarget(outputFile, forceOverwrite)
        if (outputError != null) return StegoResult.Failure(outputError)

        val absoluteTarget = outputFile.absoluteFile
        val parentDir = absoluteTarget.parentFile ?: File(".").absoluteFile
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            return StegoResult.Failure(StegoError.IoError("Failed to create output directory: ${parentDir.path}"))
        }

        val tempPath = Files.createTempFile(parentDir.toPath(), ".stegorouter-", ".tmp")
        return try {
            Files.write(tempPath, data)
            val targetPath = absoluteTarget.toPath()
            try {
                if (forceOverwrite) {
                    Files.move(tempPath, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } else {
                    Files.move(tempPath, targetPath, StandardCopyOption.ATOMIC_MOVE)
                }
            } catch (e: AtomicMoveNotSupportedException) {
                if (forceOverwrite) {
                    Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING)
                } else {
                    Files.move(tempPath, targetPath)
                }
            }
            StegoResult.Success(absoluteTarget)
        } catch (e: IOException) {
            Files.deleteIfExists(tempPath)
            StegoResult.Failure(StegoError.IoError("Failed to write output file: ${e.message}"))
        }
    }

    private fun mapException(e: Exception): StegoError =
        when (e) {
            is UnsupportedFileTypeException -> StegoError.UnsupportedCarrier(e.message ?: "Unsupported carrier format")
            is PayloadCapacityException ->
                StegoError.CapacityExceeded(
                    requiredBytes = e.requiredBytes,
                    availableBytes = e.availableBytes,
                    format = e.carrierType.ifEmpty { "carrier" }
                )
            is InvalidCipherTextException -> StegoError.AuthenticationFailed("Authentication failed: wrong password or corrupted payload")
            is IllegalArgumentException -> StegoError.PayloadFormatError(e.message ?: "Invalid carrier or payload format")
            is IOException -> StegoError.IoError(e.message ?: "I/O failure")
            else -> StegoError.IoError(e.message ?: e::class.java.simpleName)
        }
}
