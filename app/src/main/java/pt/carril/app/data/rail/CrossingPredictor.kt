package pt.carril.app.data.rail

import pt.carril.app.data.model.CandidateStop
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.gtfsClock
import pt.carril.app.data.repo.Crossing
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Previsão de cruzamentos (sentido oposto) e ultrapassagens (mesmo sentido).
 *
 * Para cada outro comboio que partilha estações com este, constrói o "gráfico espaço-tempo"
 * dos dois (horário + atraso atual, interpolado pela distância ao longo da via) e procura onde
 * as linhas se cruzam. Em via única o encontro tem de ser numa estação com via de cruzamento
 * (não num apeadeiro): escolhe-se a estação onde os dois chegam mais perto da mesma hora — o
 * primeiro a chegar espera pelo outro. Em via dupla/quádrupla não há espera.
 *
 * É uma estimativa: a decisão real é do centro de comando da IP.
 */
object CrossingPredictor {

    /** Paragem deste comboio. Horas em segundos desde a meia-noite do dia de serviço. */
    data class MyStop(val code: String?, val name: String, val arr: Int?, val dep: Int?)

    private class Loc(
        val name: String,
        /** Distância (m) desde a origem. */
        val x: Double,
        /** Índice da paragem a que o local pertence (ou a anterior, se for entre paragens). */
        val stopIndex: Int,
        val isStop: Boolean,
        val canCross: Boolean,
        val point: LatLon?,
    )

