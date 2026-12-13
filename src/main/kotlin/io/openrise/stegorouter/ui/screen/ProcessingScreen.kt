package io.openrise.stegorouter.ui.screen

import dev.tamboui.layout.Alignment
import dev.tamboui.layout.Constraint
import dev.tamboui.layout.Layout
import dev.tamboui.terminal.Frame
import dev.tamboui.text.Text
import dev.tamboui.tui.TuiRunner
import dev.tamboui.tui.event.TickEvent
import dev.tamboui.widgets.gauge.Gauge
import dev.tamboui.widgets.paragraph.Paragraph
import io.openrise.stegorouter.engine.StegoEngine
import io.openrise.stegorouter.engine.StegoResult
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.Operation
import io.openrise.stegorouter.ui.OperationResult
import io.openrise.stegorouter.ui.ScreenType

class ProcessingScreen(
    private val engine: StegoEngine = StegoEngine()
) : Screen {
    private var progress = 0.0
    private var status = "Initializing..."
    private var processing = false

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
                .text(Text.from("Processing"))
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val statusWidget =
            Paragraph
                .builder()
                .text(Text.from(status))
                .build()
        frame.renderWidget(statusWidget, chunks[1])

        val gauge =
            Gauge
                .builder()
                .ratio(progress)
                .label("${(progress * 100).toInt()}%")
                .build()
        frame.renderWidget(gauge, chunks[2])

        val opLabel = if (state.operation == Operation.EMBED) "Embed" else "Extract"
        val carrierName = state.carrierFile?.name ?: "N/A"
        val details =
            Paragraph
                .builder()
                .text(Text.from("Operation: $opLabel\nCarrier: $carrierName"))
                .build()
        frame.renderWidget(details, chunks[3])

        val help =
            Paragraph
                .builder()
                .text(Text.from("Please wait..."))
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(help, chunks[4])
    }

    override fun handleEvent(
        event: Any,
        runner: TuiRunner,
        state: AppState
    ): AppState {
        if (event is TickEvent && !processing) {
            processing = true
            val result =
                try {
                    processOperation(state)
                } finally {
                    state.clearSensitiveData()
                    processing = false
                }
            return state.copy(lastResult = result, password = null, payload = null, currentScreen = ScreenType.RESULTS)
        }
        return state
    }

    fun processOperation(state: AppState): OperationResult {
        val carrierFile = state.carrierFile ?: return OperationResult(success = false, message = "No carrier file selected")
        val password = state.password ?: return OperationResult(success = false, message = "No password provided")

        return if (state.operation == Operation.EMBED) {
            val payload = state.payload ?: return OperationResult(success = false, message = "No payload provided")
            val outputFile = state.outputFile ?: StegoEngine.defaultEmbeddedOutputFile(carrierFile, state.outputDir)
            when (
                val result =
                    engine.embed(
                        carrierFile = carrierFile,
                        payload = payload,
                        password = password,
                        outputFile = outputFile,
                        forceOverwrite = false
                    ) { pct, msg ->
                        progress = pct
                        status = msg
                    }
            ) {
                is StegoResult.Success ->
                    OperationResult(
                        success = true,
                        message = "Payload embedded successfully",
                        outputFile = result.value.outputFile,
                        payloadSize = result.value.payloadSize,
                        capacityUsed = result.value.encodedPayloadSize,
                        timeElapsed = result.value.elapsedMs
                    )
                is StegoResult.Failure ->
                    OperationResult(
                        success = false,
                        message = result.error.message
                    )
            }
        } else {
            val outputFile = state.outputFile ?: StegoEngine.defaultExtractedOutputFile(carrierFile, state.outputDir)
            when (
                val result =
                    engine.extract(
                        carrierFile = carrierFile,
                        password = password,
                        outputFile = outputFile,
                        forceOverwrite = false
                    ) { pct, msg ->
                        progress = pct
                        status = msg
                    }
            ) {
                is StegoResult.Success ->
                    OperationResult(
                        success = true,
                        message = "Payload extracted successfully",
                        outputFile = result.value.outputFile,
                        payloadSize = result.value.payloadSize,
                        timeElapsed = result.value.elapsedMs
                    )
                is StegoResult.Failure ->
                    OperationResult(
                        success = false,
                        message = result.error.message
                    )
            }
        }
    }
}
