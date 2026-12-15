package com.jegly.offlineLLM.ui.screens

import com.jegly.offlineLLM.data.local.entities.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMessageActionPolicyTest {
    private fun message(id: String, role: String) =
        Message(id = id, conversationId = "chat-1", role = role, content = id)

    @Test
    fun assistantRegenerationUsesNearestEarlierUserTurn() {
        val history = listOf(
            message("user-1", "user"),
            message("assistant-1", "assistant"),
            message("user-2", "user"),
            message("assistant-2", "assistant")
        )

        assertEquals(
            "user-2",
            ChatMessageActionPolicy.userMessageForAssistant(history, "assistant-2")?.id
        )
    }

    @Test
    fun missingOrNonAssistantTargetsAreRejected() {
        val history = listOf(message("user-1", "user"), message("assistant-1", "assistant"))

        assertNull(ChatMessageActionPolicy.userMessageForAssistant(history, "missing"))
        assertNull(ChatMessageActionPolicy.userMessageForAssistant(history, "user-1"))
    }

    @Test
    fun assistantWithoutEarlierUserTurnIsRejected() {
        val history = listOf(message("assistant-1", "assistant"))

        assertNull(ChatMessageActionPolicy.userMessageForAssistant(history, "assistant-1"))
    }
}
