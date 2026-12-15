package com.jegly.offlineLLM.ui.screens

import com.jegly.offlineLLM.data.local.entities.Message

/** Pure history-selection rules used by message actions. */
internal object ChatMessageActionPolicy {
    fun userMessageForAssistant(messages: List<Message>, assistantMessageId: String): Message? {
        val assistantIndex = messages.indexOfFirst {
            it.id == assistantMessageId && it.role == "assistant"
        }
        if (assistantIndex <= 0) return null
        return messages.subList(0, assistantIndex).lastOrNull { it.role == "user" }
    }
}
