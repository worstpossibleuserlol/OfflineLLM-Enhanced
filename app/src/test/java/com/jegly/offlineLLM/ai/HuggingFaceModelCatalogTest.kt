package com.jegly.offlineLLM.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HuggingFaceModelCatalogTest {
    @Test
    fun parsesPublicModelsAndGatedStatus() {
        val payload = """
            [
              {"id":"Qwen/Qwen2.5-1.5B-Instruct-GGUF","downloads":1200,"likes":12,"gated":false,"sha":"abcdef0123456789"},
              {"id":"org/private-model","downloads":9,"gated":"auto","sha":"fedcba9876543210"},
              {"id":"../unsafe/repo","downloads":2}
            ]
        """.trimIndent()

        val models = HuggingFaceModelCatalog.parseModels(payload)

        assertEquals(2, models.size)
        assertEquals("Qwen/Qwen2.5-1.5B-Instruct-GGUF", models[0].id)
        assertEquals(1200L, models[0].downloads)
        assertFalse(models[0].gated)
        assertTrue(models[1].gated)
    }

    @Test
    fun parsesOnlySafeGgufFilesAndSha256Metadata() {
        val digest = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val payload = """
            {
              "siblings": [
                {"rfilename":"Q4_K_M/model.gguf","lfs":{"oid":"sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef","size":12345}},
                {"rfilename":"README.md","size":100},
                {"rfilename":"../escape.gguf","size":22},
                {"rfilename":"other/model.gguf","size":77}
              ]
            }
        """.trimIndent()

        val files = HuggingFaceModelCatalog.parseFiles(payload, "Qwen/example-gguf", "abcdef0123456789")

        assertEquals(2, files.size)
        assertEquals("Q4_K_M/model.gguf", files[0].filename)
        assertEquals(digest, files[0].sha256)
        assertEquals(12345L, files[0].sizeBytes)
        assertEquals("other/model.gguf", files[1].filename)
    }

    @Test
    fun rejectsMalformedRepositoryIdentifiers() {
        assertTrue(HuggingFaceModelCatalog.isSafeRepositoryId("owner/model"))
        assertFalse(HuggingFaceModelCatalog.isSafeRepositoryId("../model"))
        assertFalse(HuggingFaceModelCatalog.isSafeRepositoryId("owner/model/extra"))
        assertFalse(HuggingFaceModelCatalog.isSafeRepositoryId("https://example.com/model"))
    }
}
