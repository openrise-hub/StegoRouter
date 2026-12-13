package io.openrise.stegorouter.ui.screen

import dev.tamboui.layout.Alignment
import dev.tamboui.layout.Constraint
import dev.tamboui.layout.Layout
import dev.tamboui.terminal.Frame
import dev.tamboui.text.Text
import dev.tamboui.tui.TuiRunner
import dev.tamboui.tui.event.KeyEvent
import dev.tamboui.widgets.paragraph.Paragraph
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.BatchStatus
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.theme.StegoRouterTheme

class ResultsScreen : Screen {
    override fun render(
        frame: Frame,
        state: AppState
    ) {
        val chunks =
            Layout
                .vertical()
                .constraints(
                    Constraint.length(3),
                    Constraint.min(0),
                    Constraint.length(3)
                ).split(frame.area())

        val result = state.lastResult
        val isSuccess = result?.success == true
        val titleText = if (isSuccess) "Operation Succeeded" else "Operation Failed"

        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Result", focused = true))
                .text(Text.from(titleText))
                .style(if (isSuccess) StegoRouterTheme.success else StegoRouterTheme.error)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val details =
            buildString {
                appendLine(result?.message ?: "No result available")
                appendLine()
                if (result?.outputFile != null) {
                    appendLine("Output: ${result.outputFile.absolutePath}")
                }
                if (result?.payloadSize != null && result.payloadSize > 0) {
                    appendLine("Payload size: ${result.payloadSize} bytes")
                }
                if (result?.capacityUsed != null && result.capacityUsed > 0) {
                    appendLine("Encoded size: ${result.capacityUsed} bytes")
                }
                if (result?.timeElapsed != null) {
                    appendLine("Elapsed: ${result.timeElapsed}ms")
                }
                if (state.batchQueue.isNotEmpty()) {
                    appendLine()
                    appendLine("Batch items:")
                    for (item in state.batchQueue) {
                        val badge =
                            when (item.status) {
                                BatchStatus.COMPLETE -> "[OK]"
                                BatchStatus.FAILED -> "[ERR]"
                                BatchStatus.PROCESSING -> "[..]"
                                BatchStatus.PENDING -> "[ ]"
                            }
                        appendLine("  $badge ${item.carrierFile.name}: ${item.result?.message ?: item.status}")
                    }
                }
            }

        val content =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Summary"))
                .text(Text.from(details))
                .style(StegoRouterTheme.secondary)
                .build()
        frame.renderWidget(content, chunks[1])

        val help =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Keys"))
                .text(Text.from("Enter: Main Menu | q: Quit"))
                .style(StegoRouterTheme.footer)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(help, chunks[2])
    }

    override fun handleEvent(
        event: Any,
        runner: TuiRunner,
        state: AppState
    ): AppState {
        if (event !is KeyEvent) return state

        return when {
            event.isQuit() -> {
                state.clearSensitiveData()
                runner.quit()
                state.copy(password = null, payload = null, batchQueue = mutableListOf())
            }
            event.isSelect() -> {
                state.clearSensitiveData()
                state.copy(
                    currentScreen = ScreenType.MAIN_MENU,
                    carrierFile = null,
                    payload = null,
                    password = null,
                    outputFile = null,
                    batchQueue = mutableListOf(),
                    lastResult = null
                )
            }
            else -> state
        }
    }
}
