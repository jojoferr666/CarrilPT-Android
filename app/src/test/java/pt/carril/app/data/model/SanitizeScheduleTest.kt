package pt.carril.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SanitizeScheduleTest {
    private fun stops(vararg t: String?) = t.mapIndexed { i, x -> TrainStop(null, "S$i", x, false, null) }

    @Test fun midnightPlaceholderAtOrigin() {
        // 96208: a IP manda 00:00 na origem e 18:36 no cabeçalho.
        val (s, dep, _) = sanitizeSchedule(stops("00:00", null, "20:14"), "18:36", "20:14")
        assertEquals("18:36", s[0].scheduled)
        assertEquals("18:36", dep)
    }

    @Test fun realNightTrainKeepsMidnight() {
        val (s, _, _) = sanitizeSchedule(stops("23:50", "00:00", "00:20"), "23:50", "00:20")
        assertEquals(listOf("23:50", "00:00", "00:20"), s.map { it.scheduled })
    }

    @Test fun timeGoingBackwardsIsDropped() {
        val (s, _, _) = sanitizeSchedule(stops("10:00", "10:30", "09:15", "11:00"), "10:00", "11:00")
        assertEquals(listOf("10:00", "10:30", null, "11:00"), s.map { it.scheduled })
    }
}
