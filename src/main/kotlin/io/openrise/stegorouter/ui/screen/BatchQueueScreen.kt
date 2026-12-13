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
import io.openrise.stegorouter.ui.BatchItem
import io.openrise.stegorouter.ui.BatchStatus
import io.openrise.stegorouter.ui.Operation
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.component.TuiFileBrowser
import io.openrise.stegorouter.ui.theme.StegoRouterTheme
import java.io.File

class BatchQueueScreen(
    initialDirectory: File = File(System.getProperty("user.dir"))
) : Screen {
    private val listState = ListState()
    private val fileBrowser = TuiFileBrowser(initialDirectory)
    private var browsing = false
    private var batchOperation = Operation.EMBED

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

        val modeLabel = if (batchOperation == Operation.EMBED) "EMBED" else "EXTRACT"
        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Batch Queue (Mode: $modeLabel)", focused = true))
                .text(Text.from(if (browsing) "Select file to add to queue" else "${state.batchQueue.size} carrier file(s) queued"))
                .style(StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        if (browsing) {
            fileBrowser.render(frame, chunks[1], "Add Carrier File")
        } else {
            val items =
                if (state.batchQueue.isEmpty()) {
                    arrayOf("Queue is empty - press 'a' to browse and add carrier files")
                } else {
                    state.batchQueue
                        .map { item ->
                            val statusIcon =
                                when (item.status) {
                                    BatchStatus.PENDING -> "[ ]"
                                    BatchStatus.PROCESSING -> "[~]"
                                    BatchStatus.COMPLETE -> "[+]"
                                    BatchStatus.FAILED -> "[X]"
                                }
                            "$statusIcon ${item.carrierFile.name} (${item.operation})"
                        }.toTypedArray()
                }

            val list =
                ListWidget
                    .builder()
                    .block(StegoRouterTheme.panel("Queued Files", focused = true))
                    .items(*items)
                    .style(StegoRouterTheme.secondary)
                    .highlightStyle(StegoRouterTheme.highlight)
                    .highlightSymbol("> ")
                    .build()
            frame.renderStatefulWidget(list, chunks[1], listState)
        }

        val helpText =
            if (browsing) {
                "Up/Down: Move | Backspace: Parent | Enter: Add File | Esc: Done Adding"
            } else {
                "a: Add | d: Remove | c: Clear | m: Toggle Mode | Enter: Run | Esc: Back"
            }
        val help =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Keys"))
                .text(Text.from(helpText))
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

        if (browsing) {
            if (event.isCancel()) {
                browsing = false
                return state
            }
            val picked = fileBrowser.handleKey(event)
            if (picked != null) {
                val updated = state.batchQueue.toMutableList()
                updated.add(BatchItem(carrierFile = picked, operation = batchOperation, status = BatchStatus.PENDING))
                listState.select(updated.lastIndex)
                browsing = false
                return state.copy(batchQueue = updated, operation = batchOperation)
            }
            return state
        }

        return when {
            event.isCancel() -> state.copy(currentScreen = ScreenType.MAIN_MENU)
            event.isUp() -> {
                if (state.batchQueue.isNotEmpty()) listState.selectPrevious()
                state
            }
            event.isDown() -> {
                if (state.batchQueue.isNotEmpty()) listState.selectNext(state.batchQueue.size)
                state
            }
            event.isChar('a') -> {
                fileBrowser.refresh()
                browsing = true
                state
            }
            event.isChar('m') -> {
                batchOperation = if (batchOperation == Operation.EMBED) Operation.EXTRACT else Operation.EMBED
                val updated = state.batchQueue.map { it.copy(operation = batchOperation, status = BatchStatus.PENDING) }.toMutableList()
                state.copy(operation = batchOperation, batchQueue = updated)
            }
            event.isChar('d') -> {
                val selected = listState.selected()
                if (selected != null && selected in state.batchQueue.indices) {
                    val updated = state.batchQueue.toMutableList()
                    updated.removeAt(selected)
                    listState.select(if (updated.isEmpty()) null else minOf(selected, updated.lastIndex))
                    state.copy(batchQueue = updated)
                } else {
                    state
                }
            }
            event.isChar('c') -> {
                listState.select(null)
                state.copy(batchQueue = mutableListOf())
            }
            event.isSelect() -> {
                if (state.batchQueue.isEmpty()) {
                    state
                } else {
                    val nextScreen =
                        if (batchOperation == Operation.EMBED) {
                            ScreenType.PAYLOAD_INPUT
                        } else {
                            ScreenType.PASSWORD
                        }
                    state.copy(operation = batchOperation, currentScreen = nextScreen)
                }
            }
            else -> state
        }
    }
}
