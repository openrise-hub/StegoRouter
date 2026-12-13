package io.openrise.stegorouter.config

import kotlinx.serialization.Serializable

@Serializable
data class AppConfig(
    val defaultOutputDir: String = "."
)
