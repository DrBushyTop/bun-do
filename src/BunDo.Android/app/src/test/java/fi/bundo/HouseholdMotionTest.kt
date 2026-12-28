package fi.bundo

import fi.bundo.ui.HouseholdMotion
import org.junit.Assert.*
import org.junit.Test

class HouseholdMotionTest {
    @Test fun systemReducedMotionOverridesPreference() {
        val motion = HouseholdMotion()
        motion.preferred = true; motion.systemEnabled = false
        assertFalse(motion.enabled)
        motion.systemEnabled = true
        assertTrue(motion.enabled)
        motion.preferred = false
        assertFalse(motion.enabled)
    }
}
