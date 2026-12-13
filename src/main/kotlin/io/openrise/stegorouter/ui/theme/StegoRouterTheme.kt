package io.openrise.stegorouter.ui.theme

import dev.tamboui.style.Color
import dev.tamboui.style.Style
import dev.tamboui.widgets.block.Block
import dev.tamboui.widgets.block.BorderType
import dev.tamboui.widgets.block.Borders

object StegoRouterTheme {
    val primary: Style = Style.create().fg(Color.LIGHT_CYAN).bold()
    val secondary: Style = Style.create().fg(Color.WHITE)
    val success: Style = Style.create().green().bold()
    val error: Style = Style.create().red().bold()
    val warning: Style = Style.create().yellow().bold()
    val dim: Style = Style.create().gray().dim()
    val highlight: Style =
        Style
            .create()
            .black()
            .bg(Color.LIGHT_CYAN)
            .bold()
    val title: Style = Style.create().fg(Color.BRIGHT_WHITE).bold()
    val border: Style = Style.create().gray()
    val focusedBorder: Style = Style.create().fg(Color.LIGHT_CYAN)
    val input: Style = Style.create().fg(Color.BRIGHT_WHITE)
    val cursor: Style = Style.create().reversed()
    val footer: Style = Style.create().fg(Color.LIGHT_CYAN)

    fun panel(
        titleText: String,
        focused: Boolean = false
    ): Block =
        Block
            .builder()
            .title(" $titleText ")
            .borders(Borders.ALL)
            .borderType(BorderType.ROUNDED)
            .borderStyle(if (focused) focusedBorder else border)
            .build()
}
