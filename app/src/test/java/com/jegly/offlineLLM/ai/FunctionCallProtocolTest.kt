package com.jegly.offlineLLM.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FunctionCallProtocolTest {
    private val tools = listOf(
        FunctionToolSpec(
            name = "calculate",
            description = "Calculate a basic arithmetic expression.",
            parameters = Json.parseToJsonElement(
                """{"type":"object","properties":{"expression":{"type":"string","minLength":1,"maxLength":256}},"required":["expression"],"additionalProperties":false}"""
            ).jsonObject
        ),
        FunctionToolSpec(
            name = "search_documents",
            description = "Search the local document index.",
            parameters = Json.parseToJsonElement(
                """{"type":"object","properties":{"query":{"type":"string"},"limit":{"type":"integer"}},"required":["query","limit"],"additionalProperties":false}"""
            ).jsonObject
        )
    )

    @Test
    fun grammarContainsOnlyRegisteredFunctionNames() {
        val grammar = FunctionCallProtocol.grammarFor(tools)
        assertTrue(grammar.contains("calculate"))
        assertTrue(grammar.contains("search_documents"))
        assertTrue(grammar.contains("function_call_0"))
        assertTrue(grammar.contains("json_string"))
        assertFalse(grammar.contains("additionalProperties"))
    }

    @Test
    fun parsesARegisteredCallAndValidatesItsArguments() {
        val call = FunctionCallProtocol.parseAndValidate(
            """{"name":"calculate","arguments":{"expression":"(2+3)*4"}}""",
            tools
        )
        assertNotNull(call)
        assertEquals("calculate", call?.name)
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"delete_files","arguments":{"path":"/"}}""",
                tools
            )
        )
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"calculate","arguments":{"expression":""}}""",
                tools
            )
        )
    }

    @Test
    fun rejectsUnregisteredAdditionalProperties() {
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"calculate","arguments":{"expression":"1+1","shell":"bad"}}""",
                tools
            )
        )
    }
}
