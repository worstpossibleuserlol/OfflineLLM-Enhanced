package com.jegly.offlineLLM.utils

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

data class DeviceRuntimeReport(
    val soc: String, val supportedAbis: List<String>, val totalRamBytes: Long,
    val availableRamBytes: Long, val vulkanSupported: Boolean, val vulkanVersion: String?,
    val gpuBackend: String, val thermalStatus: String, val recommendation: String
)

object DeviceRuntimeInspector {
    fun inspect(context: Context, gpuBackend: String): DeviceRuntimeReport {
        val memory = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val vulkan = VulkanDetector.check(context)
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            when (power.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "none"
                PowerManager.THERMAL_STATUS_LIGHT -> "light"
                PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
                else -> "unknown"
            }
        } else "unavailable"
        val gpu = gpuBackend.ifBlank { "No GPU backend registered" }
        val recommendation = when {
            thermal in setOf("severe","critical","emergency","shutdown") -> "Prefer CPU or reduce workload until the device cools."
            gpu.contains("mali", ignoreCase = true) -> "Keep CPU as the baseline. Benchmark Vulkan on this exact Mali device before enabling GPU offload."
            !vulkan.supported || gpuBackend.isBlank() -> "Use the detected CPU backend; Vulkan acceleration is not currently registered."
            else -> "Compare CPU and Vulkan with the same model and context before choosing a default."
        }
        return DeviceRuntimeReport(
            soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE,
            supportedAbis = Build.SUPPORTED_ABIS.toList(), totalRamBytes = memory.totalMem,
            availableRamBytes = memory.availMem, vulkanSupported = vulkan.supported,
            vulkanVersion = vulkan.version, gpuBackend = gpu, thermalStatus = thermal,
            recommendation = recommendation
        )
    }
}
