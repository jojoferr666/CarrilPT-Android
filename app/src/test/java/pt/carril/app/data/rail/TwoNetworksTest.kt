package pt.carril.app.data.rail

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Aveiro tem via larga e via métrica (Vouga), sem ligação: o percurso para Águeda não pode ficar em linha reta. */
class TwoNetworksTest {
    private val broad = RailNetwork.Way(longArrayOf(1, 2, 3), floatArrayOf(40.0000f, 40.0500f, 40.1000f), floatArrayOf(-8.0000f, -8.0000f, -8.0000f))
    private val narrow = RailNetwork.Way(longArrayOf(10, 11, 12), floatArrayOf(40.0006f, 40.0003f, 40.0000f), floatArrayOf(-8.0010f, -8.0500f, -8.1000f))
    private val g = RailGraph.build(listOf(broad, narrow))
    private val aveiro = LatLon(40.0, -8.0)
    private val agueda = LatLon(40.0, -8.1)

    @Test fun endpointsOnTheSameNetwork() {
        val (a, b) = g.endpoints(aveiro, agueda)!!
        assertNotNull(g.path(a, b))
    }

    @Test fun routeFollowsTheNarrowGauge() {
        val p = TrainRouter.route(g, listOf(TrainRouter.Stop("a", aveiro), TrainRouter.Stop("b", agueda)), emptyList())
        assertTrue(p.routedSegments == 1 && p.unrouted.isEmpty())
    }
}
