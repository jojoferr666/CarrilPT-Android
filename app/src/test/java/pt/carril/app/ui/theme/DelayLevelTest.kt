package pt.carril.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regra única de atraso (igual a carril_delay_level no Supabase). */
class DelayLevelTest {
    @Test fun thresholds() {
        assertNull(delayLevel(null))
        assertEquals(DelayLevel.ON_TIME, delayLevel(-120))
        assertEquals(DelayLevel.ON_TIME, delayLevel(359)) // 5 min 59 s ainda é "a horas"
        assertEquals(DelayLevel.MODERATE, delayLevel(360))
        assertEquals(DelayLevel.MODERATE, delayLevel(15 * 60 + 59))
        assertEquals(DelayLevel.HIGH, delayLevel(16 * 60))
        assertEquals(DelayLevel.HIGH, delayLevel(30 * 60 + 59))
        assertEquals(DelayLevel.SEVERE, delayLevel(31 * 60))
        assertFalse(isDelayed(300))
        assertTrue(isDelayed(400))
        assertFalse(isDelayed(null))
    }
}
