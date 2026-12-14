package com.jegly.offlineLLM.smollm

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs only on an installed Android device/emulator with the arm64 native library.
 * It exercises JNI/backend registration, not model inference; a real model file is
 * intentionally not embedded in the test APK.
 */
@RunWith(AndroidJUnit4::class)
class NativeBackendLifecycleInstrumentedTest {
    @Test
    fun backendRegistrationIsRepeatableAndReportsAreStable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = SmolLM()
        try {
            repeat(3) {
                runtime.loadBackends(context.applicationInfo.nativeLibraryDir)
            }
            val firstReport = runtime.getBackendInfo()
            val secondReport = runtime.getBackendInfo()
            val gpu = runtime.getGpuDeviceInfo()
            val vulkanInfo = runtime.getVulkanDeviceInfo()

            assertNotNull(firstReport)
            assertNotNull(secondReport)
            assertEquals(firstReport, secondReport)
            assertTrue(firstReport.length <= MAX_REPORT_CHARS)
            assertTrue(gpu.length <= MAX_GPU_NAME_CHARS)
            assertNotNull(vulkanInfo)
            assertTrue(vulkanInfo.isNotBlank())
            assertTrue(vulkanInfo.length <= MAX_VULKAN_INFO_CHARS)
            assertEquals(vulkanInfo, runtime.getVulkanDeviceInfo())
        } finally {
            runtime.close()
        }
    }

    @Test
    fun closingAnIdleNativeHandleRepeatedlyIsSafe() {
        val runtime = SmolLM()
        repeat(10) {
            runtime.close()
            assertTrue(!runtime.isLoaded())
        }
    }

    companion object {
        private const val MAX_REPORT_CHARS = 16_384
        private const val MAX_GPU_NAME_CHARS = 512
        private const val MAX_VULKAN_INFO_CHARS = 16_384
    }
}
