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
import dev.tamboui.widgets.list.ListState
import dev.tamboui.widgets.list.ListWidget
import dev.tamboui.widgets.paragraph.Paragraph
import io.openrise.stegorouter.config.AppConfig
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.ConfigManager
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.component.TextInputKeyHandler
import io.openrise.stegorouter.ui.theme.StegoRouterTheme
import java.io.File

class SettingsScreen(
    private val configLoader: () -> AppConfig = { ConfigManager.load() },
    private val configSaver: (AppConfig) -> Unit = { ConfigManager.save(it) }
) : Screen {
    private val listState = ListState().apply { select(0) }
    private val inputState = TextInputState()
    private var editingIndex: Int? = null
    private var cachedConfig: AppConfig? = null
    private var statusMessage: String? = null
    private val settings = listOf("Default Output Directory")

    private fun currentConfig(): AppConfig {
        val existing = cachedConfig
        if (existing != null) return existing
        val loaded = configLoader()
        cachedConfig = loaded
        return loaded
    }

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
                    Constraint.length(3),
                    Constraint.length(3)
                ).split(frame.area())

        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Settings", focused = true))
                .text(Text.from(statusMessage ?: "Application Preferences"))
                .style(if (statusMessage != null) StegoRouterTheme.success else StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val config = currentConfig()
        val items = arrayOf("Default Output Directory: ${config.defaultOutputDir}")
        val list =
            ListWidget
                .builder()
                .block(StegoRouterTheme.panel("Options", focused = editingIndex == null))
                .items(*items)
                .style(StegoRouterTheme.secondary)
                .highlightStyle(StegoRouterTheme.highlight)
                .highlightSymbol("> ")
                .build()
        frame.renderStatefulWidget(list, chunks[1], listState)

        if (editingIndex != null) {
            val input =
                TextInput
                    .builder()
                    .block(StegoRouterTheme.panel("Edit Default Output Directory", focused = true))
                    .placeholder(".")
                    .style(StegoRouterTheme.input)
                    .placeholderStyle(StegoRouterTheme.dim)
                    .cursorStyle(StegoRouterTheme.cursor)
                    .build()
            frame.renderStatefulWidget(input, chunks[2], inputState)
        } else {
            val hint =
                Paragraph
                    .builder()
                    .block(StegoRouterTheme.panel("Note"))
                    .text(Text.from("Passwords are never saved to disk."))
                    .style(StegoRouterTheme.dim)
                    .build()
            frame.renderWidget(hint, chunks[2])
        }

        val helpText =
            if (editingIndex != null) {
                "Enter: Save | Esc: Cancel Edit"
            } else {
                "Enter: Edit | Esc: Back"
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

        if (editingIndex != null) {
            return when {
                event.isCancel() -> {
                    editingIndex = null
                    inputState.clear()
                    state
                }
                event.isSelect() -> saveSetting(state)
                else -> {
                    TextInputKeyHandler.handleKey(event, inputState)
                    state
                }
            }
        }

        return when {
            event.isCancel() -> {
                statusMessage = null
                state.copy(currentScreen = ScreenType.MAIN_MENU)
            }
            event.isUp() -> {
                listState.selectPrevious()
                state
            }
            event.isDown() -> {
                listState.selectNext(settings.size)
                state
            }
            event.isSelect() -> {
                editingIndex = listState.selected() ?: 0
                inputState.setText(currentConfig().defaultOutputDir)
                inputState.moveCursorToEnd()
                statusMessage = null
                state
            }
            else -> state
        }
    }

    private fun saveSetting(state: AppState): AppState {
        val config = currentConfig()
        val value = inputState.text().trim().ifEmpty { "." }
        val updated =
            when (editingIndex) {
                0 -> config.copy(defaultOutputDir = value)
                else -> config
            }
        configSaver(updated)
        cachedConfig = updated
        editingIndex = null
        inputState.clear()
        statusMessage = "Saved default output directory: ${updated.defaultOutputDir}"
        return state.copy(outputDir = File(updated.defaultOutputDir))
    }
}
