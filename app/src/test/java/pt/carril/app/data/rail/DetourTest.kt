package pt.carril.app.data.rail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetourTest {
    private val entroncamento = LatLon(39.46, -8.47)
    private val nearLisbon = LatLon(38.72, -9.14)
    private val vilarFormoso = LatLon(40.61, -6.83)

    @Test fun nameMatchedDetourIsDropped() {
        // 95205: um ponto encontrado pelo nome perto de Lisboa obrigava a ir a Lisboa e voltar.
        val out = TrainRouter.dropDetours(listOf(
            TrainRouter.Stop("a", entroncamento),
            TrainRouter.Stop("x", nearLisbon, approx = true),
            TrainRouter.Stop("b", vilarFormoso),
        ))
        assertNull(out[1].point)
    }

    @Test fun stationFoundByCodeIsKept() {
        val out = TrainRouter.dropDetours(listOf(
            TrainRouter.Stop("a", entroncamento),
            TrainRouter.Stop("x", nearLisbon),
            TrainRouter.Stop("b", vilarFormoso),
        ))
        assertEquals(nearLisbon, out[1].point)
    }
}
