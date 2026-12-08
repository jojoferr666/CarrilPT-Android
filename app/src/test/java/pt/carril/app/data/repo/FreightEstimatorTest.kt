package pt.carril.app.data.repo

import org.junit.Assert.assertEquals
import org.junit.Test
import pt.carril.app.data.rail.LatLon

class FreightEstimatorTest {
    private val line = listOf(LatLon(40.0, -8.0), LatLon(40.1, -8.0), LatLon(40.2, -8.0))

    @Test fun pointAlongTheLine() {
        assertEquals(40.0, FreightEstimator.pointAt(line, 0.0).lat, 1e-6)
        assertEquals(40.1, FreightEstimator.pointAt(line, 0.5).lat, 1e-3)
        assertEquals(40.2, FreightEstimator.pointAt(line, 1.0).lat, 1e-6)
    }
}
