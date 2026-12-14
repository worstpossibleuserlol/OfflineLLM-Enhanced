package com.jegly.offlineLLM.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class RuntimePackageInspectorTest {
    @Test
    fun recognizesValidGgufByMagicAndDoesNotTrustExtensionAlone() {
        val root = createTempDir(prefix = "runtime-gguf-")
        val good = File(root, "model.gguf").apply { writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 1)) }
        val bad = File(root, "fake.gguf").apply { writeText("not a model") }
        try {
            assertEquals(RuntimePackageFormat.GGUF, RuntimePackageInspector.inspect(good).format)
            assertThrows(IllegalArgumentException::class.java) { RuntimePackageInspector.inspect(bad) }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recognizesMlcPackageSeparatelyFromGguf() {
        val root = createTempDir(prefix = "runtime-mlc-")
        try {
            File(root, "mlc-chat-config.json").writeText("""{"model_lib":"phi2_q4f16"}""")
            File(root, "tensor-cache.json").writeText("""{"params":[] }""")
            File(root, "params_shard_0.bin").writeBytes(byteArrayOf(1, 2, 3))
            val inspection = RuntimePackageInspector.inspect(root)
            assertEquals(RuntimePackageFormat.MLC_LLM, inspection.format)
            assertEquals("phi2_q4f16", inspection.modelLibrary)
            assertTrue(inspection.detail.contains("mlc4j"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsIncompleteMlcPackage() {
        val root = createTempDir(prefix = "runtime-mlc-incomplete-")
        try {
            File(root, "mlc-chat-config.json").writeText("""{"model_lib":"phi2_q4f16"}""")
            assertThrows(IllegalArgumentException::class.java) {
                RuntimePackageInspector.inspect(root)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recognizesMnnPackageSeparatelyAndNeedsConfigAndWeights() {
        val root = createTempDir(prefix = "runtime-mnn-")
        try {
            File(root, "config.json").writeText("""{"backend_type":"cpu"}""")
            File(root, "llm.mnn").writeBytes(byteArrayOf(1, 2, 3, 4))
            val inspection = RuntimePackageInspector.inspect(root)
            assertEquals(RuntimePackageFormat.MNN, inspection.format)
            assertTrue(inspection.detail.contains("libMNN"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsMnnFolderWithoutWeightsAndUnknownFolders() {
        val root = createTempDir(prefix = "runtime-mnn-incomplete-")
        try {
            File(root, "config.json").writeText("""{"backend_type":"cpu"}""")
            assertThrows(IllegalArgumentException::class.java) { RuntimePackageInspector.inspect(root) }
            File(root, "config.json").delete()
            File(root, "README.md").writeText("not a model")
            assertThrows(IllegalArgumentException::class.java) { RuntimePackageInspector.inspect(root) }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun backendAvailabilityNeverClaimsMlcOrMnnCanRunWithoutNativeLibraries() {
        val llama = RuntimePackageInspector.backends.first { it.id == "llama.cpp" }
        val mlc = RuntimePackageInspector.backends.first { it.id == "mlc-llm" }
        val mnn = RuntimePackageInspector.backends.first { it.id == "mnn" }

        assertEquals(RuntimeAvailability.AVAILABLE, llama.availability)
        assertEquals(RuntimeAvailability.NATIVE_RUNTIME_REQUIRED, mlc.availability)
        assertEquals(RuntimeAvailability.NATIVE_RUNTIME_REQUIRED, mnn.availability)
        assertFalse(mlc.availability == RuntimeAvailability.AVAILABLE)
        assertFalse(mnn.availability == RuntimeAvailability.AVAILABLE)
    }
}
