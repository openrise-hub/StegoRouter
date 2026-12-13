package io.openrise.stegorouter.ui

import io.openrise.stegorouter.config.AppConfig
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ConfigManagerTest {
    @Test
    fun `save never writes defaultPassword to disk`(
        @TempDir tempDir: File
    ) {
        val configFile = File(tempDir, ".stegorouter.json")
        ConfigManager.save(AppConfig(defaultOutputDir = "/tmp/output"), configFile)

        val json = configFile.readText(Charsets.UTF_8)
        assertFalse(json.contains("Password", ignoreCase = true))
        assertEquals("/tmp/output", ConfigManager.load(configFile).defaultOutputDir)
    }

    @Test
    fun `load ignores legacy defaultPassword field`(
        @TempDir tempDir: File
    ) {
        val configFile = File(tempDir, ".stegorouter.json")
        configFile.writeText("""{"defaultPassword":"secret","defaultOutputDir":"/custom/dir"}""", Charsets.UTF_8)

        val loaded = ConfigManager.load(configFile)
        assertEquals("/custom/dir", loaded.defaultOutputDir)
    }

    @Test
    fun `save enforces 0600 permissions on POSIX filesystems`(
        @TempDir tempDir: File
    ) {
        val configFile = File(tempDir, ".stegorouter.json")
        ConfigManager.save(AppConfig(defaultOutputDir = "."), configFile)

        val path = configFile.toPath()
        if (Files.getFileAttributeView(path, PosixFileAttributeView::class.java) != null) {
            val perms = PosixFilePermissions.toString(Files.getPosixFilePermissions(path))
            assertEquals("rw-------", perms)
        }
    }
}
