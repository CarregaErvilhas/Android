package com.ocarroeletrico.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class PowSolverTest {
    @Test
    fun leadingZeroBitsCountsLikeOhmigo() {
        assertEquals(16, PowSolver.leadingZeroBits(byteArrayOf(0x00, 0x00, 0x80.toByte())))
        assertEquals(12, PowSolver.leadingZeroBits(byteArrayOf(0x00, 0x0f, 0xff.toByte())))
        assertEquals(0, PowSolver.leadingZeroBits(byteArrayOf(0x80.toByte())))
        assertEquals(7, PowSolver.leadingZeroBits(byteArrayOf(0x01)))
        assertEquals(256, PowSolver.leadingZeroBits(ByteArray(32)))
    }

    @Test
    fun solvedNonceHasTheRequiredLeadingZeroBits() {
        val challenge = "abc123.1760000000000.12.signature"
        val nonce = PowSolver.solve(challenge, 12)
        assertTrue(PowSolver.verify(challenge, nonce, 12))
        val digest = MessageDigest.getInstance("SHA-256").digest("$challenge:$nonce".toByteArray())
        assertTrue(PowSolver.leadingZeroBits(digest) >= 12)
    }

    @Test
    fun verifyRejectsAWrongNonceAndZeroDifficultyAlwaysPasses() {
        val challenge = "challenge-value"
        val good = PowSolver.solve(challenge, 8)
        assertTrue(PowSolver.verify(challenge, good, 8))
        assertFalse(PowSolver.verify(challenge, good, 20))
        val wrong = (0..1000).map { "wrong-$it" }.first { !PowSolver.verify(challenge, it, 8) }
        assertFalse(PowSolver.verify(challenge, wrong, 8))
        assertEquals("0", PowSolver.solve(challenge, 0))
        assertTrue(PowSolver.verify(challenge, "anything", 0))
    }
}
