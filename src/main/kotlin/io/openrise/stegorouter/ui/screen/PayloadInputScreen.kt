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
import io.openrise.stegorouter.ui.PayloadSource
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.component.TextInputKeyHandler
import io.openrise.stegorouter.ui.component.TuiFileBrowser
import io.openrise.stegorouter.ui.theme.StegoRouterTheme
import java.io.File

class PayloadInputScreen(
    initialDirectory: File = File(System.getProperty("user.dir"))
) : Screen {
    private val textInputState = TextInputState()
    private val pathInputState = TextInputState()
    private val fileBrowser = TuiFileBrowser(initialDirectory)
    private var mode = PayloadSource.TEXT
    private var browseFiles = false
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

        val modeLabel =
            when {
                mode == PayloadSource.TEXT -> "Text Input Mode"
                browseFiles -> "File Browser Mode"
                else -> "File Path Mode"
            }
        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Enter Secret Payload", focused = true))
                .text(Text.from(modeLabel))
                .style(StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val statusText =
            errorMessage
                ?: if (mode == PayloadSource.TEXT) {
                    "Type the secret message to embed (UTF-8)"
                } else {
                    "Select a secret payload file or type its path"
                }
        val status =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Info"))
                .text(Text.from(statusText))
                .style(if (errorMessage != null) StegoRouterTheme.error else StegoRouterTheme.secondary)
                .build()
        frame.renderWidget(status, chunks[1])

        if (mode == PayloadSource.TEXT) {
            val inputArea = Layout.vertical().constraints(Constraint.length(3), Constraint.min(0)).split(chunks[2])
            val input =
                TextInput
                    .builder()
                    .block(StegoRouterTheme.panel("Payload Text", focused = true))
                    .placeholder("Type secret text here...")
                    .style(StegoRouterTheme.input)
                    .placeholderStyle(StegoRouterTheme.dim)
                    .cursorStyle(StegoRouterTheme.cursor)
                    .build()
            frame.renderStatefulWidget(input, inputArea[0], textInputState)
        } else if (browseFiles) {
            fileBrowser.render(frame, chunks[2], "Select Payload File")
        } else {
            val inputArea = Layout.vertical().constraints(Constraint.length(3), Constraint.min(0)).split(chunks[2])
            val input =
                TextInput
                    .builder()
                    .block(StegoRouterTheme.panel("Payload File Path (Enter empty to browse)", focused = true))
                    .placeholder("/path/to/secret.bin")
                    .style(StegoRouterTheme.input)
                    .placeholderStyle(StegoRouterTheme.dim)
                    .cursorStyle(StegoRouterTheme.cursor)
                    .build()
            frame.renderStatefulWidget(input, inputArea[0], pathInputState)
        }

        val help =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Keys"))
                .text(Text.from("Tab: Switch Text/File | Enter: Continue | Esc: Back"))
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
            if (browseFiles) {
                browseFiles = false
                return state
            }
            textInputState.clear()
            pathInputState.clear()
            val prevScreen = if (state.batchQueue.isNotEmpty()) ScreenType.BATCH_QUEUE else ScreenType.FILE_SELECT
            return state.copy(currentScreen = prevScreen, payload = null, payloadSource = PayloadSource.NONE)
        }

        if (event.isFocusNext()) {
            errorMessage = null
            browseFiles = false
            mode = if (mode == PayloadSource.TEXT) PayloadSource.FILE else PayloadSource.TEXT
            return state
        }

        if (mode == PayloadSource.TEXT) {
            return handleTextMode(event, state)
        }

        if (browseFiles) {
            val picked = fileBrowser.handleKey(event)
            if (picked != null) {
                return loadPayloadFile(picked, state)
            }
            return state
        }

        return handleFilePathMode(event, state)
    }

    private fun handleTextMode(
        event: KeyEvent,
        state: AppState
    ): AppState {
        if (event.isSelect()) {
            val text = textInputState.text()
            return if (text.isNotEmpty()) {
                errorMessage = null
                textInputState.clear()
                state.copy(
                    payload = text.toByteArray(Charsets.UTF_8),
                    payloadSource = PayloadSource.TEXT,
                    currentScreen = ScreenType.PASSWORD
                )
            } else {
                errorMessage = "Payload text cannot be empty"
                state
            }
        }
        TextInputKeyHandler.handleKey(event, textInputState)
        return state
    }

    private fun handleFilePathMode(
        event: KeyEvent,
        state: AppState
    ): AppState {
        if (event.isSelect()) {
            val rawPath = pathInputState.text().trim()
            if (rawPath.isEmpty()) {
                browseFiles = true
                errorMessage = null
                return state
            }
            val file = File(rawPath)
            return if (file.isFile) {
                pathInputState.clear()
                loadPayloadFile(file, state)
            } else {
                errorMessage = "Payload file not found or is a directory: $rawPath"
                state
            }
        }
        TextInputKeyHandler.handleKey(event, pathInputState)
        return state
    }

    private fun loadPayloadFile(
        file: File,
        state: AppState
    ): AppState =
        try {
            val bytes = file.readBytes()
            errorMessage = null
            browseFiles = false
            state.copy(
                payload = bytes,
                payloadSource = PayloadSource.FILE,
                currentScreen = ScreenType.PASSWORD
            )
        } catch (e: Exception) {
            errorMessage = "Failed to read file: ${e.message}"
            state
        }
}
