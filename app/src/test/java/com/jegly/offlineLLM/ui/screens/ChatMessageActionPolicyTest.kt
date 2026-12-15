package com.jegly.offlineLLM.ui.screens

import com.jegly.offlineLLM.data.local.entities.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMessageActionPolicyTest {
    private fun message(id: String, role: String) =
        Message(id = id, conversationId = "chat-1", role = role, content = id)

    @Test
    fun editPlanKeepsOnlyHistoryBeforeEditedUserTurn() {
        val history = listOf(
            message("user-1", "user"),
            message("assistant-1", "assistant"),
            message("user-2", "user"),
            message("assistant-2", "assistant")
        )

        val plan = ChatMessageActionPolicy.planUserMessageEdit(history, "user-2")

        assertEquals("user-2", plan?.editedMessage?.id)
        assertEquals(listOf("user-1", "assistant-1"), plan?.historyBeforeEdit?.map { it.id })
        assertEquals(4, history.size)
    }

    @Test
    fun editPlanRejectsMissingAndAssistantMessages() {
        val history = listOf(message("user-1", "user"), message("assistant-1", "assistant"))

        assertNull(ChatMessageActionPolicy.planUserMessageEdit(history, "missing"))
        assertNull(ChatMessageActionPolicy.planUserMessageEdit(history, "assistant-1"))
    }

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
