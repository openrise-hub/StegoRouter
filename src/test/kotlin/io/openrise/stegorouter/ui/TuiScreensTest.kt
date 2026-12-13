package io.openrise.stegorouter.ui

import dev.tamboui.tui.TuiRunner
import dev.tamboui.tui.event.KeyCode
import dev.tamboui.tui.event.KeyEvent
import dev.tamboui.tui.event.TickEvent
import dev.tamboui.widgets.input.TextInputState
import io.openrise.stegorouter.config.AppConfig
import io.openrise.stegorouter.crypto.KdfParameters
import io.openrise.stegorouter.engine.StegoEngine
import io.openrise.stegorouter.ui.component.TextInputKeyHandler
import io.openrise.stegorouter.ui.component.TuiFileBrowser
import io.openrise.stegorouter.ui.screen.BatchQueueScreen
import io.openrise.stegorouter.ui.screen.FileSelectionScreen
import io.openrise.stegorouter.ui.screen.OutputNameScreen
import io.openrise.stegorouter.ui.screen.PasswordScreen
import io.openrise.stegorouter.ui.screen.PayloadInputScreen
import io.openrise.stegorouter.ui.screen.ProcessingScreen
import io.openrise.stegorouter.ui.screen.SettingsScreen
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockito.kotlin.mock
import java.io.File

class TuiScreensTest {
    private val runner = mock<TuiRunner>()
    private val fastEngine = StegoEngine(kdfParameters = KdfParameters(memoryKiB = 1024, iterations = 1, parallelism = 1))

    private fun typeText(
        screen: io.openrise.stegorouter.ui.screen.Screen,
        text: String,
        initialState: AppState
    ): AppState {
        var current = initialState
        for (ch in text) {
            current = screen.handleEvent(KeyEvent.ofChar(ch), runner, current)
        }
        return current
    }

    @Test
    fun `TextInputKeyHandler supports typing, editing, and cursor navigation`() {
        val state = TextInputState()
        for (ch in "abcde") {
            assertThat(TextInputKeyHandler.handleKey(KeyEvent.ofChar(ch), state)).isTrue()
        }
        TextInputKeyHandler.handleKey(KeyEvent.ofKey(KeyCode.BACKSPACE), state)
        TextInputKeyHandler.handleKey(KeyEvent.ofKey(KeyCode.HOME), state)
        TextInputKeyHandler.handleKey(KeyEvent.ofChar('Z'), state)
        assertThat(state.text()).isEqualTo("Zabcd")
    }

    @Test
    fun `TuiFileBrowser navigates subdirectories and selects regular files`(
        @TempDir tempDir: File
    ) {
        val subDir = File(tempDir, "nested").apply { mkdir() }
        val file = File(subDir, "carrier.svg").apply { writeText("<svg/>") }

        val browser = TuiFileBrowser(tempDir)
        browser.handleKey(KeyEvent.ofKey(KeyCode.DOWN))
        browser.handleKey(KeyEvent.ofKey(KeyCode.ENTER))
        assertThat(browser.currentDirectory()).isEqualTo(subDir.absoluteFile)

        browser.handleKey(KeyEvent.ofKey(KeyCode.DOWN))
        val picked = browser.handleKey(KeyEvent.ofKey(KeyCode.ENTER))
        assertThat(picked).isEqualTo(file.absoluteFile)
    }

