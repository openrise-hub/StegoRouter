package io.openrise.stegorouter.ui.screen

import dev.tamboui.layout.Alignment
import dev.tamboui.layout.Constraint
import dev.tamboui.layout.Layout
import dev.tamboui.terminal.Frame
import dev.tamboui.text.Text
import dev.tamboui.tui.TuiRunner
import dev.tamboui.tui.event.KeyEvent
import dev.tamboui.widgets.list.ListState
import dev.tamboui.widgets.list.ListWidget
import dev.tamboui.widgets.paragraph.Paragraph
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.Operation
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.theme.StegoRouterTheme

class MainMenuScreen : Screen {
    private val listState = ListState().apply { select(0) }
    private val menuItems =
        listOf(
            "Embed payload into carrier",
            "Extract payload from carrier",
            "Batch operations",
            "Settings",
            "Quit"
        )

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

        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("StegoRouter", focused = true))
                .text(Text.from("Encrypted Multi-Carrier Steganography"))
                .style(StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val list =
            ListWidget
                .builder()
                .block(StegoRouterTheme.panel("Select Action", focused = true))
                .items(*menuItems.toTypedArray())
                .style(StegoRouterTheme.secondary)
                .highlightStyle(StegoRouterTheme.highlight)
                .highlightSymbol("> ")
                .build()
        frame.renderStatefulWidget(list, chunks[1], listState)

        val help =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Keys"))
                .text(Text.from("Up/Down: Navigate | Enter: Select | q: Quit"))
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
                state.copy(password = null, payload = null)
            }
            event.isUp() -> {
                listState.selectPrevious()
                state
            }
            event.isDown() -> {
                listState.selectNext(menuItems.size)
                state
            }
            event.isSelect() -> {
                val selected = listState.selected() ?: 0
                when (selected) {
                    0 ->
                        state.copy(
                            operation = Operation.EMBED,
                            carrierFile = null,
                            batchQueue = mutableListOf(),
                            currentScreen = ScreenType.FILE_SELECT
                        )
                    1 ->
                        state.copy(
                            operation = Operation.EXTRACT,
                            carrierFile = null,
                            batchQueue = mutableListOf(),
                            currentScreen = ScreenType.FILE_SELECT
                        )
                    2 ->
                        state.copy(
                            operation = Operation.EMBED,
                            carrierFile = null,
                            currentScreen = ScreenType.BATCH_QUEUE
                        )
                    3 -> state.copy(currentScreen = ScreenType.SETTINGS)
                    4 -> {
                        state.clearSensitiveData()
                        runner.quit()
                        state.copy(password = null, payload = null)
                    }
                    else -> state
                }
            }
            else -> state
        }
    }
}
