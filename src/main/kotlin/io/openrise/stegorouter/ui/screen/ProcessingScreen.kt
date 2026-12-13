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
import io.openrise.stegorouter.crypto.KeyDerivation
import io.openrise.stegorouter.engine.StegoEngine
import io.openrise.stegorouter.engine.StegoResult
import io.openrise.stegorouter.ui.AppState
import io.openrise.stegorouter.ui.BatchStatus
import io.openrise.stegorouter.ui.Operation
import io.openrise.stegorouter.ui.OperationResult
import io.openrise.stegorouter.ui.ScreenType
import io.openrise.stegorouter.ui.theme.StegoRouterTheme

class ProcessingScreen(
    private val engine: StegoEngine = StegoEngine()
) : Screen {
    @Volatile
    private var progress: Double = 0.0

    @Volatile
    private var status: String = "Initializing..."

    @Volatile
    private var workerStarted: Boolean = false

    @Volatile
    private var completedResult: OperationResult? = null

    fun isRunning(): Boolean = workerStarted && completedResult == null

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

        val opLabel = if (state.operation == Operation.EMBED) "Embed" else "Extract"
        val title =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Processing ($opLabel)", focused = true))
                .text(Text.from(if (state.batchQueue.isNotEmpty()) "Batch Queue (${state.batchQueue.size} files)" else "Single Carrier"))
                .style(StegoRouterTheme.title)
                .alignment(Alignment.CENTER)
                .build()
        frame.renderWidget(title, chunks[0])

        val statusWidget =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Status"))
                .text(Text.from(status))
                .style(StegoRouterTheme.secondary)
                .build()
        frame.renderWidget(statusWidget, chunks[1])

        val clampedRatio = progress.coerceIn(0.0, 1.0)
        val gauge =
            Gauge
                .builder()
                .block(StegoRouterTheme.panel("Progress"))
                .ratio(clampedRatio)
                .label("${(clampedRatio * 100).toInt()}%")
                .gaugeStyle(StegoRouterTheme.primary)
                .style(StegoRouterTheme.dim)
                .useUnicode(true)
                .build()
        frame.renderWidget(gauge, chunks[2])

        val detailText =
            if (state.batchQueue.isNotEmpty()) {
                val done = state.batchQueue.count { it.status == BatchStatus.COMPLETE || it.status == BatchStatus.FAILED }
                "Completed: $done / ${state.batchQueue.size}\nOutput Directory: ${state.outputDir.absolutePath}"
            } else {
                "Carrier: ${state.carrierFile?.name ?: "N/A"}\nOutput: ${state.outputFile?.name ?: state.outputDir.name}"
            }
        val details =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Details"))
                .text(Text.from(detailText))
                .style(StegoRouterTheme.secondary)
                .build()
        frame.renderWidget(details, chunks[3])

        val help =
            Paragraph
                .builder()
                .block(StegoRouterTheme.panel("Info"))
                .text(Text.from("Working in background..."))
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
        if (event !is TickEvent) return state

        val finished = completedResult
        if (finished != null) {
            resetState()
            state.clearSensitiveData()
            return state.copy(
                lastResult = finished,
                password = null,
                payload = null,
                currentScreen = ScreenType.RESULTS
            )
        }

        if (!workerStarted) {
            startBackgroundWorker(state)
        }
        return state
    }

    private fun startBackgroundWorker(state: AppState) {
        workerStarted = true
        completedResult = null
        progress = 0.05
        status = "Starting operation..."

        val passwordCopy = state.password?.copyOf()
        val payloadCopy = state.payload?.copyOf()
        val workerState = state.copy(password = passwordCopy, payload = payloadCopy)

        val worker =
            Thread(
                {
                    val result =
                        try {
                            if (workerState.batchQueue.isNotEmpty()) {
                                processBatch(workerState)
                            } else {
                                processOperation(workerState)
                            }
                        } catch (e: Exception) {
                            OperationResult(success = false, message = e.message ?: "Unexpected processing failure")
                        } finally {
                            passwordCopy?.let { KeyDerivation.wipe(it) }
                            payloadCopy?.let { KeyDerivation.wipe(it) }
                        }
                    completedResult = result
                },
                "stegorouter-worker"
            )
        worker.isDaemon = true
        worker.start()
    }

    private fun resetState() {
        workerStarted = false
        completedResult = null
        progress = 0.0
        status = "Initializing..."
    }

    fun processBatch(state: AppState): OperationResult {
        val startTime = System.currentTimeMillis()
        val password = state.password ?: return OperationResult(success = false, message = "No password provided")
        val items = state.batchQueue
        if (items.isEmpty()) {
            return OperationResult(success = false, message = "Batch queue is empty")
        }

        var succeeded = 0
        var failed = 0
        var totalPayloadBytes = 0L

        for ((index, item) in items.withIndex()) {
            item.status = BatchStatus.PROCESSING
            status = "Processing ${index + 1}/${items.size}: ${item.carrierFile.name}"
            val itemState =
                state.copy(
                    operation = item.operation,
                    carrierFile = item.carrierFile,
                    outputFile = null,
                    password = password
                )
            val outcome = processOperation(itemState)
            item.result = outcome
            if (outcome.success) {
                item.status = BatchStatus.COMPLETE
                succeeded++
                totalPayloadBytes += outcome.payloadSize
            } else {
                item.status = BatchStatus.FAILED
                failed++
            }
            progress = (index + 1).toDouble() / items.size.toDouble()
        }

        val elapsed = System.currentTimeMillis() - startTime
        val summary = "Batch finished: $succeeded succeeded, $failed failed"
        return OperationResult(
            success = failed == 0,
            message = summary,
            outputFile = state.outputDir,
            payloadSize = totalPayloadBytes,
            timeElapsed = elapsed
        )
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
