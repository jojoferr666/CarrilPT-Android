package pt.carril.app.data.repo

import pt.carril.app.data.local.SavedJourney
import pt.carril.app.data.local.SavedLeg
import pt.carril.app.data.local.SavedStop
import pt.carril.app.data.local.Settings
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.rail.Journey
import pt.carril.app.data.rail.JourneyPlanner
import pt.carril.app.data.rail.Leg
import pt.carril.app.data.rail.LegStop
import pt.carril.app.data.rail.PlanOptions
import pt.carril.app.data.rail.TransferStatus
import pt.carril.app.data.rail.epochToLocal
import pt.carril.app.data.rail.serviceBase
import pt.carril.app.data.rail.transferStatus
import pt.carril.app.util.TimeUtils
import java.time.LocalDate

/* Ligação entre o planeador (puro) e o resto da app: guardar, tempo real, alternativas. */

fun Journey.toSaved() = SavedJourney(
    key = key,
    legs = legs.map { l ->
        SavedLeg(l.train, l.category, l.headsign, l.serviceDate.toString(), l.stops.map { SavedStop(it.code, it.name, it.platform, it.arr, it.dep) })
    },
)

fun SavedJourney.toJourney() = Journey(
    legs.map { l ->
        Leg(l.train, l.category, l.headsign, LocalDate.parse(l.serviceDate), l.stops.map { LegStop(it.code, it.name, it.platform, it.arr, it.dep) })
    },
)

/** Viagens abertas nesta sessão, para o ecrã de detalhe as encontrar pela chave. */
object JourneyCache {
    private val map = LinkedHashMap<String, Journey>()
    @Synchronized fun put(j: Journey) { map[j.key] = j; if (map.size > 300) map.remove(map.keys.first()) }
    @Synchronized operator fun get(key: String): Journey? = map[key]
}

fun Settings.planOptions(categories: Set<String> = emptySet(), cancelled: Set<Pair<Int, LocalDate>> = emptySet()) =
    PlanOptions(minTransferSec = minTransferMin * 60, maxWaitSec = maxWaitMin * 60, categories = categories, cancelled = cancelled)

/** Estado em tempo real de um troço (atraso nulo = ainda sem dados, conta como a horas). */
data class LegLive(val delaySeconds: Int?, val running: Boolean, val done: Boolean, val cancelled: Boolean, val platform: String?)

fun legLive(leg: Leg, vehicles: List<LiveVehicle>, cancelledToday: Set<Int>): LegLive {
    val today = TimeUtils.today()
    // o mesmo número pode circular em dias diferentes: só conta o do dia de serviço do troço
    val v = vehicles.firstOrNull {
        it.trainNumber == leg.train &&
            (TimeUtils.parseRunDate(it.runDate)?.let { d -> d == leg.serviceDate } ?: (leg.serviceDate == today || leg.serviceDate == today.minusDays(1)))
    }
    return LegLive(
        delaySeconds = v?.delaySeconds?.takeIf { v.status.isRunning || v.status == VehicleStatus.COMPLETED },
        running = v?.status?.isRunning == true,
        done = v?.status == VehicleStatus.COMPLETED,
        cancelled = v?.status == VehicleStatus.CANCELLED || (leg.serviceDate == today && leg.train in cancelledToday),
        platform = v?.platform,
    )
}

/** Transbordo i: entre o troço i e o i+1. */
data class TransferInfo(val status: TransferStatus, val marginSec: Long, val station: String, val waitSec: Long)

fun transfers(j: Journey, live: List<LegLive>?, minTransferSec: Int): List<TransferInfo> =
    j.legs.zipWithNext().mapIndexed { i, (a, b) ->
        val (st, margin) = transferStatus(a.arr, live?.getOrNull(i)?.delaySeconds, b.dep, live?.getOrNull(i + 1)?.delaySeconds, minTransferSec)
        TransferInfo(st, margin, a.to.name, b.dep - a.arr)
    }

/** Próxima viagem possível a partir de [station] até ao fim de [j], depois de [after] (epoch). */
suspend fun alternativeFrom(t: TimetableRepository, j: Journey, station: String, after: Long, s: Settings): Journey? {
    val d = epochToLocal(after).toLocalDate()
    val days = listOf(d.minusDays(1), d, d.plusDays(1))
    val planner = JourneyPlanner(t.planDays(days))
    val until = serviceBase(d.plusDays(1)) + 6 * 3600
    return planner.search(station, j.legs.last().to.code, after + s.minTransferMin * 60, until, s.planOptions())
        .minWithOrNull(compareBy({ it.arr }, { it.transfers }))
}

/** "07:27", com "+1" se for noutro dia que não [ref]. */
fun clock(epoch: Long, ref: LocalDate): String {
    val z = epochToLocal(epoch)
    val days = java.time.temporal.ChronoUnit.DAYS.between(ref, z.toLocalDate())
    return "%02d:%02d".format(z.hour, z.minute) + if (days != 0L) " (%+d)".format(days) else ""
}

fun durationText(sec: Long): String {
    val m = (sec + 30) / 60
    return if (m < 60) "$m min" else "%dh%02d".format(m / 60, m % 60)
}
