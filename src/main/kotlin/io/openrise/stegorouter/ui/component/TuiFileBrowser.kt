package io.openrise.stegorouter.ui.component

import dev.tamboui.layout.Rect
import dev.tamboui.terminal.Frame
import dev.tamboui.tui.event.KeyCode
import dev.tamboui.tui.event.KeyEvent
import dev.tamboui.widgets.list.ListState
import dev.tamboui.widgets.list.ListWidget
import io.openrise.stegorouter.ui.theme.StegoRouterTheme
import java.io.File

class TuiFileBrowser(
    initialDirectory: File = File(System.getProperty("user.dir")).absoluteFile
) {
    private data class BrowserEntry(
        val label: String,
        val file: File,
        val isDirectory: Boolean
    )

    private var currentDir: File = resolveStartDir(initialDirectory)
    private var entries: List<BrowserEntry> = emptyList()
    private val listState = ListState()

    init {
        refresh()
    }

    fun currentDirectory(): File = currentDir

    fun navigateTo(directory: File) {
        if (directory.isDirectory) {
            currentDir = directory.absoluteFile
            refresh()
        }
    }

    fun refresh() {
        val items = mutableListOf<BrowserEntry>()
        val parent = currentDir.parentFile
        if (parent != null) {
            items.add(BrowserEntry(label = "[UP]  ..", file = parent, isDirectory = true))
        }

        val children = currentDir.listFiles()?.toList().orEmpty()
        val dirs = children.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        val files = children.filter { it.isFile }.sortedBy { it.name.lowercase() }

        for (dir in dirs) {
            items.add(BrowserEntry(label = "[DIR] ${dir.name}/", file = dir, isDirectory = true))
        }
        for (file in files) {
            items.add(BrowserEntry(label = "      ${file.name} (${formatSize(file.length())})", file = file, isDirectory = false))
        }

        entries = items
        if (entries.isEmpty()) {
            listState.select(null)
        } else {
            listState.select(0)
        }
    }

    fun render(
        frame: Frame,
        area: Rect,
        title: String
    ) {
        val labels =
            if (entries.isEmpty()) {
                arrayOf("(empty directory)")
            } else {
                entries.map { it.label }.toTypedArray()
            }

        val list =
            ListWidget
                .builder()
                .block(StegoRouterTheme.panel("$title - ${currentDir.absolutePath}", focused = true))
                .items(*labels)
                .style(StegoRouterTheme.secondary)
                .highlightStyle(StegoRouterTheme.highlight)
                .highlightSymbol("> ")
                .build()
        frame.renderStatefulWidget(list, area, listState)
    }

    fun handleKey(event: KeyEvent): File? {
        when {
            event.isUp() -> {
                if (entries.isNotEmpty()) {
                    listState.selectPrevious()
                }
            }
            event.isDown() -> {
                if (entries.isNotEmpty()) {
                    listState.selectNext(entries.size)
                }
            }
            event.code() == KeyCode.BACKSPACE -> {
                currentDir.parentFile?.let { navigateTo(it) }
            }
            event.isSelect() -> {
                val index = listState.selected() ?: return null
                val entry = entries.getOrNull(index) ?: return null
                if (entry.isDirectory) {
                    navigateTo(entry.file)
                } else {
                    return entry.file
                }
            }
        }
        return null
    }

    private fun resolveStartDir(dir: File): File =
        if (dir.isDirectory) {
            dir.absoluteFile
        } else {
            File(System.getProperty("user.dir")).absoluteFile
        }

    private fun formatSize(bytes: Long): String =
        when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
            else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        }
}
