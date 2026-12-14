package com.jegly.offlineLLM.utils

data class DiagnosticReportInput(
    val appVersionName: String,
    val androidRelease: String,
    val apiLevel: Int,
    val manufacturer: String,
    val device: String,
    val soc: String,
    val supportedAbis: List<String>,
    val cpuCores: Int,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val freeStorageBytes: Long,
    val vulkanSupported: Boolean,
    val vulkanVersion: String,
    val gpuBackend: String,
    val thermalStatus: String,
    val useGpu: Boolean,
    val gpuLayers: Int,
    val threads: Int,
    val contextSize: Int,
    val modelName: String,
    val modelArchitecture: String,
    val modelSizeBytes: Long,
    val modelContextSize: Int,
    val modelTensorCount: Long,
    val modelSha256: String,
    val recentRuns: List<String>,
    val gpuDriverInfo: String = ""
)

/** Formats a user-triggered, local-only support report. Does not include file paths or chat contents. */
object DiagnosticReportFormatter {
    fun format(input: DiagnosticReportInput): String = buildString {
        appendLine("OfflineLLM Enhanced diagnostics")
        appendLine("App version: ${safe(input.appVersionName)}")
        appendLine("Android: ${safe(input.androidRelease)} (API ${input.apiLevel})")
        appendLine("Device: ${safe(input.manufacturer)} ${safe(input.device)}")
        appendLine("SoC: ${safe(input.soc)}")
        appendLine("ABIs: ${input.supportedAbis.joinToString().ifBlank { "unknown" }}")
        appendLine("CPU cores: ${input.cpuCores}")
        appendLine("RAM: ${input.availableRamBytes} bytes available / ${input.totalRamBytes} bytes total")
        appendLine("App storage free: ${input.freeStorageBytes} bytes")
        appendLine("Vulkan: ${if (input.vulkanSupported) "detected" else "not detected"} (${safe(input.vulkanVersion)})")
        appendLine("GPU backend: ${safe(input.gpuBackend)}")
        appendLine("Vulkan physical device / raw driver: ${safe(input.gpuDriverInfo.ifBlank { "not available" })}")
        appendLine("Thermal state: ${safe(input.thermalStatus)}")
        appendLine("Runtime settings: GPU=${input.useGpu}, GPU layers=${input.gpuLayers}, threads=${input.threads}, context=${input.contextSize}")
        appendLine("Model: ${safe(input.modelName)}")
        appendLine("Model architecture: ${safe(input.modelArchitecture)}")
        appendLine("Model size: ${input.modelSizeBytes} bytes; metadata context=${input.modelContextSize}; tensors=${input.modelTensorCount}")
        appendLine("Model SHA-256: ${input.modelSha256.ifBlank { "not available" }}")
        appendLine()
        appendLine("Recent generations:")
        if (input.recentRuns.isEmpty()) {
            appendLine("- none recorded")
        } else {
            input.recentRuns.take(5).forEach { appendLine("- ${safe(it)}") }
        }
        appendLine()
        appendLine("Privacy: this report excludes chat text, attachment contents and private file paths. It is copied only after the user taps the copy button.")
        appendLine("Note: hardware and memory estimates are diagnostic hints, not a guarantee that every model/backend combination will run.")
    }

    private fun safe(value: String): String =
        value.replace(Regex("[\\r\\n]+"), " ").trim().ifBlank { "unknown" }
}
