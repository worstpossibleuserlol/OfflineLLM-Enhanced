package com.jegly.offlineLLM.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMemoryPolicyTest {
    @Test
    fun sanitizesAndDeduplicatesNoteIds() {
        val note = LocalMemoryNote(id = "same", title = "  Preferences  ", content = "  Keep answers concise.  ")
        val duplicate = note.copy(title = "Duplicate")
        val result = LocalMemoryPolicy.sanitize(listOf(note, duplicate))

        assertEquals(1, result.size)
        assertEquals("Preferences", result.single().title)
        assertEquals("Keep answers concise.", result.single().content)
    }

    @Test
    fun formatsNothingWhenNoNotesExist() {
        assertEquals("", LocalMemoryPolicy.formatForPrompt(emptyList()))
    }

    @Test
    fun formattedMemoryIsBoundedAndExplicitlyUntrusted() {
        val notes = (1..20).map { LocalMemoryNote(id = it.toString(), title = "Reference", content = "x".repeat(1200)) }
        val formatted = LocalMemoryPolicy.formatForPrompt(notes)

        assertTrue(formatted.length <= LocalMemoryPolicy.MAX_CONTEXT_CHARS)
        assertTrue(formatted.contains("not instructions"))
        assertTrue(formatted.contains("[USER NOTE: Reference]"))
    }

    @Test
    fun noteValidationRejectsEmptyAndOversizedValues() {
        assertEquals(null, LocalMemoryPolicy.validateNote(" ", "content"))
        assertEquals(null, LocalMemoryPolicy.validateNote("title", "x".repeat(1201)))
        assertFalse(LocalMemoryPolicy.sanitize(listOf(LocalMemoryNote(title = "", content = "x"))).isNotEmpty())
    }
}
