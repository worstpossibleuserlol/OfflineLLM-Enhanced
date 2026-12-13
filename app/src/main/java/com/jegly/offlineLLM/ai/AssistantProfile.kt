package com.jegly.offlineLLM.ai

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class AssistantProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val systemPrompt: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
