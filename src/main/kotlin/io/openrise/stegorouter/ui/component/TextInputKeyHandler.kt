package io.openrise.stegorouter.ui.component

import dev.tamboui.tui.event.KeyCode
import dev.tamboui.tui.event.KeyEvent
import dev.tamboui.widgets.input.TextInputState

object TextInputKeyHandler {
    fun handleKey(
        event: KeyEvent,
        state: TextInputState
    ): Boolean {
        if (event.hasNonShiftModifier()) {
            return false
        }

        return when (event.code()) {
            KeyCode.CHAR -> {
                val text = event.string()
                if (text.isNotEmpty() && text.none { it.isISOControl() }) {
                    state.insert(text)
                    true
                } else {
                    false
                }
            }
            KeyCode.BACKSPACE -> {
                state.deleteBackward()
                true
            }
            KeyCode.DELETE -> {
                state.deleteForward()
                true
            }
            KeyCode.LEFT -> {
                state.moveCursorLeft()
                true
            }
            KeyCode.RIGHT -> {
                state.moveCursorRight()
                true
            }
            KeyCode.HOME -> {
                state.moveCursorToStart()
                true
            }
            KeyCode.END -> {
                state.moveCursorToEnd()
                true
            }
            else -> false
        }
    }
}
