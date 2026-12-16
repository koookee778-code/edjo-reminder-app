package com.edjo.reminder

import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Guards Mido's decision: the drawn 2D robot is the character users see, and the 3D head stays
 * off. If someone flips the flag, this test fails on purpose so the change is deliberate.
 */
class EdjoLookTest {

    @Test
    fun theCharacterUsersSeeIsThe2dRobot() {
        assertFalse("the 3D head must stay off until Mido asks for it", EdjoLook.USE_3D_HEAD)
    }
}
