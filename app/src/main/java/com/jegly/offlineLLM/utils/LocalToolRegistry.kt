package com.jegly.offlineLLM.utils

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Minimal offline tools with explicit user invocation.
 *
 * Only deterministic, read-only local utilities are exposed here. There is no
 * model-generated command execution, shell access, network access or file access.
 */
object LocalToolRegistry {
    fun executeSlashCommand(input: String): String? {
        val command = input.trim()
        return when {
            command == "/tools" -> "Available local tools: /calc <expression>, /date, /time. These commands run locally and do not call the model."
            command == "/calc" -> "Calculator usage: /calc (2 + 3) * 4"
            command.startsWith("/calc ", ignoreCase = true) -> {
                val expression = command.substringAfter(' ').trim()
                runCatching { SafeCalculator.evaluate(expression) }
                    .fold(
                        onSuccess = { "Calculator result: ${formatNumber(it)}" },
                        onFailure = { "Calculator error: ${it.message ?: "invalid expression"}" }
                    )
            }
            command == "/date" -> "Device date: ${LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu", Locale.getDefault()))}"
            command == "/time" -> "Device local time: ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault()))}"
            else -> null
        }
    }

    private fun formatNumber(value: Double): String =
        if (value == 0.0) "0" else BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

/** Small recursive-descent arithmetic parser; never evaluates source code. */
object SafeCalculator {
    private data class Token(val number: String? = null, val symbol: Char? = null)
    private val tokenPattern = Regex("""\\s*(?:(\\d+(?:\\.\\d*)?|\\.\\d+)|([()+\\-*/%]))""")

    fun evaluate(expression: String): Double {
        require(expression.length in 1..256) { "Expression must contain 1–256 characters." }
        val tokens = tokenize(expression.trim())
        require(tokens.size <= 128) { "Expression is too complex." }
        val parser = Parser(tokens)
        val result = parser.parse()
        require(result.isFinite() && abs(result) <= 1.0e100) { "Result is outside the supported numeric range." }
        return result
    }

    private fun tokenize(expression: String): List<Token> {
        require(expression.isNotBlank()) { "Enter an arithmetic expression." }
        val tokens = mutableListOf<Token>()
        var position = 0
        while (position < expression.length) {
            val match = tokenPattern.find(expression, position)
            require(match != null && match.range.first == position) {
                "Unsupported character at position ${position + 1}."
            }
            val number = match.groups[1]?.value
            val symbol = match.groups[2]?.value?.firstOrNull()
            tokens += Token(number = number, symbol = symbol)
            position = match.range.last + 1
        }
        return tokens
    }

    private class Parser(private val tokens: List<Token>) {
        private var index = 0

        fun parse(): Double {
            val result = expression(0)
            require(index == tokens.size) { "Unexpected token." }
            return result
        }

        private fun expression(depth: Int): Double {
            checkDepth(depth)
            var value = term(depth + 1)
            while (peek('+') || peek('-')) {
                val operator = takeSymbol()
                val right = term(depth + 1)
                value = checked(if (operator == '+') value + right else value - right)
            }
            return value
        }

        private fun term(depth: Int): Double {
            checkDepth(depth)
            var value = unary(depth + 1)
            while (peek('*') || peek('/') || peek('%')) {
                val operator = takeSymbol()
                val right = unary(depth + 1)
                if ((operator == '/' || operator == '%') && right == 0.0) {
                    throw IllegalArgumentException("Division by zero.")
                }
                value = checked(
                    when (operator) {
                        '*' -> value * right
                        '/' -> value / right
                        else -> value % right
                    }
                )
            }
            return value
        }

        private fun unary(depth: Int): Double {
            checkDepth(depth)
            return when {
                peek('+') -> { takeSymbol(); unary(depth + 1) }
                peek('-') -> { takeSymbol(); checked(-unary(depth + 1)) }
                else -> primary(depth + 1)
            }
        }

        private fun primary(depth: Int): Double {
            checkDepth(depth)
            val token = tokens.getOrNull(index) ?: throw IllegalArgumentException("Expected a number.")
            if (token.symbol == '(') {
                index++
                val value = expression(depth + 1)
                require(peek(')')) { "Missing closing parenthesis." }
                index++
                return value
            }
            val number = token.number ?: throw IllegalArgumentException("Expected a number.")
            index++
            return checked(number.toDouble())
        }

        private fun peek(symbol: Char): Boolean = tokens.getOrNull(index)?.symbol == symbol

        private fun takeSymbol(): Char {
            val symbol = tokens.getOrNull(index)?.symbol
                ?: throw IllegalArgumentException("Expected an operator.")
            index++
            return symbol
        }

        private fun checkDepth(depth: Int) {
            require(depth <= 32) { "Expression nesting is too deep." }
        }

        private fun checked(value: Double): Double {
            require(value.isFinite() && abs(value) <= 1.0e100) {
                "Result is outside the supported numeric range."
            }
            return value
        }
    }
}
