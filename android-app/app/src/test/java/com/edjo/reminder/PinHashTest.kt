package com.edjo.reminder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHashTest {
    @Test
    fun acceptsFourToEightDigitsOnly() {
        assertTrue(PinHash.isValidFormat("1234"))
        assertTrue(PinHash.isValidFormat("12345678"))
        assertFalse(PinHash.isValidFormat("123"))
        assertFalse(PinHash.isValidFormat("123456789"))
        assertFalse(PinHash.isValidFormat("12a4"))
        assertFalse(PinHash.isValidFormat(""))
    }

    @Test
    fun hashIsStableForSameSaltAndDifferentAcrossSalts() {
        val salt = PinHash.newSalt()
        val a = PinHash.hash("4321", salt)
        val b = PinHash.hash("4321", salt)
        assertTrue(a.isNotEmpty())
        assertTrue(a == b)
        assertNotEquals(a, PinHash.hash("4321", PinHash.newSalt()))
        assertNotEquals(a, PinHash.hash("1234", salt))
    }

    @Test
    fun hashNeverEqualsThePin() {
        val salt = PinHash.newSalt()
        val h = PinHash.hash("4321", salt)
        assertFalse(h.contains("4321"))
    }

    @Test
    fun verifyAcceptsOnlyTheRightPin() {
        val salt = PinHash.newSalt()
        val h = PinHash.hash("4321", salt)
        assertTrue(PinHash.verify("4321", salt, h))
        assertFalse(PinHash.verify("1111", salt, h))
        assertFalse(PinHash.verify("", salt, h))
    }

    @Test
    fun emptySaltOrHashNeverVerifies() {
        assertFalse(PinHash.verify("4321", "", PinHash.hash("4321", "aabb")))
        assertFalse(PinHash.verify("4321", "aabb", ""))
        assertTrue(PinHash.hash("4321", "").isEmpty())
    }
}
