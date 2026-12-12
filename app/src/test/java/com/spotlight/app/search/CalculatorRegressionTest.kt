package com.spotlight.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorRegressionTest {
    @Test fun decimalArithmeticDoesNotRoundViaLong() {
        assertEquals("0.3", Calculator.evaluate("0.1+0.2"))
        assertEquals("10000000000000001", Calculator.evaluate("10^16+1"))
        assertEquals("0.00000001", Calculator.evaluate("1/100000000"))
        assertEquals("0.001", Calculator.evaluate("1E-3"))
    }

    @Test fun signedPowersAndPostfixPercentBindToTheirOperand() {
        assertEquals("-4", Calculator.evaluate("-2^2"))
        assertEquals("4", Calculator.evaluate("(-2)^2"))
        assertEquals("0.125", Calculator.evaluate("2^-3"))
        assertEquals("512", Calculator.evaluate("2^3^2"))
        assertEquals("2000", Calculator.evaluate("200/10%"))
        assertEquals("0.25", Calculator.evaluate("50%^2"))
    }

    @Test fun keepsCentsOnLargeValuesAndRoundsRepeatingFractions() {
        assertEquals("10000000000000.01", Calculator.evaluate("10^13+0.01"))
        assertEquals("1234567890123456.78", Calculator.evaluate("123456789012345678/100"))
        assertEquals("0.333333333333333", Calculator.evaluate("1/3"))
    }

    @Test fun pastedSuperscriptsArePowersRatherThanMoreDigits() {
        assertTrue(Calculator.looksLikeExpression("2²"))
        assertEquals("5", Calculator.evaluate("2²+1"))
        assertEquals("1024", Calculator.evaluate("2¹⁰"))
        assertEquals("0.25", Calculator.evaluate("2⁻²"))
        assertEquals("27", Calculator.evaluate("(1+2)³"))
    }

    @Test fun inputFromChineseKeyboardsAndConstants() {
        for (expr in listOf("２×（３＋４）", "π", "sin(pi)", "2π", "ln(e)", "2(7)", "（５０−１０）÷４")) {
            assertTrue(expr, Calculator.looksLikeExpression(expr))
        }
        assertEquals("14", Calculator.evaluate("２×（３＋４）"))
        assertEquals("14", Calculator.evaluate("2(7)"))
        assertEquals("21", Calculator.evaluate("(1+2)(3+4)"))
        assertEquals("10", Calculator.evaluate("（５０−１０）÷４"))
        assertEquals("0", Calculator.evaluate("sin(pi)"))
        assertEquals("1", Calculator.evaluate("ln(e)"))
        assertFalse(Calculator.looksLikeExpression("pixel 8"))
        assertFalse(Calculator.looksLikeExpression("12345"))
    }

    @Test fun malformedAndUnboundedInputsAreRejected() {
        for (expr in listOf("()", "2..1", "1 2", "sqrt(-1)", "tan(pi/2)", "1/0", "1e9999999",
            "2^99999", "3^3^3^3", "1+".repeat(61), "-".repeat(5000) + "1")) {
            assertNull(expr, Calculator.evaluate(expr))
        }
    }
}
