package com.jegly.offlineLLM.ui.screens

import com.jegly.offlineLLM.data.local.entities.Message

/** Pure history-selection rules used by message actions. */
internal object ChatMessageActionPolicy {
    data class EditPlan(
        val editedMessage: Message,
        val historyBeforeEdit: List<Message>,
    )

    fun planUserMessageEdit(messages: List<Message>, messageId: String): EditPlan? {
        val targetIndex = messages.indexOfFirst { it.id == messageId }
        if (targetIndex < 0 || messages[targetIndex].role != "user") return null
        return EditPlan(
            editedMessage = messages[targetIndex],
            historyBeforeEdit = messages.take(targetIndex),
        )
    }

    fun userMessageForAssistant(messages: List<Message>, assistantMessageId: String): Message? {
        val assistantIndex = messages.indexOfFirst {
            it.id == assistantMessageId && it.role == "assistant"
        }
        if (assistantIndex <= 0) return null
        return messages.subList(0, assistantIndex).lastOrNull { it.role == "user" }
    }
}