    fun predict(
        stops: List<MyStop>,
        path: TrainPath?,
        graph: RailGraph?,
        others: List<CandidateStop>,
        myDelay: (stopIndex: Int) -> Int,
        otherDelay: (train: Int) -> Int,
        predicted: Boolean,
        fromIndex: Int = 0,
    ): List<Crossing> {
        val n = stops.size
        if (n < 2) return emptyList()
        val tArr = DoubleArray(n)
        val tDep = DoubleArray(n)
        for (i in 0 until n) {
            val a = stops[i].arr ?: stops[i].dep ?: return emptyList()
            val d = stops[i].dep ?: a
            tArr[i] = (a + myDelay(i)).toDouble()
            tDep[i] = (d + myDelay(i)).toDouble()
        }
        // Distância acumulada de cada paragem (pelo percurso; sem ele, 1 km por troço).
        val cum = DoubleArray(n)
        for (i in 1 until n) cum[i] = cum[i - 1] + (path?.segments?.getOrNull(i - 1)?.let(::length)?.takeIf { it > 0 } ?: 1000.0)

        // Locais possíveis: paragens + estações sem paragem (com a distância dentro do troço).
        val locs = ArrayList<Loc>()
        for (i in 0 until n) {
            locs.add(Loc(stops[i].name, cum[i], i, true, true, path?.segments?.getOrNull(i)?.firstOrNull() ?: path?.segments?.getOrNull(i - 1)?.lastOrNull()))
            if (i < n - 1) {
                val seg = path?.segments?.getOrNull(i)
                path?.passing?.get(i).orEmpty().forEach { ps ->
                    val partial = if (seg != null && ps.index > 0) length(seg.subList(0, ps.index + 1)) else 0.0
                    locs.add(Loc(ps.name, cum[i] + partial, i, false, ps.canCross, ps.point))
                }
            }
        }
        locs.sortBy { it.x }

        /** Hora deste comboio no local (meio da paragem nas estações onde para). */
        fun myTime(l: Loc): Double {
            if (l.isStop) return (tArr[l.stopIndex] + tDep[l.stopIndex]) / 2
            val i = l.stopIndex
            val span = cum[i + 1] - cum[i]
            val f = if (span <= 0) 0.0 else ((l.x - cum[i]) / span).coerceIn(0.0, 1.0)
            return tDep[i] + (tArr[i + 1] - tDep[i]) * f
        }

        val out = ArrayList<Crossing>()
        others.groupBy { it.train }.forEach { (train, rows) ->
            val delay = otherDelay(train)
            val shared = rows.sortedBy { it.seq }.mapNotNull { r ->
                val idx = stops.indexOfFirst { StationIds.same(it.code, r.code) }
                val a = r.arrSeconds ?: r.depSeconds ?: return@mapNotNull null
                val d = r.depSeconds ?: a
                if (idx < 0) null else Triple(idx, (a + delay).toDouble(), (d + delay).toDouble())
            }.distinctBy { it.first }
            if (shared.size < 2) return@forEach
            val opposite = shared.first().first > shared.last().first
            val first = rows.first()

            fun emit(l: Loc, otherAt: Double, wait: Int?) {
                if (l.stopIndex < fromIndex) return
                val tracks = l.point?.let { graph?.tracksAt(it) } ?: 0
                out.add(
                    Crossing(
                        stopIndex = l.stopIndex,
                        stationName = l.name,
                        otherTrain = train,
                        otherTime = gtfsClock(otherAt.roundToInt()) ?: "",
                        otherOrigin = "",
                        otherDestination = first.headsign.orEmpty(),
                        opposite = opposite,
                        category = first.category,
                        minutesApart = ((otherAt - myTime(l)) / 60).roundToInt(),
                        predicted = predicted,
                        tracks = tracks,
                        atPassing = !l.isStop,
                        waitMinutes = wait?.takeIf { it > 0 && tracks < 2 },
                    )
                )
            }

            // 1) Os dois na mesma estação ao mesmo tempo (cruzamento numa paragem de ambos).
            var found = false
            for ((idx, oa, od) in shared) {
                val overlap = minOf(tDep[idx], od) - maxOf(tArr[idx], oa)
                val atStation = if (opposite) overlap >= 0 else (tArr[idx] - oa) * (tDep[idx] - od) < 0
                if (atStation) {
                    val l = locs.first { it.isStop && it.stopIndex == idx }
                    emit(l, (oa + od) / 2, null)
                    found = true
                    break
                }
            }
            if (found) return@forEach

            // 2) Entre duas estações partilhadas.
            for (k in 0 until shared.size - 1) {
                val (ia, _, odA) = shared[k]
                val (ib, oaB, _) = shared[k + 1]
                val lo = minOf(ia, ib)
                val hi = maxOf(ia, ib)
                if (hi - lo < 1) continue
                // Hora do outro comboio num ponto x entre lo e hi (interpolação linear).
                fun otherAt(x: Double): Double {
                    val xa = cum[ia]
                    val xb = cum[ib]
                    val f = if (xb == xa) 0.0 else ((x - xa) / (xb - xa)).coerceIn(0.0, 1.0)
                    return odA + (oaB - odA) * f
                }
                val fLo = tDep[lo] - otherAt(cum[lo])
                val fHi = tArr[hi] - otherAt(cum[hi])
                if (fLo * fHi > 0) continue // não se encontram neste troço
                val between = locs.filter { it.x >= cum[lo] && it.x <= cum[hi] }
                val crossable = between.filter { it.canCross }.ifEmpty { between }
                val best = crossable.minByOrNull { abs(myTime(it) - otherAt(it.x)) } ?: continue
                val o = otherAt(best.x)
                emit(best, o, (abs(o - myTime(best)) / 60).roundToInt())
                break
            }
        }
        return out.sortedWith(compareBy({ it.stopIndex }, { it.otherTime }))
    }

    private fun length(pts: List<LatLon>): Double {
        var d = 0.0
        for (i in 1 until pts.size) d += RailGraph.distance(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon)
        return d
    }

    /**
     * Junta a previsão com atrasos à do horário: quando o atraso muda o local do cruzamento,
     * guarda a estação prevista pelo horário em [Crossing.plannedStation].
     */
    fun compare(planned: List<Crossing>, predicted: List<Crossing>): List<Crossing> {
        val byTrain = planned.associateBy { it.otherTrain }
        return predicted.map { p ->
            val pl = byTrain[p.otherTrain]
            if (pl != null && pl.stationName != p.stationName) p.copy(plannedStation = pl.stationName) else p
        }
    }
}
