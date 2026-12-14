package com.jegly.offlineLLM.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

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
                """{"type":"object","properties":{"query":{"type":"string","minLength":1,"maxLength":200},"limit":{"enum":[1,2,3,4,5]}},"required":["query","limit"],"additionalProperties":false}"""
            ).jsonObject
        ),
        FunctionToolSpec(
            name = "set_display",
            description = "Update a permitted preference.",
            parameters = Json.parseToJsonElement(
                """{"type":"object","properties":{"theme":{"enum":["light","dark"]},"show_tips":{"type":"boolean"}},"required":["theme"],"additionalProperties":false}"""
            ).jsonObject
        )
    )

    @Test
    fun grammarContainsOnlyRegisteredFunctionNamesAndNoUnregisteredTool() {
        val grammar = FunctionCallProtocol.grammarFor(tools)
        assertTrue(grammar.contains("calculate"))
        assertTrue(grammar.contains("search_documents"))
        assertTrue(grammar.contains("set_display"))
        assertFalse(grammar.contains("delete_files"))
        assertTrue(grammar.contains("json_char"))
        assertTrue(grammar.contains("function_call_0"))
    }

    @Test
    fun parsesRegisteredCallAndValidatesArguments() {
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
    fun optionalPropertiesAreRepresentedInGrammarAndValidated() {
        val validWithoutOptional = FunctionCallProtocol.parseAndValidate(
            """{"name":"set_display","arguments":{"theme":"dark"}}""",
            tools
        )
        val validWithOptional = FunctionCallProtocol.parseAndValidate(
            """{"name":"set_display","arguments":{"theme":"light","show_tips":true}}""",
            tools
        )
        assertNotNull(validWithoutOptional)
        assertNotNull(validWithOptional)
    }

    @Test
    fun rejectsAdditionalPropertiesAndOutOfRangeEnumValues() {
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"calculate","arguments":{"expression":"1+1","shell":"bad"}}""",
                tools
            )
        )
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"search_documents","arguments":{"query":"local files","limit":9}}""",
                tools
            )
        )
    }

    @Test
    fun refusesSchemaKeywordsThatWouldWeakenGenerationConstraints() {
        val unsupported = FunctionToolSpec(
            "pattern_tool",
            "Has a regexp property constraint.",
            Json.parseToJsonElement(
                """{"type":"object","properties":{"name":{"type":"string","pattern":"^[a-z]+$"}},"required":["name"],"additionalProperties":false}"""
            ).jsonObject
        )
        assertTrue(runCatching { FunctionCallProtocol.grammarFor(listOf(unsupported)) }.isFailure)
    }

    @Test
    fun boundedIntegerRangesAreEncodedAsExactGrammarAlternatives() {
        val bounded = FunctionToolSpec(
            "set_level",
            "Set a level in the permitted range.",
            Json.parseToJsonElement(
                """{"type":"object","properties":{"level":{"type":"integer","minimum":2,"maximum":6,"multipleOf":2}},"required":["level"],"additionalProperties":false}"""
            ).jsonObject
        )
        val grammar = FunctionCallProtocol.grammarFor(listOf(bounded))
        assertTrue(grammar.contains("\"2\" | \"4\" | \"6\""))
        assertNotNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"set_level","arguments":{"level":4}}""",
                listOf(bounded)
            )
        )
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"set_level","arguments":{"level":8}}""",
                listOf(bounded)
            )
        )
    }

    @Test
    fun objectPropertyCountBoundsRestrictGeneratedShapes() {
        val constrained = FunctionToolSpec(
            "profile",
            "Create a profile.",
            Json.parseToJsonElement(
                """{"type":"object","properties":{"name":{"type":"string"},"age":{"type":"integer"},"city":{"type":"string"}},"required":["name"],"minProperties":2,"maxProperties":2,"additionalProperties":false}"""
            ).jsonObject
        )
        val grammar = FunctionCallProtocol.grammarFor(listOf(constrained))
        assertTrue(grammar.contains("function_call_0"))
        assertTrue(grammar.contains("schema_"))

        // GBNF stores JSON property names as escaped string literals. Compare the
        // complete grammar rather than assuming the raw unescaped key is present.
        val renamedSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"label":{"type":"string"},"age":{"type":"integer"},"city":{"type":"string"}},"required":["label"],"minProperties":2,"maxProperties":2,"additionalProperties":false}"""
        ).jsonObject
        val renamed = constrained.copy(parameters = renamedSchema)
        assertFalse(grammar == FunctionCallProtocol.grammarFor(listOf(renamed)))
        assertNotNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"profile","arguments":{"name":"A","age":10}}""",
                listOf(constrained)
            )
        )
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"profile","arguments":{"name":"A"}}""",
                listOf(constrained)
            )
        )
        assertNull(
            FunctionCallProtocol.parseAndValidate(
                """{"name":"profile","arguments":{"name":"A","age":10,"city":"X"}}""",
                listOf(constrained)
            )
        )
    }

    @Test
    fun validatesTypedAdditionalPropertiesAndUniqueArrayItems() {
        val objectSchema = Json.parseToJsonElement(
            """{"type":"object","properties":{"name":{"type":"string"}},"required":["name"],"additionalProperties":{"type":"integer","minimum":1,"maximum":10}}"""
        ).jsonObject
        assertTrue(
            FunctionCallProtocol.isValid(
                Json.parseToJsonElement("""{"name":"ok","rank":5}"""),
                objectSchema
            )
        )
        assertFalse(
            FunctionCallProtocol.isValid(
                Json.parseToJsonElement("""{"name":"ok","rank":"five"}"""),
                objectSchema
            )
        )

        val arraySchema = Json.parseToJsonElement(
            """{"type":"array","items":{"enum":["red","blue"]},"minItems":1,"maxItems":3,"uniqueItems":true}"""
        ).jsonObject
        assertTrue(
            FunctionCallProtocol.isValid(
                Json.parseToJsonElement("""["red","blue"]"""),
                arraySchema
            )
        )
        assertFalse(
            FunctionCallProtocol.isValid(
                Json.parseToJsonElement("""["red","red"]"""),
                arraySchema
            )
        )
    }

    @Test
    fun openEndedNumericRangesAreRejectedInsteadOfWeakeningGrammar() {
        val unbounded = FunctionToolSpec(
            "counter",
            "Increment a counter.",
            Json.parseToJsonElement(
                """{"type":"object","properties":{"value":{"type":"integer","minimum":1}},"required":["value"],"additionalProperties":false}"""
            ).jsonObject
        )
        assertTrue(runCatching { FunctionCallProtocol.grammarFor(listOf(unbounded)) }.isFailure)
    }

    @Test
    fun grammarGenerationIsDeterministicAndThreadSafeUnderRepeatedLoad() {
        val expected = FunctionCallProtocol.grammarFor(tools)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (0 until 256).map {
                Callable { FunctionCallProtocol.grammarFor(tools) }
            }
            val outputs = pool.invokeAll(tasks).map { it.get() }
            assertTrue(outputs.all { it == expected })
        } finally {
            pool.shutdownNow()
        }
    }
}
