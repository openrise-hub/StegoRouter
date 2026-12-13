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
import io.openrise.stegorouter.engine.StegoEngine
import io.openrise.stegorouter.engine.StegoResult
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.component.TextInputKeyHandler
import io.openrise.stegorouter.ui.theme.StegoRouterTheme

class OutputNameScreen : Screen {
    private val outputInputState = TextInputState()
    private var validationError: String? = null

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
                .block(StegoRouterTheme.panel("Output Filename", focused = true))
                .text(Text.from("Output directory: ${state.outputDir.absolutePath}"))
                .style(StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val suggestion = suggestedFilename(state)
        val infoText = validationError ?: "Suggested filename: $suggestion (leave empty to use suggested)"
        val info =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Status"))
                .text(Text.from(infoText))
                .style(if (validationError != null) StegoRouterTheme.error else StegoRouterTheme.secondary)
                .build()
        frame.renderWidget(info, chunks[1])

        val input =
            TextInput
                .builder()
                .block(StegoRouterTheme.panel("Filename", focused = true))
                .placeholder(suggestion)
                .style(StegoRouterTheme.input)
                .placeholderStyle(StegoRouterTheme.dim)
                .cursorStyle(StegoRouterTheme.cursor)
                .build()
        frame.renderStatefulWidget(input, chunks[2], outputInputState)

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
            validationError = null
            outputInputState.clear()
            return state.copy(currentScreen = ScreenType.PASSWORD, outputFile = null)
        }

        if (event.isSelect()) {
            val input = outputInputState.text().trim()
            val filename = input.ifEmpty { suggestedFilename(state) }
            return when (val resolved = StegoEngine.resolveOutputFile(state.outputDir, filename)) {
                is StegoResult.Success -> {
                    validationError = null
                    outputInputState.clear()
                    state.copy(outputFile = resolved.value, currentScreen = ScreenType.PROCESSING)
                }
                is StegoResult.Failure -> {
                    validationError = resolved.error.message
                    state
                }
            }
        }

        TextInputKeyHandler.handleKey(event, outputInputState)
        return state
    }

    private fun suggestedFilename(state: AppState): String {
        val carrierFile = state.carrierFile ?: return "output_stego.bin"
        return StegoEngine.defaultEmbeddedOutputFile(carrierFile, state.outputDir).name
    }
}
