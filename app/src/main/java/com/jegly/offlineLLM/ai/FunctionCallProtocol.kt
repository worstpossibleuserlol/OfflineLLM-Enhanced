package com.jegly.offlineLLM.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class FunctionToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

data class PendingFunctionCall(
    val name: String,
    val arguments: JsonObject,
    val rawJson: String
)

/** Converts a bounded JSON Schema subset into GBNF for native llama.cpp constrained decoding. */
object FunctionCallProtocol {
    private const val MAX_TOOLS = 12
    private const val MAX_DEPTH = 8
    private const val MAX_RULES = 64
    private val json = Json { ignoreUnknownKeys = true }

    fun grammarFor(tools: List<FunctionToolSpec>): String {
        require(tools.isNotEmpty() && tools.size <= MAX_TOOLS) {
            "Function calling supports 1–" + MAX_TOOLS + " tools per request."
        }
        require(tools.map { it.name }.distinct().size == tools.size) { "Function names must be unique." }
        val builder = GrammarBuilder()
        val callRules = tools.mapIndexed { index, tool ->
            require(tool.name.matches(Regex("^[a-zA-Z][a-zA-Z0-9_]{0,63}$"))) {
                "Invalid function name: " + tool.name
            }
            require(tool.description.length <= 512) { "Function description is too long." }
            val argumentsRule = builder.schemaRule(tool.parameters, 0)
            val rule = "function_call_" + index
            builder.addRule(
                rule,
                quote("{") + " ws " +
                    quote("\"name\"") + " ws " + quote(":") + " ws " +
                    quote(json.encodeToString(String.serializer(), tool.name)) + " ws " +
                    quote(",") + " ws " + quote("\"arguments\"") + " ws " +
                    quote(":") + " ws " + argumentsRule + " ws " + quote("}")
            )
            rule
        }
        builder.addRule("root", callRules.joinToString(" | ") + " ws")
        return builder.render()
    }

