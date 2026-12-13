package io.openrise.stegorouter.ui

import io.openrise.stegorouter.config.AppConfig
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

object ConfigManager {
    private val defaultConfigFile = File(System.getProperty("user.home"), ".stegorouter.json")
    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val ownerOnlyPosixPermissions = PosixFilePermissions.fromString("rw-------")

    fun load(targetFile: File = defaultConfigFile): AppConfig =
        try {
            if (targetFile.isFile) {
                json.decodeFromString(AppConfig.serializer(), targetFile.readText(Charsets.UTF_8))
            } else {
                AppConfig()
            }
        } catch (e: Exception) {
            AppConfig()
        }

    fun save(
        config: AppConfig,
        targetFile: File = defaultConfigFile
    ) {
        val parent = targetFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }

        val path = targetFile.toPath()
        val encoded = json.encodeToString(AppConfig.serializer(), config).toByteArray(Charsets.UTF_8)
        val supportsPosix =
            Files.getFileAttributeView(
                parent?.toPath() ?: path.toAbsolutePath().parent,
                PosixFileAttributeView::class.java
            ) != null

        if (supportsPosix) {
            if (!Files.exists(path)) {
                Files.createFile(path, PosixFilePermissions.asFileAttribute(ownerOnlyPosixPermissions))
            } else {
                Files.setPosixFilePermissions(path, ownerOnlyPosixPermissions)
            }
            Files.write(
                path,
                encoded,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
            )
            Files.setPosixFilePermissions(path, ownerOnlyPosixPermissions)
        } else {
            Files.write(
                path,
                encoded,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
            )
            targetFile.setReadable(false, false)
            targetFile.setReadable(true, true)
            targetFile.setWritable(false, false)
            targetFile.setWritable(true, true)
        }
    }
}
