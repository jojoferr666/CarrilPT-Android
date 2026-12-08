package pt.carril.app.data.rail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripMathTest {
    private val base = 1_000_000L
    private val stops = listOf(
        TripStop("94-1", "A", null, base, 40.0, -8.0),
        TripStop("94-2", "B", base + 600, base + 660, 40.05, -8.0),
        TripStop("94-3", "C", base + 1200, base + 1260, 40.10, -8.0),
        TripStop("94-4", "D", base + 1800, null, 40.15, -8.0),
    )

    @Test fun beforeDeparture() {
        val p = TripMath.estimate(stops, 0, base - 100)
        assertEquals(-1, p.passedIndex)
        assertEquals(0, p.nextIndex)
        assertEquals(1900L, p.secondsToEnd)
    }

    @Test fun byScheduleWithDelay() {
        // 5 min de atraso: às base+700 ainda não chegou a B (prevista base+900)
        val p = TripMath.estimate(stops, 300, base + 700)
        assertEquals(0, p.passedIndex)
        assertEquals(1, p.nextIndex)
        assertEquals(base + 2100 - (base + 700), p.secondsToEnd)
    }

    @Test fun atStation() {
        val p = TripMath.estimate(stops, 0, base + 630)
        assertEquals(1, p.atIndex)
        assertEquals(2, p.nextIndex)
    }

    @Test fun freshLiveWinsOverSchedule() {
        // O horário diria que já passou C, mas o tempo real diz que a última foi A (comboio parado).
        val p = TripMath.estimate(stops, 0, base + 1300, liveIndex = 0, liveFresh = true)
        assertEquals(0, p.passedIndex)
        assertEquals(1, p.nextIndex)
    }

    @Test fun offlineUsesFurthest() {
        // Sem rede: o último visto foi A, mas o GPS diz que já passaste B.
        val p = TripMath.estimate(stops, 0, base + 100, liveIndex = 0, liveFresh = false, gpsIndex = 1)
        assertEquals(1, p.passedIndex)
    }

    @Test fun arrived() {
        val p = TripMath.estimate(stops, 0, base + 1900)
        assertEquals(3, p.passedIndex)
        assertNull(p.nextIndex)
        assertEquals(0L, p.secondsToEnd)
    }

    @Test fun codesAndDistance() {
        assertEquals(2, TripMath.indexOf(stops, "94_03"))
        val km = TripMath.distanceKm(stops)!!
        assertTrue(km in 18.0..20.0) // 3 × ~5,56 km × 1,12
        assertEquals(1, TripMath.nearestStop(stops, 40.051, -8.0))
        assertNull(TripMath.nearestStop(stops, 40.075, -8.0))
    }

    @Test fun notDepartedBeforeTime() {
        // À espera do comboio seguinte na estação do transbordo: o GPS está na 1.ª paragem.
        assertTrue(!TripMath.departed(stops, 0, base - 60, gpsIndex = 0, movedAway = false))
    }

    @Test fun notDepartedWithoutGpsMovement() {
        assertTrue(!TripMath.departed(stops, 0, base + 120, gpsIndex = 0, movedAway = false))
        assertTrue(TripMath.departed(stops, 0, base + 120, gpsIndex = 0, movedAway = true))
        assertTrue(TripMath.departed(stops, 0, base + 700, gpsIndex = 1, movedAway = false))
    }

    @Test fun departedByTimeWithoutGps() {
        assertTrue(!TripMath.departed(stops, 300, base + 120, gpsIndex = null, movedAway = null))
        assertTrue(TripMath.departed(stops, 300, base + 400, gpsIndex = null, movedAway = null))
    }
}
