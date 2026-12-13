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
import io.openrise.stegorouter.crypto.KeyDerivation
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.Operation
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.component.TextInputKeyHandler
import io.openrise.stegorouter.ui.theme.StegoRouterTheme

class PasswordScreen : Screen {
    private val passwordInputState = TextInputState()
    private val confirmInputState = TextInputState()
    private var confirmMode = false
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
                    Constraint.length(3),
                    Constraint.min(0),
                    Constraint.length(3)
                ).split(frame.area())

        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Encryption Password", focused = true))
                .text(Text.from(if (confirmMode) "Confirm Password" else "Enter Password"))
                .style(StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val statusText =
            errorMessage
                ?: if (confirmMode) {
                    "Re-enter the password to confirm"
                } else {
                    "Passwords are kept in memory only and wiped after processing"
                }
        val status =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Status"))
                .text(Text.from(statusText))
                .style(if (errorMessage != null) StegoRouterTheme.error else StegoRouterTheme.secondary)
                .build()
        frame.renderWidget(status, chunks[1])

        val inputTitle = if (confirmMode) "Confirm Password" else "Password"
        val input =
            TextInput
                .builder()
                .block(StegoRouterTheme.panel(inputTitle, focused = true))
                .placeholder("Enter password...")
                .style(StegoRouterTheme.input)
                .placeholderStyle(StegoRouterTheme.dim)
                .cursorStyle(StegoRouterTheme.cursor)
                .masked()
                .build()
        frame.renderStatefulWidget(input, chunks[2], if (confirmMode) confirmInputState else passwordInputState)

        val help =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Keys"))
                .text(Text.from("Enter: Continue | Esc: Back"))
                .style(StegoRouterTheme.footer)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(help, chunks[4])
    }

    override fun handleEvent(
        event: Any,
        runner: TuiRunner,
        state: AppState
    ): AppState {
        if (event !is KeyEvent) return state

        if (event.isCancel()) {
            resetBuffers()
            state.password?.let { KeyDerivation.wipe(it) }
            val prevScreen =
                when {
                    state.operation == Operation.EMBED -> ScreenType.PAYLOAD_INPUT
                    state.batchQueue.isNotEmpty() -> ScreenType.BATCH_QUEUE
                    else -> ScreenType.FILE_SELECT
                }
            return state.copy(currentScreen = prevScreen, password = null)
        }

        if (event.isSelect()) {
            return handleSubmit(state)
        }

        val activeInput = if (confirmMode) confirmInputState else passwordInputState
        TextInputKeyHandler.handleKey(event, activeInput)
        return state
    }

    private fun handleSubmit(state: AppState): AppState {
        val passwordChars = passwordInputState.text().toCharArray()
        if (passwordChars.isEmpty()) {
            errorMessage = "Password cannot be empty"
            return state
        }

        if (state.operation == Operation.EMBED && !confirmMode) {
            KeyDerivation.wipe(passwordChars)
            errorMessage = null
            confirmMode = true
            return state
        }

        if (state.operation == Operation.EMBED && confirmMode) {
            val confirmChars = confirmInputState.text().toCharArray()
            val matched = passwordChars.contentEquals(confirmChars)
            KeyDerivation.wipe(confirmChars)
            resetBuffers()
            return if (matched) {
                state.password?.let { KeyDerivation.wipe(it) }
                val nextScreen = if (state.batchQueue.isNotEmpty()) ScreenType.PROCESSING else ScreenType.OUTPUT_NAME
                state.copy(password = passwordChars, currentScreen = nextScreen)
            } else {
                KeyDerivation.wipe(passwordChars)
                errorMessage = "Passwords did not match; please try again"
                state
            }
        }

        resetBuffers()
        state.password?.let { KeyDerivation.wipe(it) }
        return state.copy(password = passwordChars, currentScreen = ScreenType.PROCESSING)
    }

    private fun resetBuffers() {
        confirmMode = false
        errorMessage = null
        passwordInputState.clear()
        confirmInputState.clear()
    }
}
