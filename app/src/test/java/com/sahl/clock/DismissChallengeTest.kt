package com.sahl.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DismissChallengeTest {
    @Test
    fun easyMathProducesValidPositiveProblems() {
        val rng = Random(42)
        repeat(40) {
            val prob = DismissChallenge.generateMath(AlarmItem.LEVEL_EASY, rng)
            assertTrue("Expected positive answer, got ${prob.prompt} = ${prob.answer}", prob.answer > 0)
            assertTrue(DismissChallenge.validateMath(prob, prob.answer.toString()))
            assertFalse(DismissChallenge.validateMath(prob, (prob.answer + 1).toString()))
        }
    }

    @Test
    fun mediumMathSupportsMultiplyAddSub() {
        val rng = Random(123)
        val ops = mutableSetOf<String>()
        repeat(60) {
            val prob = DismissChallenge.generateMath(AlarmItem.LEVEL_MEDIUM, rng)
            ops += prob.op
            assertTrue("Expected positive answer, got ${prob.prompt} = ${prob.answer}", prob.answer > 0)
            assertTrue(DismissChallenge.validateMath(prob, prob.answer.toString()))
        }
        assertTrue("Expected ×, +, − ops in medium mode, got $ops", ops.containsAll(listOf("×", "+", "−")))
    }

    @Test
    fun validateMathAcceptsArabicIndicDigits() {
        val prob = DismissChallenge.MathProblem(12, 7, "+", 19, "12 + 7")
        assertTrue(DismissChallenge.validateMath(prob, "١٩"))
        assertTrue(DismissChallenge.validateMath(prob, " 19 "))
        assertFalse(DismissChallenge.validateMath(prob, "١٨"))
        assertFalse(DismissChallenge.validateMath(prob, "abc"))
        assertEquals("١٢ + ٧ = ؟".replace('؟', '?'), DismissChallenge.formatPrompt(prob, arabicNumerals = true))
    }

    @Test
    fun shakeTargetClampsAndAccelerationDetectsShake() {
        assertEquals(5, DismissChallenge.clampShakeTarget(1))
        assertEquals(15, DismissChallenge.clampShakeTarget(30))
        assertEquals(10, DismissChallenge.clampShakeTarget(10))
        assertFalse(DismissChallenge.isShakeAcceleration(0f, 0f, 9.8f))
        assertTrue(DismissChallenge.isShakeAcceleration(12f, 8f, 6f))
    }

    @Test
    fun memoryPatternGeneratesDistinctTilesAndValidatesSteps() {
        val rng = Random(7)
        val easy = DismissChallenge.generateMemoryPattern(AlarmItem.LEVEL_EASY, rng)
        assertEquals(4, easy.sequence.size)
        assertEquals(4, easy.sequence.toSet().size)
        assertTrue(easy.sequence.all { it in 0..8 })

        val med = DismissChallenge.generateMemoryPattern(AlarmItem.LEVEL_MEDIUM, rng)
        assertEquals(5, med.sequence.size)
        assertEquals(5, med.sequence.toSet().size)
        assertTrue(med.sequence.all { it in 0..8 })

        easy.sequence.forEachIndexed { idx, tile ->
            assertTrue(DismissChallenge.validateMemoryStep(easy, idx, tile))
            assertFalse(DismissChallenge.validateMemoryStep(easy, idx, (tile + 1) % 9))
        }
        assertFalse(DismissChallenge.validateMemoryStep(easy, 99, 0))
    }

    @Test
    fun clampChallengeCountRestrictsToOneThroughThree() {
        assertEquals(1, DismissChallenge.clampChallengeCount(0))
        assertEquals(1, DismissChallenge.clampChallengeCount(-2))
        assertEquals(2, DismissChallenge.clampChallengeCount(2))
        assertEquals(3, DismissChallenge.clampChallengeCount(3))
        assertEquals(3, DismissChallenge.clampChallengeCount(9))
    }
}