    @Test
    fun `FileSelectionScreen accepts typed file path and rejects directories`(
        @TempDir tempDir: File
    ) {
        val cover = File(tempDir, "cover.svg").apply { writeText("""<svg xmlns="http://www.w3.org/2000/svg"/>""") }
        val screen = FileSelectionScreen(tempDir)
        var state = AppState(operation = Operation.EMBED, currentScreen = ScreenType.FILE_SELECT)

        state = screen.handleEvent(KeyEvent.ofChar('t'), runner, state)
        state = typeText(screen, tempDir.absolutePath, state)
        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(state.currentScreen).isEqualTo(ScreenType.FILE_SELECT)

        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.ESCAPE), runner, state)
        state = screen.handleEvent(KeyEvent.ofChar('t'), runner, state)
        state = typeText(screen, cover.absolutePath, state)
        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)

        assertThat(state.carrierFile).isEqualTo(cover)
        assertThat(state.currentScreen).isEqualTo(ScreenType.PAYLOAD_INPUT)
    }

    @Test
    fun `PayloadInputScreen, PasswordScreen, and OutputNameScreen forward keystrokes cleanly`(
        @TempDir tempDir: File
    ) {
        val cover = File(tempDir, "cover.svg").apply { writeText("""<svg xmlns="http://www.w3.org/2000/svg"/>""") }
        val payloadScreen = PayloadInputScreen(tempDir)
        var state =
            AppState(
                operation = Operation.EMBED,
                carrierFile = cover,
                outputDir = tempDir,
                currentScreen = ScreenType.PAYLOAD_INPUT
            )

        state = typeText(payloadScreen, "hello-tui", state)
        state = payloadScreen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(state.payload).isEqualTo("hello-tui".toByteArray())
        assertThat(state.currentScreen).isEqualTo(ScreenType.PASSWORD)

        val passwordScreen = PasswordScreen()
        state = typeText(passwordScreen, "secret-pw", state)
        state = passwordScreen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(state.currentScreen).isEqualTo(ScreenType.PASSWORD)
        state = typeText(passwordScreen, "secret-pw", state)
        state = passwordScreen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(String(state.password ?: CharArray(0))).isEqualTo("secret-pw")
        assertThat(state.currentScreen).isEqualTo(ScreenType.OUTPUT_NAME)

        val outputScreen = OutputNameScreen()
        state = typeText(outputScreen, "../bad.svg", state)
        state = outputScreen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(state.currentScreen).isEqualTo(ScreenType.OUTPUT_NAME)

        repeat("../bad.svg".length) {
            state = outputScreen.handleEvent(KeyEvent.ofKey(KeyCode.BACKSPACE), runner, state)
        }
        state = typeText(outputScreen, "clean_out.svg", state)
        state = outputScreen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(state.outputFile).isEqualTo(File(tempDir.canonicalFile, "clean_out.svg"))
        assertThat(state.currentScreen).isEqualTo(ScreenType.PROCESSING)
    }

    @Test
    fun `SettingsScreen caches config load and saves edited directory`() {
        var loadCount = 0
        var saved: AppConfig? = null
        val screen =
            SettingsScreen(
                configLoader = {
                    loadCount++
                    AppConfig(defaultOutputDir = ".")
                },
                configSaver = { saved = it }
            )

        var state = AppState(currentScreen = ScreenType.SETTINGS)
        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.BACKSPACE), runner, state)
        state = typeText(screen, "/tmp/stego", state)
        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)

        assertThat(loadCount).isEqualTo(1)
        assertThat(saved).isEqualTo(AppConfig(defaultOutputDir = "/tmp/stego"))
        assertThat(state.outputDir).isEqualTo(File("/tmp/stego"))
    }

    @Test
    fun `ProcessingScreen runs on background worker and resets for consecutive runs`(
        @TempDir tempDir: File
    ) {
        val cover =
            File(tempDir, "cover.svg").apply {
                writeText("""<?xml version="1.0"?><svg xmlns="http://www.w3.org/2000/svg" width="100" height="100"></svg>""")
            }
        val stegoOut = File(tempDir, "out.svg")
        val extractedOut = File(tempDir, "recovered.bin")
        val screen = ProcessingScreen(fastEngine)

        val embedState =
            AppState(
                operation = Operation.EMBED,
                carrierFile = cover,
                payload = "tui-worker-secret".toByteArray(),
                password = "pw1".toCharArray(),
                outputFile = stegoOut,
                outputDir = tempDir,
                currentScreen = ScreenType.PROCESSING
            )

        val afterEmbed = driveProcessingToCompletion(screen, embedState)
        assertThat(afterEmbed.currentScreen).isEqualTo(ScreenType.RESULTS)
        assertThat(afterEmbed.lastResult?.success).isTrue()
        assertThat(afterEmbed.password).isNull()
        assertThat(stegoOut).exists()

        val extractState =
            AppState(
                operation = Operation.EXTRACT,
                carrierFile = stegoOut,
                password = "pw1".toCharArray(),
                outputFile = extractedOut,
                outputDir = tempDir,
                currentScreen = ScreenType.PROCESSING
            )

        val afterExtract = driveProcessingToCompletion(screen, extractState)
        assertThat(afterExtract.currentScreen).isEqualTo(ScreenType.RESULTS)
        assertThat(afterExtract.lastResult?.success).isTrue()
        assertThat(extractedOut.readText()).isEqualTo("tui-worker-secret")
    }

    @Test
    fun `BatchQueueScreen manages queue and transitions into embed or extract flow`(
        @TempDir tempDir: File
    ) {
        val cover =
            File(tempDir, "one.svg").apply {
                writeText("""<?xml version="1.0"?><svg xmlns="http://www.w3.org/2000/svg"></svg>""")
            }
        val screen = BatchQueueScreen(tempDir)
        var state = AppState(currentScreen = ScreenType.BATCH_QUEUE, outputDir = tempDir)

        state = screen.handleEvent(KeyEvent.ofChar('a'), runner, state)
        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.DOWN), runner, state)
        state = screen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(state.batchQueue).hasSize(1)
        assertThat(state.batchQueue.first().carrierFile).isEqualTo(cover.absoluteFile)

        val toEmbed = screen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, state)
        assertThat(toEmbed.currentScreen).isEqualTo(ScreenType.PAYLOAD_INPUT)

        val toggled = screen.handleEvent(KeyEvent.ofChar('m'), runner, state)
        assertThat(toggled.operation).isEqualTo(Operation.EXTRACT)
        val toExtract = screen.handleEvent(KeyEvent.ofKey(KeyCode.ENTER), runner, toggled)
        assertThat(toExtract.currentScreen).isEqualTo(ScreenType.PASSWORD)

        val cleared = screen.handleEvent(KeyEvent.ofChar('c'), runner, toggled)
        assertThat(cleared.batchQueue).isEmpty()
    }

    private fun driveProcessingToCompletion(
        screen: ProcessingScreen,
        initialState: AppState
    ): AppState {
        var state = initialState
        val deadline = System.currentTimeMillis() + 10_000L
        var frameCount = 0L
        while (state.currentScreen == ScreenType.PROCESSING && System.currentTimeMillis() < deadline) {
            state = screen.handleEvent(TickEvent.of(++frameCount), runner, state)
            if (state.currentScreen == ScreenType.PROCESSING) {
                Thread.sleep(25)
            }
        }
        return state
    }
}
