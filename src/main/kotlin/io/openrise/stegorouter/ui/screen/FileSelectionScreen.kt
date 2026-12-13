package io.openrise.stegorouter.ui.screen

import dev.tamboui.layout.Alignment
import dev.tamboui.layout.Constraint
import dev.tamboui.layout.Layout
import dev.tamboui.terminal.Frame
import dev.tamboui.text.Text
import dev.tamboui.tui.TuiRunner
import dev.tamboui.tui.event.KeyEvent
import dev.tamboui.widgets.input.TextInput
import dev.tamboui.widgets.input.TextInputState
import dev.tamboui.widgets.paragraph.Paragraph
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.Operation
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.component.TextInputKeyHandler
import io.openrise.stegorouter.ui.component.TuiFileBrowser
import io.openrise.stegorouter.ui.theme.StegoRouterTheme
import java.io.File

class FileSelectionScreen(
    initialDirectory: File = File(System.getProperty("user.dir"))
) : Screen {
    private val pathInputState = TextInputState()
    private val fileBrowser = TuiFileBrowser(initialDirectory)
    private var useTextInput = false
    private var errorMessage: String? = null

    override fun render(
        frame: Frame,
        state: AppState
    ) {
        val chunks =
            Layout
                .vertical()
                .constraints(
                    Constraint.length(3),
                    Constraint.length(3),
                    Constraint.min(0),
                    Constraint.length(3)
                ).split(frame.area())

        val opName = if (state.operation == Operation.EMBED) "Embed" else "Extract"
        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Select Carrier File ($opName)", focused = true))
                .text(Text.from(if (useTextInput) "Manual Path Entry" else "Terminal File Browser"))
                .style(StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val statusText =
            errorMessage
                ?: state.carrierFile?.let { "Selected: ${it.absolutePath} (Enter to continue, Esc to clear)" }
                ?: if (useTextInput) "Type a regular file path and press Enter" else "Navigate with arrows, Enter to select file"
        val statusStyle =
            when {
                errorMessage != null -> StegoRouterTheme.error
                state.carrierFile != null -> StegoRouterTheme.success
                else -> StegoRouterTheme.secondary
            }
        val statusWidget =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Status"))
                .text(Text.from(statusText))
                .style(statusStyle)
                .build()
        frame.renderWidget(statusWidget, chunks[1])

        if (useTextInput) {
            val inputArea =
                Layout
                    .vertical()
                    .constraints(
                        Constraint.length(3),
                        Constraint.min(0)
                    ).split(chunks[2])
            val input =
                TextInput
                    .builder()
                    .block(StegoRouterTheme.panel("Carrier File Path", focused = true))
                    .placeholder("/path/to/carrier.png")
                    .style(StegoRouterTheme.input)
                    .placeholderStyle(StegoRouterTheme.dim)
                    .cursorStyle(StegoRouterTheme.cursor)
                    .build()
            frame.renderStatefulWidget(input, inputArea[0], pathInputState)
        } else {
            fileBrowser.render(frame, chunks[2], "Files")
        }

        val helpText =
            if (useTextInput) {
                "Enter: Confirm path | Tab: File browser | Esc: Back"
            } else {
                "Up/Down: Move | Backspace: Parent | Enter: Open/Select | t/Tab: Type path | Esc: Back"
            }
        val help =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Keys"))
                .text(Text.from(helpText))
                .style(StegoRouterTheme.footer)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(help, chunks[3])
    }

    override fun handleEvent(
        event: Any,
        runner: TuiRunner,
        state: AppState
    ): AppState {
        if (event !is KeyEvent) return state

        if (event.isCancel()) {
            errorMessage = null
            if (useTextInput) {
                useTextInput = false
                pathInputState.clear()
                return state
            }
            if (state.carrierFile != null) {
                return state.copy(carrierFile = null)
            }
            return state.copy(currentScreen = ScreenType.MAIN_MENU, carrierFile = null)
        }

        if (event.isFocusNext() || (!useTextInput && event.isChar('t'))) {
            useTextInput = !useTextInput
            errorMessage = null
            return state
        }

        if (useTextInput) {
            if (event.isSelect()) {
                val rawPath = pathInputState.text().trim()
                val file = File(rawPath)
                return if (rawPath.isNotEmpty() && file.isFile) {
                    errorMessage = null
                    useTextInput = false
                    pathInputState.clear()
                    advanceWithCarrier(state, file)
                } else {
                    errorMessage = "File not found or is a directory: $rawPath"
                    state
                }
            }
            TextInputKeyHandler.handleKey(event, pathInputState)
            return state
        }

        if (state.carrierFile != null && event.isSelect()) {
            errorMessage = null
            return advanceWithCarrier(state, state.carrierFile)
        }

        val picked = fileBrowser.handleKey(event)
        if (picked != null) {
            errorMessage = null
            return advanceWithCarrier(state, picked)
        }
        return state
    }

    private fun advanceWithCarrier(
        state: AppState,
        file: File
    ): AppState {
        val nextScreen =
            if (state.operation == Operation.EMBED) {
                ScreenType.PAYLOAD_INPUT
            } else {
                ScreenType.PASSWORD
            }
        return state.copy(carrierFile = file, currentScreen = nextScreen)
    }
}
