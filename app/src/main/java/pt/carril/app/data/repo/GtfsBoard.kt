package pt.carril.app.data.repo

import pt.carril.app.data.model.BoardEntry
import pt.carril.app.data.model.StationBoard
import pt.carril.app.data.model.StationIds
import pt.carril.app.data.model.StationService
import pt.carril.app.util.TimeUtils
import java.time.LocalDate
import java.time.LocalDateTime

/** Quadro de partidas/chegadas a partir do horário GTFS (passageiros), com mercadorias/serviço da IP. */
object GtfsBoard {

    fun build(
        rows: List<StationService>,
        from: LocalDateTime,
        hours: Long,
        cancelledToday: Set<Int>,
        stationName: String,
    ): StationBoard {
        val to = from.plusHours(hours)
        val today = TimeUtils.today().toString()
        fun entry(r: StationService, departure: Boolean): BoardEntry? {
            val sec = (if (departure) r.depSeconds ?: r.arrSeconds else r.arrSeconds ?: r.depSeconds) ?: return null
            val day = r.serviceDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
            val t = day.atStartOfDay().plusSeconds(sec.toLong())
            if (t.isBefore(from) || t.isAfter(to)) return null
            return BoardEntry(
                trainNumber = r.train,
                secondNumber = null,
                time = t.format(TimeUtils.hhmm),
                date = r.serviceDate,
                originId = r.originCode?.let { StationIds.codeToNodeId(it) },
                originName = r.originName ?: "—",
                destinationId = r.destinationCode?.let { StationIds.codeToNodeId(it) },
                destinationName = r.destinationName ?: "—",
                operator = "CP",
                serviceType = r.category.label,
                observations = if (r.serviceDate == today && r.train in cancelledToday) "Suprimido" else null,
                passed = false,
                platform = r.platform,
                at = t.atZone(TimeUtils.Lisbon).toEpochSecond(),
            )
        }
        return StationBoard(
            stationName = stationName,
            departures = rows.filter { !it.isDestination }.mapNotNull { entry(it, true) }.sortedBy { it.at },
            arrivals = rows.filter { !it.isOrigin }.mapNotNull { entry(it, false) }.sortedBy { it.at },
        )
    }

    /** Hora real (epoch s) de uma entrada da IP ("dd-MM-yyyy" ou "yyyy-MM-dd" + "HH:mm"). */
    fun atOf(e: BoardEntry): Long? {
        e.at?.let { return it }
        val d = TimeUtils.parseRunDate(e.date) ?: return null
        val t = TimeUtils.parseHHmm(e.time) ?: return null
        return d.atTime(t).atZone(TimeUtils.Lisbon).toEpochSecond()
    }

    /** Junta duas listas de partidas/chegadas e ordena pela hora real. */
    fun merge(a: StationBoard, b: StationBoard?): StationBoard {
        if (b == null) return a
        return a.copy(
            departures = (a.departures + b.departures).distinctBy { it.trainNumber to it.time }.sortedBy { atOf(it) ?: Long.MAX_VALUE },
            arrivals = (a.arrivals + b.arrivals).distinctBy { it.trainNumber to it.time }.sortedBy { atOf(it) ?: Long.MAX_VALUE },
        )
    }
}
