package com.jegly.offlineLLM.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantProfileArchiveCodecTest {
    @Test
    fun exportAndImportMergesProfilesWithFreshIds() {
        val original = AssistantProfile(
            id = "original-id",
            name = "Study helper",
            systemPrompt = "Explain concepts with examples.",
            createdAt = 10L,
            updatedAt = 20L
        )
        val existing = listOf(
            AssistantProfile(
                id = "existing-id",
                name = "Coder",
                systemPrompt = "Review code carefully."
            )
        )

        val archive = AssistantProfileArchiveCodec.encode(listOf(original))
        val imported = AssistantProfileArchiveCodec.merge(archive, existing, now = 500L)

        assertEquals(2, imported.size)
        assertEquals("existing-id", imported[0].id)
        assertEquals("Study helper", imported[1].name)
        assertEquals(original.systemPrompt, imported[1].systemPrompt)
        assertNotEquals(original.id, imported[1].id)
        assertEquals(500L, imported[1].createdAt)
        assertEquals(500L, imported[1].updatedAt)
    }

    @Test
    fun importingTheSameArchiveTwiceDoesNotDuplicateProfiles() {
        val original = AssistantProfile(
            name = "Writer",
            systemPrompt = "Write clear and concise explanations."
        )
        val archive = AssistantProfileArchiveCodec.encode(listOf(original))
        val first = AssistantProfileArchiveCodec.merge(archive, emptyList(), now = 100L)
        val second = AssistantProfileArchiveCodec.merge(archive, first, now = 200L)

        assertEquals(1, first.size)
        assertEquals(first, second)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedArchiveVersion() {
        val invalid = """{"format":"offlinellm-assistant-profiles","version":99,"profiles":[{"name":"x","systemPrompt":"y"}]}"""
        AssistantProfileArchiveCodec.merge(invalid, emptyList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedProfilePrompt() {
        val tooLong = AssistantProfile(
            name = "Large",
            systemPrompt = "x".repeat(AssistantProfileArchiveCodec.MAX_PROMPT_CHARS + 1)
        )
        AssistantProfileArchiveCodec.encode(listOf(tooLong))
    }

    @Test
    fun duplicateNamesWithDifferentPromptsRemainDistinct() {
        val archive = AssistantProfileArchiveCodec.encode(
            listOf(
                AssistantProfile(name = "Helper", systemPrompt = "Prompt A"),
                AssistantProfile(name = "Helper", systemPrompt = "Prompt B")
            )
        )
        val imported = AssistantProfileArchiveCodec.merge(archive, emptyList())

        assertEquals(2, imported.size)
        assertTrue(imported.all { it.name == "Helper" })
        assertNotEquals(imported[0].id, imported[1].id)
    }
}
