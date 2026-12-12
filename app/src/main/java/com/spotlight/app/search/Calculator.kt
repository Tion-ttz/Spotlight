package com.spotlight.app.search

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.pow

/** 只解析有限长度的算式。十进制四则运算与整数幂不经过 Double。 */
object Calculator {
    private const val MAX_LENGTH = 120
    private val precision = MathContext.DECIMAL128
    private val display = MathContext(15, RoundingMode.HALF_EVEN)
    private val mathChars = Regex("^[0-9a-z+*/%^().π\\s-]+$")
    private val names = Regex("[a-z]+")
    private val superscript = Regex("[⁺⁻]?[⁰¹²³⁴⁵⁶⁷⁸⁹]+")
    private val identifiers = setOf("pi", "e", "sqrt", "sin", "cos", "tan", "log", "ln", "abs", "exp")

    private fun normalize(raw: String): String {
        // 直接做 NFKC 会把 2² 当作 22。先给连续的上标加上幂运算符。
        val expanded = superscript.replace(raw) { "^(${it.value})" }
        return Normalizer.normalize(expanded, Normalizer.Form.NFKC)
            .trim().lowercase().replace('×', '*').replace('÷', '/').replace('−', '-')
    }

    fun looksLikeExpression(raw: String): Boolean {
        if (raw.length !in 1..MAX_LENGTH) return false
        val text = normalize(raw)
        if (!mathChars.matches(text) || names.findAll(text).any { it.value !in identifiers }) return false
        // 单独的一串数字通常是搜索词。
        return text.any { it in "+-*/%^π(" } || text == "e" || text.contains("pi") ||
            text.any(Char::isDigit) && 'e' in text
    }

    fun evaluate(raw: String): String? {
        if (raw.length !in 1..MAX_LENGTH) return null
        return try {
            val parser = Parser(normalize(raw))
            val value = parser.parse().stripTrailingZeros()
            // 仅压缩近似结果的尾数，避免把大数加上的几分钱舍掉。
            val rounded = if (parser.approximate && value.scale() > 0 && value.precision() - value.scale() < display.precision) {
                value.round(display).stripTrailingZeros()
            } else value
            if (rounded.scale() in -30..30) rounded.toPlainString() else rounded.toString()
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    private class Parser(private val input: String) {
        private var pos = 0
        var approximate = false
            private set

        private fun fromDouble(value: Double): BigDecimal {
            require(value.isFinite())
            approximate = true
            return BigDecimal.valueOf(value)
        }

        private fun divide(value: BigDecimal, divisor: BigDecimal): BigDecimal {
            val result = value.divide(divisor, precision)
            if (result.multiply(divisor).compareTo(value) != 0) approximate = true
            return result
        }

        fun parse(): BigDecimal {
            val value = expression()
            require(peek() == null)
            return value
        }

        private fun expression(): BigDecimal {
            var value = term()
            while (true) {
                value = when {
                    eat('+') -> value.add(term(), precision)
                    eat('-') -> value.subtract(term(), precision)
                    else -> return value
                }
            }
        }

        private fun term(): BigDecimal {
            var value = unary()
            while (true) {
                value = when {
                    eat('*') -> value.multiply(unary(), precision)
                    eat('/') -> divide(value, unary())
                    // 支持 2π、2(3+4) 和 (1+2)(3+4)，不合并空格隔开的数字。
                    peek() == '(' || peek() == 'π' || input.startsWith("pi", pos) ->
                        value.multiply(unary(), precision)
                    else -> return value
                }
            }
        }

        // 幂右结合，优先级高于一元负号，指数可以带符号。
        private fun unary(): BigDecimal = when {
            eat('-') -> unary().negate()
            eat('+') -> unary()
            else -> power()
        }

        private fun power(): BigDecimal {
            val base = primary().let { if (eat('%')) it.movePointLeft(2) else it }
            if (!eat('^')) return base
            val exponent = unary().stripTrailingZeros()
            require(exponent.abs() <= BigDecimal(1000))
            val result = if (exponent.scale() <= 0) {
                base.pow(exponent.intValueExact(), precision)
            } else {
                fromDouble(base.toDouble().pow(exponent.toDouble()))
            }
            // 防止多重幂产生巨大的十进制展开。
            require(result.scale() in -4096..4096)
            return result
        }

        private fun primary(): BigDecimal {
            if (eat('(')) return parenthesized()
            if (eat('π')) return fromDouble(Math.PI)
            if (peek()?.isLetter() != true) return number()
            val start = pos
            while (input.getOrNull(pos)?.isLetter() == true) pos++
            val name = input.substring(start, pos)
            if (name == "pi") return fromDouble(Math.PI)
            if (name == "e") return fromDouble(Math.E)
            require(eat('('))
            val argument = parenthesized()
            if (name == "abs") return argument.abs()
            val x = argument.toDouble()
            require(x.isFinite())
            val result = when (name) {
                "sqrt" -> Math.sqrt(x)
                "sin" -> Math.sin(x)
                "cos" -> Math.cos(x)
                "tan" -> {
                    require(abs(Math.cos(x)) > 1e-15)
                    Math.tan(x)
                }
                "log" -> Math.log10(x)
                "ln" -> Math.log(x)
                "exp" -> Math.exp(x)
                else -> throw IllegalArgumentException()
            }
            if (name in listOf("sin", "cos", "tan") && abs(x) >= 1.0 && abs(result) < 1e-15) {
                return BigDecimal.ZERO
            }
            return fromDouble(result)
        }

        private fun parenthesized(): BigDecimal {
            val value = expression()
            require(eat(')'))
            return value
        }

        private fun number(): BigDecimal {
            val start = pos
            while (input.getOrNull(pos)?.let { it.isDigit() || it == '.' } == true) pos++
            if (input.getOrNull(pos) == 'e') {
                pos++
                if (input.getOrNull(pos) == '+' || input.getOrNull(pos) == '-') pos++
                while (input.getOrNull(pos)?.isDigit() == true) pos++
            }
            val value = input.substring(start, pos).toBigDecimal()
            require(value.scale() in -1000..1000)
            return value
        }

        private fun peek(): Char? {
            while (input.getOrNull(pos)?.isWhitespace() == true) pos++
            return input.getOrNull(pos)
        }

        private fun eat(c: Char): Boolean {
            if (peek() != c) return false
            pos++
            return true
        }
    }
}