    fun parseAndValidate(raw: String, tools: List<FunctionToolSpec>): PendingFunctionCall? {
        if (raw.length !in 2..32_768) return null
        return runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            val name = root["name"]?.jsonPrimitive?.contentOrNull ?: return null
            val arguments = root["arguments"]?.jsonObject ?: return null
            val tool = tools.firstOrNull { it.name == name } ?: return null
            require(isValid(arguments, tool.parameters, 0))
            PendingFunctionCall(name, arguments, raw)
        }.getOrNull()
    }

    fun isValid(value: JsonElement, schema: JsonObject, depth: Int = 0): Boolean {
        if (depth > MAX_DEPTH) return false
        val enumValues = schema["enum"] as? JsonArray
        if (enumValues != null && value !in enumValues) return false
        schema["const"]?.let { if (value != it) return false }

        return when (schema["type"]?.jsonPrimitive?.contentOrNull) {
            "object" -> {
                val obj = value as? JsonObject ?: return false
                val properties = schema["properties"] as? JsonObject ?: JsonObject(emptyMap())
                val required = (schema["required"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                if (!obj.keys.containsAll(required)) return false
                val additional = schema["additionalProperties"]?.jsonPrimitive?.booleanOrNull ?: true
                if (!additional && obj.keys.any { it !in properties.keys }) return false
                obj.all { (key, item) ->
                    val child = properties[key] as? JsonObject
                    if (child == null) additional else isValid(item, child, depth + 1)
                }
            }
            "array" -> {
                val array = value as? JsonArray ?: return false
                val min = schema["minItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                val max = schema["maxItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 64
                val itemSchema = schema["items"] as? JsonObject ?: return false
                array.size in min..max && array.all { isValid(it, itemSchema, depth + 1) }
            }
            "string" -> {
                val primitive = value as? JsonPrimitive ?: return false
                if (!primitive.isString) return false
                val min = schema["minLength"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                val max = schema["maxLength"]?.jsonPrimitive?.content?.toIntOrNull() ?: 32_768
                primitive.content.length in min..max
            }
            "integer" -> (value as? JsonPrimitive)?.longOrNull != null
            "number" -> (value as? JsonPrimitive)?.doubleOrNull?.isFinite() == true
            "boolean" -> (value as? JsonPrimitive)?.booleanOrNull != null
            "null" -> value == Json.parseToJsonElement("null")
            null -> enumValues != null || schema.containsKey("const")
            else -> false
        }
    }

    private class GrammarBuilder {
        private val rules = linkedMapOf<String, String>()
        private var nextRule = 0

        fun addRule(name: String, expression: String) {
            require(rules.size < MAX_RULES) { "Function schema creates too many grammar rules." }
            rules[name] = expression
        }

        fun schemaRule(schema: JsonObject, depth: Int): String {
            require(depth <= MAX_DEPTH) { "Function schema is nested too deeply." }
            require(schema["pattern"] == null) {
                "Regular-expression string patterns are not supported in this grammar version."
            }
            val name = "schema_" + nextRule++
            val enums = schema["enum"] as? JsonArray
            val constant = schema["const"]
            if (constant != null || enums != null) {
                val values = enums ?: JsonArray(listOf(constant!!))
                require(values.isNotEmpty() && values.size <= 32) { "Schema enum must contain 1–32 values." }
                addRule(name, values.joinToString(" | ") { quote(it.toString()) })
                return name
            }

            when (schema["type"]?.jsonPrimitive?.contentOrNull) {
                "object" -> {
                    val properties = schema["properties"] as? JsonObject ?: JsonObject(emptyMap())
                    require(properties.size in 1..16) { "Function objects need 1–16 declared properties." }
                    val required = (schema["required"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                    require(required.containsAll(properties.keys)) {
                        "For constrained function calls, declare every property as required."
                    }
                    val additional = schema["additionalProperties"]?.jsonPrimitive?.booleanOrNull ?: false
                    require(!additional) { "Function objects must set additionalProperties to false." }
                    val entries = properties.entries.map { entry ->
                        val child = entry.value as? JsonObject ?: error("Property schema must be an object.")
                        val childRule = schemaRule(child, depth + 1)
                        quote(json.encodeToString(String.serializer(), entry.key)) + " ws " +
                            quote(":") + " ws " + childRule
                    }
                    addRule(name, quote("{") + " ws " +
                        entries.joinToString(" ws " + quote(",") + " ws ") +
                        " ws " + quote("}"))
                }
                "array" -> {
                    val child = schema["items"] as? JsonObject ?: error("Array schema needs items.")
                    val itemRule = schemaRule(child, depth + 1)
                    val min = schema["minItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val max = schema["maxItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 8
                    require(min in 0..8 && max in 1..8 && min <= max) {
                        "Grammar-constrained arrays support 0–8 items."
                    }
                    val repeated = if (min == 0) {
                        "(" + itemRule + " (" + quote(",") + " ws " + itemRule + "){0," + (max - 1) + "})?"
                    } else {
                        itemRule + " (" + quote(",") + " ws " + itemRule + "){" + (min - 1) + "," + (max - 1) + "}"
                    }
                    addRule(name, quote("[") + " ws " + repeated + " ws " + quote("]"))
                }
                "string" -> addRule(name, "json_string")
                "integer" -> addRule(name, "integer")
                "number" -> addRule(name, "number")
                "boolean" -> addRule(name, quote("true") + " | " + quote("false"))
                "null" -> addRule(name, quote("null"))
                else -> error("Unsupported or missing JSON Schema type.")
            }
            return name
        }

        fun render(): String {
            val helperRules = listOf(
                "ws ::= | \" \" | \"\\n\" [ \\t]{0,20} | \"\\r\"",
                "json_string ::= \"\\\"\" ([^\"\\\\\\x7F\\x00-\\x1F] | \"\\\\\" ([\"\\\\bfnrt] | \"u\" [0-9a-fA-F]{4}))* \"\\\"\"",
                "integer ::= \"-\"? (\"0\" | [1-9] [0-9]{0,15})",
                "number ::= integer (\".\" [0-9]+)? ([eE] [-+]? [0-9]+)?"
            )
            return rules.entries.joinToString("\n") { it.key + " ::= " + it.value } +
                "\n" + helperRules.joinToString("\n") + "\n"
        }
    }

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t") + "\""
}
