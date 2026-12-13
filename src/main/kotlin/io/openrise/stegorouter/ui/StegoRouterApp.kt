package io.openrise.stegorouter.ui

import dev.tamboui.tui.TuiConfig
import dev.tamboui.tui.TuiRunner
import io.openrise.stegorouter.crypto.KeyDerivation
import io.openrise.stegorouter.engine.StegoEngine
import io.openrise.stegorouter.engine.StegoResult
import io.openrise.stegorouter.ui.screen.BatchQueueScreen
import io.openrise.stegorouter.ui.screen.FileSelectionScreen
import io.openrise.stegorouter.ui.screen.MainMenuScreen
import io.openrise.stegorouter.ui.screen.OutputNameScreen
import io.openrise.stegorouter.ui.screen.PasswordScreen
import io.openrise.stegorouter.ui.screen.PayloadInputScreen
import io.openrise.stegorouter.ui.screen.ProcessingScreen
import io.openrise.stegorouter.ui.screen.ResultsScreen
import io.openrise.stegorouter.ui.screen.SettingsScreen
import picocli.CommandLine
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PrintStream
import java.time.Duration
import java.util.concurrent.Callable
import kotlin.system.exitProcess

@Command(
    name = "stegorouter",
    version = ["StegoRouter 1.0"],
    description = ["Steganography tool for embedding and extracting encrypted payloads across binary and document carriers"]
)
class StegoRouterApp(
    private val engine: StegoEngine = StegoEngine(),
    private val stdin: InputStream = System.`in`,
    private val stdout: PrintStream = System.out,
    private val stderr: PrintStream = System.err,
    private val consolePasswordReader: () -> CharArray? = { System.console()?.readPassword("Password: ") }
) : Callable<Int> {
    @Option(names = ["-h", "--help"], usageHelp = true, description = ["Show help"])
    var help: Boolean = false

    @Option(names = ["-V", "--version"], versionHelp = true, description = ["Show version"])
    var version: Boolean = false

    @Option(names = ["-e", "--embed"], description = ["Embed payload into carrier"])
    var embedMode: Boolean = false

    @Option(names = ["-x", "--extract"], description = ["Extract payload from carrier"])
    var extractMode: Boolean = false

    @Option(names = ["-c", "--capacity"], description = ["Inspect usable carrier capacity in bytes"])
    var capacityMode: Boolean = false

    @Option(names = ["-f", "--file"], description = ["Carrier file"])
    var carrierFile: File? = null

    @Option(names = ["--batch"], arity = "1..*", description = ["Batch process multiple carrier files"])
    var batchFiles: List<File>? = null

    @Option(names = ["--payload-file"], description = ["Path to secret payload file to embed"])
    var payloadFile: File? = null

    @Option(names = ["--payload-text"], description = ["Literal UTF-8 secret text to embed"])
    var payloadText: String? = null

    @Option(names = ["--password-stdin"], description = ["Read encryption password from standard input"])
    var passwordStdin: Boolean = false

    @Option(names = ["--password-file"], description = ["Read encryption password from a file"])
    var passwordFile: File? = null

    @Option(names = ["--password"], description = ["Encryption password (prefer --password-stdin, --password-file, or prompt)"])
    var password: String? = null

    @Option(names = ["-o", "--output"], description = ["Output file path"])
    var outputFile: File? = null

    @Option(names = ["--output-dir"], description = ["Output directory for batch or default output files"])
    var outputDir: File? = null

    @Option(names = ["--force"], description = ["Allow overwriting existing output files"])
    var forceOverwrite: Boolean = false

    override fun call(): Int =
        if (hasCliArgs()) {
            runHeadless()
        } else {
            launchTui()
        }

    private fun hasCliArgs(): Boolean =
        help ||
            version ||
            embedMode ||
            extractMode ||
            capacityMode ||
            carrierFile != null ||
            batchFiles != null ||
            payloadFile != null ||
            payloadText != null ||
            passwordStdin ||
            passwordFile != null ||
            password != null ||
            outputFile != null ||
            outputDir != null ||
            forceOverwrite

    private fun runHeadless(): Int {
        val selectedModes = listOf(embedMode, extractMode, capacityMode).count { it }
        if (selectedModes == 0) {
            stderr.println("Error: Must specify one of --embed, --extract, or --capacity")
            return 1
        }
        if (selectedModes > 1) {
            stderr.println("Error: Specify only one of --embed, --extract, or --capacity")
            return 1
        }

        val carriers = resolveCarrierFiles() ?: return 1
        if (carriers.size > 1 && outputFile != null) {
            stderr.println("Error: --output cannot be used with multiple --batch files; use --output-dir instead")
            return 1
        }

        if (capacityMode) {
            return runCapacity(carriers)
        }

        val payloadBytes =
            if (embedMode) {
                resolvePayloadBytes() ?: return 1
            } else {
                null
            }

        val passwordChars = resolvePassword()
        if (passwordChars == null) {
            payloadBytes?.let { KeyDerivation.wipe(it) }
            return 1
        }

        return try {
            if (embedMode) {
                val secret = requireNotNull(payloadBytes)
                runEmbed(carriers, secret, passwordChars)
            } else {
                runExtract(carriers, passwordChars)
            }
        } finally {
            KeyDerivation.wipe(passwordChars)
            payloadBytes?.let { KeyDerivation.wipe(it) }
        }
    }

    private fun resolveCarrierFiles(): List<File>? {
        val single = carrierFile
        val batch = batchFiles
        if (single != null && batch != null) {
            stderr.println("Error: Specify either --file or --batch, not both")
            return null
        }
        if (single != null) return listOf(single)
        if (!batch.isNullOrEmpty()) return batch

        stderr.println("Error: Carrier file required (-f/--file or --batch)")
        return null
    }

    private fun resolvePayloadBytes(): ByteArray? {
        val fileArg = payloadFile
        val textArg = payloadText
        if (fileArg != null && textArg != null) {
            stderr.println("Error: Specify either --payload-file or --payload-text, not both")
            return null
        }
        if (fileArg != null) {
            if (!fileArg.exists()) {
                stderr.println("Error: Payload file not found: ${fileArg.path}")
                return null
            }
            if (!fileArg.isFile) {
                stderr.println("Error: Payload path is not a regular file: ${fileArg.path}")
                return null
            }
            return fileArg.readBytes()
        }
        if (textArg != null) {
            return textArg.toByteArray(Charsets.UTF_8)
        }

        stderr.println("Error: Payload required for --embed (--payload-file or --payload-text)")
        return null
    }

    private fun resolvePassword(): CharArray? {
        val direct = password
        val file = passwordFile
        val sourceCount = listOf(passwordStdin, file != null, direct != null).count { it }
        if (sourceCount > 1) {
            stderr.println("Error: Specify only one of --password-stdin, --password-file, or --password")
            return null
        }

        return when {
            passwordStdin -> readPasswordFromStream(stdin)
            file != null -> readPasswordFromFile(file)
            direct != null -> {
                stderr.println(
                    "Warning: Passing passwords via --password exposes them in process lists; prefer --password-stdin or --password-file"
                )
                if (direct.isEmpty()) {
                    stderr.println("Error: Password must not be empty")
                    null
                } else {
                    direct.toCharArray()
                }
            }
            else -> {
                val prompted = consolePasswordReader()
                if (prompted == null || prompted.isEmpty()) {
                    stderr.println("Error: Password required (--password-stdin, --password-file, or interactive terminal prompt)")
                    null
                } else {
                    prompted
                }
            }
        }
    }

    private fun readPasswordFromStream(input: InputStream): CharArray? {
        val line = BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readLine()
        if (line.isNullOrEmpty()) {
            stderr.println("Error: No password provided on standard input")
            return null
        }
        return line.toCharArray()
    }

    private fun readPasswordFromFile(file: File): CharArray? {
        if (!file.exists()) {
            stderr.println("Error: Password file not found: ${file.path}")
            return null
        }
        if (!file.isFile) {
            stderr.println("Error: Password path is not a regular file: ${file.path}")
            return null
        }
        val content = file.readText(Charsets.UTF_8).trimEnd('\r', '\n')
        if (content.isEmpty()) {
            stderr.println("Error: Password file is empty: ${file.path}")
            return null
        }
        return content.toCharArray()
    }

    private fun runCapacity(carriers: List<File>): Int {
        var failures = 0
        for (carrier in carriers) {
            when (val result = engine.inspectCapacity(carrier)) {
                is StegoResult.Success -> {
                    val report = result.value
                    stdout.println("${report.carrierFile.name}: ${report.fileType} (${report.usableBytes} bytes usable)")
                }
                is StegoResult.Failure -> {
                    stderr.println("Error (${carrier.name}): ${result.error.message}")
                    failures++
                }
            }
        }
        return if (failures == 0) 0 else 1
    }

    private fun runEmbed(
        carriers: List<File>,
        payload: ByteArray,
        passwordChars: CharArray
    ): Int {
        var failures = 0
        for (carrier in carriers) {
            val targetOutput = outputFile ?: StegoEngine.defaultEmbeddedOutputFile(carrier, outputDir)
            when (val result = engine.embed(carrier, payload, passwordChars, targetOutput, forceOverwrite)) {
                is StegoResult.Success -> {
                    val outcome = result.value
                    stdout.println("Embedded ${outcome.payloadSize} bytes into ${outcome.fileType}: ${outcome.outputFile.absolutePath}")
                    stdout.println("Encoded size: ${outcome.encodedPayloadSize} / ${outcome.capacityBytes} bytes (${outcome.elapsedMs}ms)")
                }
                is StegoResult.Failure -> {
                    stderr.println("Error (${carrier.name}): ${result.error.message}")
                    failures++
                }
            }
        }
        return if (failures == 0) 0 else 1
    }

    private fun runExtract(
        carriers: List<File>,
        passwordChars: CharArray
    ): Int {
        var failures = 0
        for (carrier in carriers) {
            val targetOutput = outputFile ?: StegoEngine.defaultExtractedOutputFile(carrier, outputDir)
            when (val result = engine.extract(carrier, passwordChars, targetOutput, forceOverwrite)) {
                is StegoResult.Success -> {
                    val outcome = result.value
                    stdout.println("Extracted ${outcome.payloadSize} bytes from ${outcome.fileType}: ${outcome.outputFile.absolutePath}")
                    stdout.println("Time: ${outcome.elapsedMs}ms")
                }
                is StegoResult.Failure -> {
                    stderr.println("Error (${carrier.name}): ${result.error.message}")
                    failures++
                }
            }
        }
        return if (failures == 0) 0 else 1
    }

    private fun launchTui(): Int {
        val config =
            TuiConfig
                .builder()
                .tickRate(Duration.ofMillis(250))
                .build()

        var appState = AppState(outputDir = File(ConfigManager.load().defaultOutputDir))
        val screens =
            mapOf(
                ScreenType.MAIN_MENU to MainMenuScreen(),
                ScreenType.FILE_SELECT to FileSelectionScreen(),
                ScreenType.PAYLOAD_INPUT to PayloadInputScreen(),
                ScreenType.PASSWORD to PasswordScreen(),
                ScreenType.OUTPUT_NAME to OutputNameScreen(),
                ScreenType.PROCESSING to ProcessingScreen(engine),
                ScreenType.RESULTS to ResultsScreen(),
                ScreenType.BATCH_QUEUE to BatchQueueScreen(),
                ScreenType.SETTINGS to SettingsScreen()
            )

        TuiRunner.create(config).use { runner ->
            runner.run(
                { event, _ ->
                    val currentScreen = screens[appState.currentScreen]
                    if (currentScreen != null) {
                        appState = currentScreen.handleEvent(event, runner, appState)
                        true
                    } else {
                        false
                    }
                },
                { frame ->
                    val currentScreen = screens[appState.currentScreen]
                    currentScreen?.render(frame, appState)
                }
            )
        }

        return 0
    }
}

fun main(args: Array<String>) {
    val exitCode = CommandLine(StegoRouterApp()).execute(*args)
    exitProcess(exitCode)
}
