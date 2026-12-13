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
                    Constraint.min(0),
                    Constraint.length(3)
                ).split(frame.area())

        val title =
            Paragraph
                .builder()
                .text(Text.from("Output Filename"))
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val suggestion = suggestedFilename(state)
        val infoText = validationError ?: "Suggested: $suggestion"
        val info =
            Paragraph
                .builder()
                .text(Text.from(infoText))
                .build()
        frame.renderWidget(info, chunks[1])

        val input =
            TextInput
                .builder()
                .placeholder(suggestion)
                .build()
        frame.renderStatefulWidget(input, chunks[2], outputInputState)

        val help =
            Paragraph
                .builder()
                .text(Text.from("Enter: Continue (empty for suggested) | Esc: Back"))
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

        return when {
            event.isCancel() -> {
                validationError = null
                outputInputState.clear()
                state.copy(currentScreen = ScreenType.PASSWORD, outputFile = null)
            }
            event.isSelect() -> {
                val input = outputInputState.text().trim()
                val filename = input.ifEmpty { suggestedFilename(state) }
                when (val resolved = StegoEngine.resolveOutputFile(state.outputDir, filename)) {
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
            else -> state
        }
    }

    private fun suggestedFilename(state: AppState): String {
        val carrierFile = state.carrierFile ?: return "output_stego.bin"
        return StegoEngine.defaultEmbeddedOutputFile(carrierFile, state.outputDir).name
    }
}
