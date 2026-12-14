package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeCalculatorTest {
    @Test
    fun handlesPrecedenceParenthesesAndUnaryOperators() {
        assertEquals(14.0, SafeCalculator.evaluate("2 * (3 + 4)"), 0.000001)
        assertEquals(-4.0, SafeCalculator.evaluate("-2 + -2"), 0.000001)
        assertEquals(2.0, SafeCalculator.evaluate("10 % 4"), 0.000001)
        assertEquals(3.5, SafeCalculator.evaluate("7 / 2"), 0.000001)
    }

    @Test
    fun rejectsDivisionByZeroAndUnsupportedInput() {
        assertTrue(runCatching { SafeCalculator.evaluate("5 / 0") }.isFailure)
        assertTrue(runCatching { SafeCalculator.evaluate("1 + Runtime.getRuntime()") }.isFailure)
        assertTrue(runCatching { SafeCalculator.evaluate("1e1000") }.isFailure)
    }

    @Test
    fun boundsExpressionLengthAndNesting() {
        assertTrue(runCatching { SafeCalculator.evaluate("1".repeat(257)) }.isFailure)
        assertTrue(runCatching { SafeCalculator.evaluate("(".repeat(40) + "1" + ")".repeat(40)) }.isFailure)
    }

    @Test
    fun exposesOnlyExplicitLocalSlashCommands() {
        assertNotNull(LocalToolRegistry.executeSlashCommand("/tools"))
        assertNotNull(LocalToolRegistry.executeSlashCommand("/calc 2 + 2"))
        assertNotNull(LocalToolRegistry.executeSlashCommand("/date"))
        assertNotNull(LocalToolRegistry.executeSlashCommand("/time"))
        assertNull(LocalToolRegistry.executeSlashCommand("please calculate 2 + 2"))
    }
}
