package com.jegly.offlineLLM.ai

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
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
import kotlin.math.abs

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

/**
 * Bounded JSON Schema subset to llama.cpp GBNF.
 *
 * Supports objects (required and optional properties), arrays, strings with
 * length bounds, integer/number/boolean/null, enum and const. Unsupported schema
 * keywords fail closed rather than silently emitting a weaker grammar.
 */
object FunctionCallProtocol {
    private const val MAX_TOOLS = 12
    private const val MAX_DEPTH = 8
    private const val MAX_RULES = 64
    private const val MAX_PROPERTIES = 8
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
            val argsRule = builder.schemaRule(tool.parameters, 0)
            val rule = "function_call_" + index
            builder.addRule(
                rule,
                quote("{") + " ws " +
                    quote("\"name\"") + " ws " + quote(":") + " ws " +
                    quote(json.encodeToString(String.serializer(), tool.name)) + " ws " +
                    quote(",") + " ws " + quote("\"arguments\"") + " ws " +
                    quote(":") + " ws " + argsRule + " ws " + quote("}")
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
            require(root.keys == setOf("name", "arguments")) {
                "Function call must contain only name and arguments."
            }
            val name = root["name"]?.jsonPrimitive?.contentOrNull ?: return null
            val arguments = root["arguments"]?.jsonObject ?: return null
            val tool = tools.firstOrNull { it.name == name } ?: return null
            require(isValid(arguments, tool.parameters))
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
                val additionalSchema = schema["additionalProperties"]
                val min = schema["minProperties"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                val max = schema["maxProperties"]?.jsonPrimitive?.content?.toIntOrNull() ?: MAX_PROPERTIES
                obj.size in min..max && obj.all { (key, item) ->
                    val child = properties[key] as? JsonObject
                    if (child != null) {
                        isValid(item, child, depth + 1)
                    } else {
                        when (additionalSchema) {
                            is JsonObject -> isValid(item, additionalSchema, depth + 1)
                            is JsonPrimitive -> additionalSchema.booleanOrNull ?: false
                            else -> true
                        }
                    }
                }
            }
            "array" -> {
                val array = value as? JsonArray ?: return false
                val min = schema["minItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                val max = schema["maxItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 8
                val itemSchema = schema["items"] as? JsonObject ?: return false
                val unique = schema["uniqueItems"]?.jsonPrimitive?.booleanOrNull ?: false
                array.size in min..max &&
                    (!unique || array.distinct().size == array.size) &&
                    array.all { isValid(it, itemSchema, depth + 1) }
            }
            "string" -> {
                val primitive = value as? JsonPrimitive ?: return false
                if (!primitive.isString) return false
                val min = schema["minLength"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                val max = schema["maxLength"]?.jsonPrimitive?.content?.toIntOrNull() ?: 256
                primitive.content.length in min..max
            }
            "integer" -> {
                val number = (value as? JsonPrimitive)?.longOrNull ?: return false
                val min = schema["minimum"]?.jsonPrimitive?.doubleOrNull
                val max = schema["maximum"]?.jsonPrimitive?.doubleOrNull
                val exclusiveMin = schema["exclusiveMinimum"]?.jsonPrimitive?.doubleOrNull
                val exclusiveMax = schema["exclusiveMaximum"]?.jsonPrimitive?.doubleOrNull
                (min == null || number.toDouble() >= min) &&
                    (max == null || number.toDouble() <= max) &&
                    (exclusiveMin == null || number.toDouble() > exclusiveMin) &&
                    (exclusiveMax == null || number.toDouble() < exclusiveMax)
            }
            "number" -> {
                val number = (value as? JsonPrimitive)?.doubleOrNull ?: return false
                if (!number.isFinite()) return false
                val min = schema["minimum"]?.jsonPrimitive?.doubleOrNull
                val max = schema["maximum"]?.jsonPrimitive?.doubleOrNull
                val exclusiveMin = schema["exclusiveMinimum"]?.jsonPrimitive?.doubleOrNull
                val exclusiveMax = schema["exclusiveMaximum"]?.jsonPrimitive?.doubleOrNull
                val multiple = schema["multipleOf"]?.jsonPrimitive?.contentOrNull
                    ?.let { runCatching { java.math.BigDecimal(it) }.getOrNull() }
                val decimal = (value as? JsonPrimitive)?.contentOrNull
                    ?.let { runCatching { java.math.BigDecimal(it) }.getOrNull() } ?: return false
                (min == null || number >= min) &&
                    (max == null || number <= max) &&
                    (exclusiveMin == null || number > exclusiveMin) &&
                    (exclusiveMax == null || number < exclusiveMax) &&
                    (multiple == null || multiple.signum() > 0 &&
                        decimal.remainder(multiple).compareTo(java.math.BigDecimal.ZERO) == 0)
            }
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
            val unsupported = setOf(
                "pattern", "format", "oneOf", "anyOf", "allOf", "not",
                "if", "then", "else", "dependentRequired", "dependentSchemas",
                "prefixItems", "uniqueItems", "patternProperties", "propertyNames"
            )
            require(schema.keys.none { it in unsupported }) {
                "This JSON Schema uses a keyword not supported by the on-device grammar."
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
                    require(properties.size <= MAX_PROPERTIES) {
                        "Grammar-constrained objects support at most " + MAX_PROPERTIES + " properties."
                    }
                    val requiredArray = schema["required"] as? JsonArray ?: JsonArray(emptyList())
                    val required = requiredArray.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet()
                    require(required.size == requiredArray.size && required.all { it in properties.keys }) {
                        "Object required entries must refer to declared property names."
                    }
                    require(schema["additionalProperties"]?.jsonPrimitive?.booleanOrNull == false) {
                        "Constrained objects must explicitly set additionalProperties to false."
                    }
                    val optional = properties.keys.filter { it !in required }
                    val minProperties = schema["minProperties"]?.jsonPrimitive?.content?.toIntOrNull() ?: required.size
                    val maxProperties = schema["maxProperties"]?.jsonPrimitive?.content?.toIntOrNull() ?: properties.size
                    require(minProperties in required.size..MAX_PROPERTIES &&
                        maxProperties in minProperties..properties.size) {
                        "Grammar-constrained objects support minProperties/maxProperties within their declared property count."
                    }
                    val total = 1 shl optional.size
                    val alternatives = (0 until total).mapNotNull { mask ->
                        val included = required + optional.filterIndexed { index, _ -> (mask and (1 shl index)) != 0 }
                        if (included.size !in minProperties..maxProperties) return@mapNotNull null
                        val members = properties.entries.filter { it.key in included }.map { entry ->
                            val child = entry.value as? JsonObject ?: error("Property schema must be an object.")
                            val childRule = schemaRule(child, depth + 1)
                            quote(json.encodeToString(String.serializer(), entry.key)) +
                                " ws " + quote(":") + " ws " + childRule
                        }
                        if (members.isEmpty()) quote("{") + " ws " + quote("}")
                        else quote("{") + " ws " +
                            members.joinToString(" ws " + quote(",") + " ws ") +
                            " ws " + quote("}")
                    }
                    addRule(name, alternatives.distinct().joinToString(" | "))
                }
                "array" -> {
                    val child = schema["items"] as? JsonObject ?: error("Array schema needs items.")
                    val itemRule = schemaRule(child, depth + 1)
                    val min = schema["minItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val max = schema["maxItems"]?.jsonPrimitive?.content?.toIntOrNull() ?: 8
                    require(min in 0..8 && max in 0..8 && min <= max) {
                        "Grammar-constrained arrays support 0–8 items."
                    }
                    val repeated = when {
                        max == 0 -> ""
                        min == 0 -> "(" + itemRule + " (" + quote(",") + " ws " + itemRule + "){0," + (max - 1) + "})?"
                        else -> itemRule + " (" + quote(",") + " ws " + itemRule + "){" + (min - 1) + "," + (max - 1) + "}"
                    }
                    addRule(name, quote("[") + " ws " + repeated + " ws " + quote("]"))
                }
                "string" -> {
                    val min = schema["minLength"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val max = schema["maxLength"]?.jsonPrimitive?.content?.toIntOrNull() ?: 256
                    require(min in 0..256 && max in 0..256 && min <= max) {
                        "Grammar-constrained strings support 0–256 characters."
                    }
                    addRule(name, quote("\"") + " json_char{" + min + "," + max + "} " + quote("\""))
                }
                "integer", "number" -> {
                    val hasNumericBounds = schema.keys.any {
                        it in setOf("minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum", "multipleOf")
                    }
                    if (!hasNumericBounds) {
                        addRule(name, if (schema["type"]?.jsonPrimitive?.contentOrNull == "integer") "integer" else "number")
                    } else {
                        val alternatives = boundedNumericLiterals(schema)
                        require(alternatives.isNotEmpty()) {
                            "Numeric constraints must describe a non-empty integer-valued range of at most 128 values."
                        }
                        addRule(name, alternatives.joinToString(" | ") { quote(it) })
                    }
                }
                "boolean" -> addRule(name, quote("true") + " | " + quote("false"))
                "null" -> addRule(name, quote("null"))
                else -> error("Unsupported or missing JSON Schema type.")
            }
            return name
        }

        /**
         * Converts a finite integer-valued numeric range into literal grammar alternatives.
         * This avoids accepting out-of-range values during generation. Open-ended, fractional,
         * non-finite and very wide ranges are rejected rather than silently weakened.
         */
        private fun boundedNumericLiterals(schema: JsonObject): List<String> {
            val minimum = schema["minimum"]?.jsonPrimitive?.doubleOrNull
            val maximum = schema["maximum"]?.jsonPrimitive?.doubleOrNull
            val exclusiveMinimum = schema["exclusiveMinimum"]?.jsonPrimitive?.doubleOrNull
            val exclusiveMaximum = schema["exclusiveMaximum"]?.jsonPrimitive?.doubleOrNull
            val multipleOf = schema["multipleOf"]?.jsonPrimitive?.doubleOrNull ?: 1.0
            require(minimum == null || minimum.isFinite())
            require(maximum == null || maximum.isFinite())
            require(exclusiveMinimum == null || exclusiveMinimum.isFinite())
            require(exclusiveMaximum == null || exclusiveMaximum.isFinite())
            require(multipleOf.isFinite() && multipleOf > 0.0 && multipleOf % 1.0 == 0.0)
            require(minimum != null || exclusiveMinimum != null)
            require(maximum != null || exclusiveMaximum != null)

            require(listOfNotNull(minimum, maximum, exclusiveMinimum, exclusiveMaximum)
                .all { it in -1_000_000.0..1_000_000.0 }) {
                "Numeric grammar bounds must be within -1,000,000 to 1,000,000."
            }
            val lower = when {
                minimum != null && exclusiveMinimum != null ->
                    maxOf(kotlin.math.ceil(minimum).toLong(), kotlin.math.floor(exclusiveMinimum).toLong() + 1L)
                minimum != null -> kotlin.math.ceil(minimum).toLong()
                else -> kotlin.math.floor(exclusiveMinimum!!).toLong() + 1L
            }
            val upper = when {
                maximum != null && exclusiveMaximum != null ->
                    minOf(kotlin.math.floor(maximum).toLong(), kotlin.math.ceil(exclusiveMaximum).toLong() - 1L)
                maximum != null -> kotlin.math.floor(maximum).toLong()
                else -> kotlin.math.ceil(exclusiveMaximum!!).toLong() - 1L
            }
            require(upper >= lower && upper - lower <= 4096L) {
                "Numeric range is too wide for bounded grammar generation."
            }
            val step = multipleOf.toLong()
            val remainder = Math.floorMod(lower, step)
            val first = if (remainder == 0L) lower else Math.addExact(lower, step - remainder)
            if (first > upper) return emptyList()
            val count = (upper - first) / step + 1L
            require(count <= 128L) { "Numeric grammar supports at most 128 values." }
            return (0 until count.toInt()).map { index ->
                (first + index.toLong() * step).toString()
            }
        }

        fun render(): String {
            val helperRules = listOf(
                "ws ::= | \" \" | \"\\n\" [ \\t]{0,20} | \"\\r\"",
                "json_char ::= [^\"\\\\\\x7F\\x00-\\x1F] | \"\\\\\" ([\"\\\\/bfnrt] | \"u\" [0-9a-fA-F]{4})",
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
