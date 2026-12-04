package com.edjo.reminder

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Pure-JVM PIN hashing so the logic is unit-testable without a device.
 * PBKDF2-HMAC-SHA256 with a random per-install salt. The PIN itself is never stored.
 */
object PinHash {
    private const val ITERATIONS = 20_000
    private const val KEY_BITS = 256

    fun newSalt(): String {
        val b = ByteArray(16)
        SecureRandom().nextBytes(b)
        return b.toHex()
    }

    fun hash(pin: String, saltHex: String): String {
        if (saltHex.isBlank()) return ""
        val spec = PBEKeySpec(pin.toCharArray(), saltHex.toByteArray(Charsets.UTF_8), ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded.toHex()
    }

    fun verify(pin: String, saltHex: String, expectedHex: String): Boolean {
        if (saltHex.isBlank() || expectedHex.isBlank()) return false
        val got = hash(pin, saltHex)
        if (got.isEmpty()) return false
        return MessageDigest.isEqual(got.toByteArray(Charsets.UTF_8), expectedHex.toByteArray(Charsets.UTF_8))
    }

    /** 4 to 8 digits, numbers only. */
    fun isValidFormat(pin: String): Boolean = pin.length in 4..8 && pin.all { it.isDigit() }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
