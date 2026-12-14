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
        val root = java.nio.file.Files.createTempDirectory("runtime-gguf-").toFile()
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
        val root = java.nio.file.Files.createTempDirectory("runtime-mlc-").toFile()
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
    fun rejectsUnsafeMlcModelLibraryNamesAndEmptyWeightFiles() {
        val unsafeName = java.nio.file.Files.createTempDirectory("runtime-mlc-library-").toFile()
        try {
            File(unsafeName, "mlc-chat-config.json").writeText("""{"model_lib":"../libevil"}""")
            File(unsafeName, "tensor-cache.json").writeText("""{"params":[]}""")
            File(unsafeName, "params_shard_0.bin").writeBytes(byteArrayOf(1))
            assertThrows(IllegalArgumentException::class.java) {
                RuntimePackageInspector.inspect(unsafeName)
            }
        } finally {
            unsafeName.deleteRecursively()
        }

        val emptyWeights = java.nio.file.Files.createTempDirectory("runtime-mlc-empty-").toFile()
        try {
            File(emptyWeights, "mlc-chat-config.json").writeText("""{"model_lib":"valid_model_1"}""")
            File(emptyWeights, "tensor-cache.json").writeText("""{"params":[]}""")
            File(emptyWeights, "params_shard_0.bin").writeBytes(byteArrayOf())
            assertThrows(IllegalArgumentException::class.java) {
                RuntimePackageInspector.inspect(emptyWeights)
            }
        } finally {
            emptyWeights.deleteRecursively()
        }
    }

    @Test
    fun rejectsIncompleteMlcPackage() {
        val root = java.nio.file.Files.createTempDirectory("runtime-mlc-incomplete-").toFile()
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
        val root = java.nio.file.Files.createTempDirectory("runtime-mnn-").toFile()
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
    fun rejectsEmptyMnnWeightsAndEmptyConfiguration() {
        val emptyWeights = java.nio.file.Files.createTempDirectory("runtime-mnn-empty-").toFile()
        try {
            File(emptyWeights, "config.json").writeText("""{"backend_type":"cpu"}""")
            File(emptyWeights, "llm.mnn").writeBytes(byteArrayOf())
            assertThrows(IllegalArgumentException::class.java) {
                RuntimePackageInspector.inspect(emptyWeights)
            }
        } finally {
            emptyWeights.deleteRecursively()
        }

        val emptyConfig = java.nio.file.Files.createTempDirectory("runtime-mnn-config-").toFile()
        try {
            File(emptyConfig, "config.json").writeText("""{}""")
            File(emptyConfig, "llm.mnn").writeBytes(byteArrayOf(1))
            assertThrows(IllegalArgumentException::class.java) {
                RuntimePackageInspector.inspect(emptyConfig)
            }
        } finally {
            emptyConfig.deleteRecursively()
        }
    }

    @Test
    fun rejectsMnnFolderWithoutWeightsAndUnknownFolders() {
        val root = java.nio.file.Files.createTempDirectory("runtime-mnn-incomplete-").toFile()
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
