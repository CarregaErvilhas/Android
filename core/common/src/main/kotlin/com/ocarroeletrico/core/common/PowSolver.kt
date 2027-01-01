package com.ocarroeletrico.core.common

import java.security.MessageDigest

/**
 * Micro proof of work for the anonymous session of `ohmigo` (`/api/v1/session/challenge`).
 * The server asks for SHA-256(`challenge:nonce`) with [difficulty] leading zero bits
 * (~16 bits in production: about 20 ms once a day on a phone). It keeps bots out without
 * blocking whole mobile-carrier IPs.
 */
object PowSolver {
    const val MAX_DIFFICULTY = 24
    const val MAX_CHALLENGE_LENGTH = 512

    /** Leading zero bits of a SHA-256 digest, as `leadingZeroBits` in ohmigo's `api.js`. */
    fun leadingZeroBits(digest: ByteArray): Int {
        var bits = 0
        for (byte in digest) {
            val b = byte.toInt() and 0xff
            if (b == 0) {
                bits += 8
                continue
            }
            bits += Integer.numberOfLeadingZeros(b) - 24
            break
        }
        return bits
    }

    fun digest(challenge: String, nonce: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest("$challenge:$nonce".toByteArray(Charsets.UTF_8))

    fun verify(challenge: String, nonce: String, difficulty: Int): Boolean =
        difficulty <= 0 || leadingZeroBits(digest(challenge, nonce)) >= difficulty

    /** Finds the first decimal nonce, from "0", that satisfies [difficulty]. */
    fun solve(challenge: String, difficulty: Int, maxIterations: Long = 50_000_000L): String {
        require(challenge.length in 1..MAX_CHALLENGE_LENGTH) { "challenge length out of range" }
        require(difficulty in 0..MAX_DIFFICULTY) { "difficulty must be 0..$MAX_DIFFICULTY" }
        if (difficulty == 0) return "0"
        val md = MessageDigest.getInstance("SHA-256")
        val prefix = "$challenge:".toByteArray(Charsets.UTF_8)
        var i = 0L
        while (i < maxIterations) {
            val nonce = i.toString()
            md.reset()
            md.update(prefix)
            md.update(nonce.toByteArray(Charsets.UTF_8))
            if (leadingZeroBits(md.digest()) >= difficulty) return nonce
            i++
        }
        throw IllegalStateException("no nonce found in $maxIterations tries for difficulty $difficulty")
    }
}
