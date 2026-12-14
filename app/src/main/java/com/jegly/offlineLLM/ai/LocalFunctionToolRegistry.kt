package com.jegly.offlineLLM.ai

import com.jegly.offlineLLM.utils.LocalKnowledgeBase
import com.jegly.offlineLLM.utils.LocalToolRegistry
import com.jegly.offlineLLM.utils.SafeCalculator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Fixed local tools only. The chat UI requires approval before every invocation. */
object LocalFunctionToolRegistry {
    val tools: List<FunctionToolSpec> = listOf(
        FunctionToolSpec(
            name = "calculate",
            description = "Evaluate a bounded arithmetic expression locally.",
            parameters = Json.parseToJsonElement(
                """{"type":"object","properties":{"expression":{"type":"string","minLength":1,"maxLength":256}},"required":["expression"],"additionalProperties":false}"""
            ).jsonObject
        ),
        FunctionToolSpec(
            name = "search_documents",
            description = "Search documents already imported into the local knowledge index.",
            parameters = Json.parseToJsonElement(
                """{"type":"object","properties":{"query":{"type":"string","minLength":1,"maxLength":200},"limit":{"type":"integer","minimum":1,"maximum":5}},"required":["query","limit"],"additionalProperties":false}"""
            ).jsonObject
        ),
        FunctionToolSpec(
            name = "device_date_time",
            description = "Read the device's local date and time.",
            parameters = Json.parseToJsonElement(
                """{"type":"object","properties":{"include_date":{"type":"boolean"},"include_time":{"type":"boolean"}},"required":["include_date","include_time"],"additionalProperties":false}"""
            ).jsonObject
        )
    )

    suspend fun execute(call: PendingFunctionCall, knowledgeBase: LocalKnowledgeBase): String {
        val spec = tools.firstOrNull { it.name == call.name }
            ?: throw IllegalArgumentException("This function is not registered.")
        require(FunctionCallProtocol.isValid(call.arguments, spec.parameters)) {
            "Function arguments did not pass the registered JSON Schema."
        }

        return when (call.name) {
            "calculate" -> {
                val expression = call.arguments.requiredString("expression")
                SafeCalculator.evaluate(expression).toString()
            }
            "search_documents" -> {
                val query = call.arguments.requiredString("query")
                val limit = call.arguments["limit"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    ?: throw IllegalArgumentException("A numeric limit is required.")
                val chunks = knowledgeBase.search(query, limit.coerceIn(1, 5))
                buildJsonArray {
                    chunks.forEach { chunk ->
                        add(buildJsonObject {
                            put("source", chunk.sourceName)
                            put("segment", chunk.ordinal + 1)
                            put("text", chunk.text.take(1800))
                        })
                    }
                }.toString()
            }
            "device_date_time" -> {
                val includeDate = call.arguments["include_date"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
                    ?: throw IllegalArgumentException("include_date must be boolean.")
                val includeTime = call.arguments["include_time"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
                    ?: throw IllegalArgumentException("include_time must be boolean.")
                val values = listOfNotNull(
                    if (includeDate) LocalToolRegistry.executeSlashCommand("/date") else null,
                    if (includeTime) LocalToolRegistry.executeSlashCommand("/time") else null
                )
                if (values.isEmpty()) "No date or time was requested." else values.joinToString("\n")
            }
            else -> throw IllegalArgumentException("This function is not available.")
        }
    }

    private fun JsonObject.requiredString(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required string argument: " + key)
}
