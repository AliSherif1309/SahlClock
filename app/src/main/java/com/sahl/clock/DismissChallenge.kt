package com.sahl.clock

import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure-JVM helpers for Smart Dismiss Challenges:
 * - Easy/Medium math problems with Eastern Arabic-Indic digit normalization on validation
 * - Shake detection acceleration helper and target clamping (5..15)
 */
object DismissChallenge {
    const val SHAKE_MIN = 5
    const val SHAKE_MAX = 15
    const val SHAKE_THRESHOLD_DEFAULT = 13.5f
    const val FLIP_FACE_DOWN_Z = -8.0f
    const val FLIP_UPRIGHT_Z = 2.0f

    data class MathProblem(
        val a: Int,
        val b: Int,
        val op: String,
        val answer: Int,
        val prompt: String,
    )

    data class MemoryPattern(
        val gridSize: Int = 9,
        val sequence: List<Int>,
    )

    fun clampShakeTarget(target: Int): Int = target.coerceIn(SHAKE_MIN, SHAKE_MAX)

    fun clampChallengeCount(count: Int): Int = count.coerceIn(1, 3)

    /** Generates a distinct sequence of tile indices in 0..8 (4 tiles for Easy, 5 for Medium). */
    fun generateMemoryPattern(level: String, random: Random = Random.Default): MemoryPattern {
        val count = if (level == AlarmItem.LEVEL_MEDIUM) 5 else 4
        val pool = (0 until 9).toMutableList()
        val seq = buildList {
            repeat(count) {
                val idx = random.nextInt(pool.size)
                add(pool.removeAt(idx))
            }
        }
        return MemoryPattern(gridSize = 9, sequence = seq)
    }

    fun validateMemoryStep(pattern: MemoryPattern, stepIndex: Int, tileIndex: Int): Boolean =
        pattern.sequence.getOrNull(stepIndex) == tileIndex

    fun generateMath(level: String, random: Random = Random.Default): MathProblem {
        return if (level == AlarmItem.LEVEL_MEDIUM) {
            when (random.nextInt(3)) {
                0 -> {
                    val a = random.nextInt(3, 13)
                    val b = random.nextInt(2, 10)
                    MathProblem(a, b, "×", a * b, "$a × $b")
                }
                1 -> {
                    val a = random.nextInt(24, 76)
                    val b = random.nextInt(13, 45)
                    MathProblem(a, b, "+", a + b, "$a + $b")
                }
                else -> {
                    val a = random.nextInt(45, 99)
                    val b = random.nextInt(12, 39)
                    MathProblem(a, b, "−", a - b, "$a − $b")
                }
            }
        } else {
            if (random.nextBoolean()) {
                val a = random.nextInt(5, 25)
                val b = random.nextInt(3, 19)
                MathProblem(a, b, "+", a + b, "$a + $b")
            } else {
                val b = random.nextInt(2, 16)
                val a = b + random.nextInt(3, 22)
                MathProblem(a, b, "−", a - b, "$a − $b")
            }
        }
    }

    /** Normalizes Eastern Arabic-Indic digits (٠..٩) and Persian digits (۰..۹) to ASCII digits. */
    fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '٠'..'٩' -> sb.append(('0'.code + (ch - '٠')).toChar())
                in '۰'..'۹' -> sb.append(('0'.code + (ch - '۰')).toChar())
                '−' -> sb.append('-')
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    fun validateMath(problem: MathProblem, userInput: String): Boolean {
        val parsed = normalizeDigits(userInput).toIntOrNull() ?: return false
        return parsed == problem.answer
    }

    fun formatPrompt(problem: MathProblem, arabicNumerals: Boolean): String =
        NumeralFormatter.formatDigits("${problem.prompt} = ?", arabicNumerals)

    /** Returns true when acceleration magnitude exceeds [threshold] m/s^2 (Earth gravity ~9.81). */
    fun isShakeAcceleration(x: Float, y: Float, z: Float, threshold: Float = SHAKE_THRESHOLD_DEFAULT): Boolean {
        val mag = sqrt(x * x + y * y + z * z)
        return mag >= threshold
    }
}
