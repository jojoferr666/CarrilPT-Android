package pt.carril.app.data.rail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Corre com: ./gradlew :app:testDebugUnitTest */
class JourneyPlannerTest {
    private val today = LocalDate.of(2026, 12, 2)
    private val tomorrow = today.plusDays(1)
    private fun s(c: String, a: Int?, d: Int?) = PlanStop(c, c, a, d, null)
    private fun hm(e: Long) = epochToLocal(e).let { "%02d:%02d".format(it.hour, it.minute) }

    private val planner = JourneyPlanner(listOf(
        PlanDay(today, listOf(
            PlanTrip("x", 1, "R", null, listOf(s("A", null, 23 * 3600 + 20 * 60), s("B", 23 * 3600 + 50 * 60, null))),
            PlanTrip("y", 2, "IC", null, listOf(s("A", null, 23 * 3600 + 30 * 60), s("C", 24 * 3600 + 40 * 60, null))),
        )),
        PlanDay(tomorrow, listOf(PlanTrip("z", 3, "R", null, listOf(s("B", null, 10 * 60), s("D", 50 * 60, null))))),
    ))
    private val window = serviceBase(today) + 20 * 3600 to serviceBase(tomorrow) + 3 * 3600

    @Test fun transferToTomorrowsTrain() {
        val j = planner.search("A", "D", window.first, window.second).single()
        assertEquals(tomorrow, j.legs[1].serviceDate)
        assertEquals(20 * 60L, j.legs[1].dep - j.legs[0].arr)
    }

    @Test fun trainArrivingAfterMidnight() {
        val j = planner.search("A", "C", window.first, window.second).single()
        assertEquals(tomorrow, epochToLocal(j.arr).toLocalDate())
        assertEquals("00:40", hm(j.arr))
    }

    @Test fun categoryFilterAppliesToEveryLeg() {
        assertTrue(planner.search("A", "C", window.first, window.second, PlanOptions(categories = setOf("R"))).isEmpty())
    }

    @Test fun minimumTransfer() {
        // 20 min de espera: com mínimo de 25 min já não dá
        assertTrue(planner.search("A", "D", window.first, window.second, PlanOptions(minTransferSec = 25 * 60)).isEmpty())
    }

    @Test fun clockChangeNights() {
        for (d in listOf(LocalDate.of(2026, 3, 29), LocalDate.of(2026, 10, 25))) {
            val p = JourneyPlanner(listOf(PlanDay(d, listOf(PlanTrip("w", 9, "R", null, listOf(s("A", null, 8 * 3600), s("B", 9 * 3600, null)))))))
            val j = p.search("A", "B", serviceBase(d), serviceBase(d) + 86_400).single()
            assertEquals("08:00", hm(j.dep))
            assertEquals(3600L, j.durationSec)
        }
    }

    // Porto: o direto sai de São Bento 5 min antes e fica 10 min parado em Campanhã.
    private val porto = JourneyPlanner(listOf(PlanDay(today, listOf(
        PlanTrip("d", 10, "IC", null, listOf(s("SB", null, 36000), s("CA", 36300, 36900), s("AV", 40200, null))),
        PlanTrip("u", 20, "U", null, listOf(s("SB", null, 36300), s("CA", 36600, null))),
        PlanTrip("d2", 30, "IC", null, listOf(s("SB", null, 37200), s("CA", 37500, 37560), s("AV", 40800, null))),
    ))))

    @Test fun transferToTrainThatAlreadyLeftOrigin() {
        val from = serviceBase(today) + 36180 // 10:03, depois do direto partir de São Bento
        val js = porto.search("SB", "AV", from, from + 3600)
        val viaU = js.single { it.legs.size == 2 && it.legs[0].train == 20 && it.legs[1].train == 10 }
        assertEquals("10:05", hm(viaU.dep))
        assertEquals("11:10", hm(viaU.arr))
        // o U + d2 (que sai de São Bento depois do U) continua de fora: bastava esperar pelo d2
        assertTrue(js.none { it.legs.size == 2 && it.legs[1].train == 30 })
    }

    @Test fun transferRisk() {
        assertEquals(TransferStatus.AT_RISK, transferStatus(0, 9 * 60, 12 * 60, null, 300).first)
        assertEquals(TransferStatus.TIGHT, transferStatus(0, null, 7 * 60, null, 300).first)
        assertEquals(TransferStatus.OK, transferStatus(0, 240, 57 * 60, null, 300).first)
    }

    @Test fun internationalFromIp() {
        val t = ipPlanTrip(421, listOf(
            Triple("94-2006", "PORTO CAMPANHA", "23:30"),
            Triple("94-9999", "Sem hora", null),
            Triple("94-7005", "VALENCA", "00:50"),
        ), mapOf("94-2006" to "Porto Campanhã"))!!
        assertEquals("IN", t.category)
        assertEquals("Porto Campanhã", t.stops.first().name)
        assertEquals(2, t.stops.size)
        assertEquals(86_400 + 50 * 60, t.stops.last().arr)
        // Entra no planeador como outro comboio qualquer
        val p = JourneyPlanner(listOf(PlanDay(today, listOf(t))))
        val j = p.search("94-2006", "94-7005", serviceBase(today), serviceBase(today) + 2 * 86_400).single()
        assertEquals("00:50", hm(j.arr))
        assertTrue(ipPlanTrip(1, listOf(Triple("94-2006", "X", "10:00")), emptyMap()) == null)
    }
}
