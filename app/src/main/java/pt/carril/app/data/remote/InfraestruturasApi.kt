package pt.carril.app.data.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import pt.carril.app.data.model.BoardEntry
import pt.carril.app.data.model.IpStation
import pt.carril.app.data.model.StationBoard
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.TrainStop
import pt.carril.app.util.TimeUtils
import pt.carril.app.util.arr
import pt.carril.app.util.bool
import pt.carril.app.util.el
import pt.carril.app.util.int
import pt.carril.app.util.list
import pt.carril.app.util.long
import pt.carril.app.util.obj
import pt.carril.app.util.parseJson
import pt.carril.app.util.str
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Cliente dos endpoints públicos de horários da Infraestruturas de Portugal (IP),
 * a mesma fonte usada pelo trainstatus.pt para horários e partidas/chegadas.
 *
 *  - estacao-nome/{texto}                          -> pesquisa de estações
 *  - partidas-chegadas/{nodeId}/{inicio}/{fim}/{tipos} -> quadro da estação
 *  - horarios-ncombio/{numero}/{yyyy-MM-dd}        -> percurso e estado do comboio
 */
class InfraestruturasApi(private val baseUrl: String = BASE_URL) {

    private val headers = mapOf(
        "Accept" to "application/json, text/javascript, */*; q=0.01",
        "X-Requested-With" to "XMLHttpRequest",
        "Referer" to "https://www.infraestruturasdeportugal.pt/negocios-e-servicos/horarios",
    )

    private fun url(vararg segments: String): HttpUrl {
        val b = baseUrl.toHttpUrl().newBuilder()
        segments.forEach { b.addPathSegment(it) }
        return b.build()
    }

    /** Equipamentos e serviços da estação (bilheteira, WC, acessibilidade…), como na página "Estações" da IP. */
    suspend fun stationFacilities(nodeId: Long): StationFacilities? {
        val url = "https://servicos.infraestruturasdeportugal.pt/negocios-e-servicos/estacoes/getServicos/$nodeId".toHttpUrl()
        val r = parseJson(
            Http.get(url, headers + ("Referer" to "https://servicos.infraestruturasdeportugal.pt/pt-pt/estacoes"))
        ).obj()?.get("response").obj() ?: return null
        val items = r["equipamentos"].arr()?.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val k = o.str("nodeServiceDescription")?.trim() ?: return@mapNotNull null
            k to o.str("nodeServiceValue")?.trim().orEmpty()
        }?.toMap().orEmpty()
        if (items.isEmpty() && r.str("sDescricaoEstacao") == null) return null
        return StationFacilities(items, r.str("sAcessoMobilidadeReduzida"), r.str("sHorarioEstacao"), r.str("sLinha"), r.str("sMorada"))
    }

    suspend fun searchStations(query: String): List<IpStation> {
        if (query.isBlank()) return emptyList()
        val root = parseJson(Http.get(url("estacao-nome", query.trim()), headers))
        val array = root.obj()?.list("response") ?: root.arr() ?: return emptyList()
        return array.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val id = o.long("NodeID") ?: return@mapNotNull null
            IpStation(id, prettyName(o.str("Nome") ?: id.toString()))
        }
    }

    suspend fun stationBoard(
        nodeId: Long,
        from: LocalDateTime,
        to: LocalDateTime,
        types: String = PASSENGER_TYPES,
    ): StationBoard {
        val root = parseJson(
            Http.get(
                url(
                    "partidas-chegadas",
                    nodeId.toString(),
                    from.format(TimeUtils.ipDateTime),
                    to.format(TimeUtils.ipDateTime),
                    types,
                ),
                headers,
            )
        )
        val blocks: JsonArray = root.obj()?.list("response") ?: root.arr() ?: JsonArray(emptyList())

        var stationName = ""
        val parsedBlocks = blocks.mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            stationName = stationName.ifEmpty { o.str("NomeEstacao").orEmpty() }
            val entries = o.list("NodesComboioTabelsPartidasChegadas")
                ?.mapNotNull { it.obj()?.toBoardEntry() }
                .orEmpty()
            Triple(o.int("TipoPedido"), entries, o)
        }

        // Determina qual bloco são as partidas: no quadro de partidas a estação aparece
        // como origem com mais frequência do que no de chegadas (e vice-versa).
        // Fallback: TipoPedido 1 = partidas, 2 = chegadas.
        var departures = emptyList<BoardEntry>()
        var arrivals = emptyList<BoardEntry>()
        if (parsedBlocks.size >= 2) {
            val scored = parsedBlocks.map { (tipo, list, _) ->
                val originHits = list.count { it.originId == nodeId }
                val destHits = list.count { it.destinationId == nodeId }
                Triple(tipo, list, originHits - destHits)
            }
            val (a, b) = scored[0] to scored[1]
            if (a.third != b.third) {
                departures = if (a.third > b.third) a.second else b.second
                arrivals = if (a.third > b.third) b.second else a.second
            } else {
                departures = (scored.firstOrNull { it.first == 1 } ?: a).second
                arrivals = (scored.firstOrNull { it.first == 2 } ?: b).second
            }
        } else if (parsedBlocks.size == 1) {
            val (tipo, list, _) = parsedBlocks[0]
            if (tipo == 2) arrivals = list else departures = list
        }

        return StationBoard(
            stationName = prettyName(stationName),
            departures = departures.sortedBy { sortKey(it) },
            arrivals = arrivals.sortedBy { sortKey(it) },
        )
    }

    suspend fun train(number: Int, date: LocalDate): TrainSchedule? {
        val root = parseJson(Http.get(url("horarios-ncombio", number.toString(), date.format(TimeUtils.isoDate)), headers))
        val o: JsonObject = root.obj()?.el("response")?.obj()
            ?: root.obj()?.list("response")?.firstOrNull()?.obj()
            ?: return null
        val stops = o.list("NodesPassagemComboio")?.mapNotNull { el ->
            val s = el.obj() ?: return@mapNotNull null
            TrainStop(
                nodeId = s.long("NodeID"),
                name = prettyName(s.str("NomeEstacao") ?: "—"),
                scheduled = TimeUtils.extractTime(s.str("HoraProgramada")),
                passed = s.bool("ComboioPassou") ?: false,
                observations = s.str("Observacoes"),
            )
        }.orEmpty()
        if (stops.isEmpty() && o.str("Origem") == null) return null
        // Horas impossíveis (ex.: 00:00 na origem) corrigidas antes de chegarem ao ecrã (H2).
        val (cleanStops, dep, arr) = pt.carril.app.data.model.sanitizeSchedule(
            stops,
            TimeUtils.timeFromIp(o.str("DataHoraOrigem")) ?: stops.firstOrNull()?.scheduled,
            TimeUtils.timeFromIp(o.str("DataHoraDestino")) ?: stops.lastOrNull()?.scheduled,
        )
        return TrainSchedule(
            trainNumber = number,
            date = date.format(TimeUtils.isoDate),
            origin = o.str("Origem")?.let(::prettyName),
            destination = o.str("Destino")?.let(::prettyName),
            departure = dep,
            arrival = arr,
            duration = o.str("DuracaoViagem"),
            operator = o.str("Operador")?.let(::prettyName),
            serviceType = o.str("TipoServico"),
            situation = o.str("SituacaoComboio"),
            stops = cleanStops,
        )
    }

    private fun JsonObject.toBoardEntry(): BoardEntry? {
        val number = int("NComboio1") ?: return null
        val second = int("NComboio2")?.takeIf { it != number && it > 0 }
        return BoardEntry(
            trainNumber = number,
            secondNumber = second,
            time = TimeUtils.extractTime(str("DataHoraPartidaChegada")) ?: "--:--",
            date = str("DataRealizacao"),
            originId = long("EstacaoOrigem"),
            originName = prettyName(str("NomeEstacaoOrigem") ?: "—"),
            destinationId = long("EstacaoDestino"),
            destinationName = prettyName(str("NomeEstacaoDestino") ?: "—"),
            operator = str("Operador")?.let(::prettyName),
            serviceType = str("TipoServico"),
            observations = str("Observacoes"),
            passed = bool("ComboioPassou") ?: false,
        )
    }

    private fun sortKey(e: BoardEntry): String = (e.date.orEmpty().split('-').reversed().joinToString("")) + e.time

    companion object {
        const val BASE_URL = "https://www.infraestruturasdeportugal.pt/negocios-e-servicos"
        const val PASSENGER_TYPES = "INTERNACIONAL, ALFA, IC, IR, REGIONAL, URB|SUBUR, ESPECIAL"
        /** Filtros "Todos de Mercadorias" e "Todos de Serviços" do site da IP (com variantes por segurança). */
        val FREIGHT_TYPES = listOf("MERCADORIAS")
        val SERVICE_TYPES = listOf("SERVIÇO", "SERVICO")
        /** Celta (Porto–Vigo) e outros internacionais: não estão no horário GTFS da CP. */
        val INTERNATIONAL_TYPES = listOf("INTERNACIONAL")

        private val lowerWords = setOf("de", "da", "do", "das", "dos", "e", "a", "o")

        /** "LISBOA-SANTA APOLONIA" -> "Lisboa-Santa Apolonia" */
        fun prettyName(raw: String): String {
            if (raw.any { it.isLowerCase() }) return raw.trim()
            return raw.trim().lowercase().split(' ').mapIndexed { i, w ->
                if (i > 0 && w in lowerWords) w
                else w.split('-').joinToString("-") { part -> part.replaceFirstChar { it.titlecase() } }
            }.joinToString(" ")
        }
    }
}

/** Serviços de uma estação segundo a IP (chave → valor, ex.: "Bilheteira" → "Sim"). */
data class StationFacilities(
    val items: Map<String, String>,
    val reducedMobility: String?,
    val openingHours: String?,
    val line: String?,
    val address: String?,
) {
    fun yes(key: String): Boolean = items[key]?.equals("Sim", true) == true
    fun value(key: String): String? = items[key]?.takeIf { it.isNotBlank() && !it.equals("Não", true) && !it.equals("Sim", true) }

    enum class Kind { TICKETS, ACCESS, WC, WAITING, PARKING, LINKS, SHOPS, OTHER }

    /** Um equipamento agrupado para mostrar: ícone (pelo tipo), título e detalhe. */
    data class Item(val kind: Kind, val title: String, val detail: String?)

    private fun hours(raw: String?): String? = raw?.let {
        Regex("""(\d{1,2})h(\d{2})m?""").replace(it) { m -> "%02d:%s".format(m.groupValues[1].toInt(), m.groupValues[2]) }
    }

    private fun count(key: String): Int? = items[key]?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    /** Equipamentos agrupados como no cartão "Na estação" (dois por linha). */
    val grouped: List<Item>
        get() = buildList {
            val office = yes("Bilheteira")
            val machines = yes("Máquinas de venda automática de bilhetes")
            when {
                office -> add(Item(Kind.TICKETS, "Bilheteira", listOfNotNull(hours(value("Horário de funcionamento")), if (machines) "e máquinas" else null).joinToString(" ").ifBlank { null }))
                machines -> add(Item(Kind.TICKETS, "Máquinas de bilhetes", null))
            }
            when {
                reducedMobility.equals("Sim", true) -> add(Item(Kind.ACCESS, "Mobilidade reduzida", "Acesso sem barreiras"))
                reducedMobility.equals("Não", true) -> add(Item(Kind.ACCESS, "Mobilidade reduzida", "Sem acesso adaptado"))
            }
            val wc = yes("Instalações sanitárias >> Instalações sanitárias")
            val wcA = (count("Instalações sanitárias >> N.º de cabines de deficientes") ?: 0) > 0
            if (wc || wcA) add(Item(Kind.WC, if (wcA) "WC e WC adaptado" else "WC", if (yes("Instalações sanitárias >> Fraldários")) "Com fraldário" else null))
            if (yes("Sala de Espera >> Sala de espera")) add(Item(Kind.WAITING, "Sala de espera", count("Sala de Espera >> Número de lugares da sala de espera")?.let { "$it lugares" }))
            val park = yes("Parque de estacionamento")
            val bikes = yes("Zona de estacionamento de velocípedes >> Existe")
            val bikeN = count("Zona de estacionamento de velocípedes >> N.º de lugares")
            when {
                park -> add(Item(Kind.PARKING, "Estacionamento", if (bikes) (bikeN?.let { "e $it lugares de bicicleta" } ?: "e bicicletas") else null))
                bikes -> add(Item(Kind.PARKING, "Parque de bicicletas", bikeN?.let { "$it lugares" }))
            }
            val links = listOfNotNull(
                if (yes("Autocarros/Eléctricos")) "autocarros" else null,
                if (yes("Taxis >> Existem")) "táxis" else null,
                if (yes("Metropolitano")) "metro" else null,
                if (yes("Barcos")) "barcos" else null,
            )
            if (links.isNotEmpty()) add(Item(Kind.LINKS, "Ligações", joinPt(links).replaceFirstChar { it.uppercase() }))
            val shops = listOfNotNull(if (yes("ATM")) "multibanco" else null, if (yes("Lojas/Zona Comercial")) "lojas" else null)
            if (shops.isNotEmpty()) add(Item(Kind.SHOPS, "Comércio", joinPt(shops).replaceFirstChar { it.uppercase() }))
            val other = listOfNotNull(
                if (yes("Posto de perdidos e achados")) "perdidos e achados" else null,
                if (yes("Depósito automático de bagagem")) "cacifos" else null,
                if (yes("Possibilidade de acesso à internet")) "internet" else null,
            )
            if (other.isNotEmpty()) add(Item(Kind.OTHER, "Outros", joinPt(other).replaceFirstChar { it.uppercase() }))
        }

    private fun joinPt(l: List<String>): String = if (l.size <= 1) l.joinToString() else l.dropLast(1).joinToString(", ") + " e " + l.last()

    /** Serviços disponíveis, já com nomes curtos, pela ordem em que interessam a quem viaja. */
    val highlights: List<String>
        get() = buildList {
            if (yes("Bilheteira")) add("Bilheteira" + (value("Horário de funcionamento")?.let { " ($it)" } ?: ""))
            if (yes("Máquinas de venda automática de bilhetes")) add("Máquinas de bilhetes")
            if (reducedMobility.equals("Sim", true)) add("Acesso a mobilidade reduzida")
            if (yes("Instalações sanitárias >> Instalações sanitárias")) add("WC")
            if ((items["Instalações sanitárias >> N.º de cabines de deficientes"]?.toIntOrNull() ?: 0) > 0) add("WC adaptado")
            if (yes("Instalações sanitárias >> Fraldários")) add("Fraldário")
            if (yes("Sala de Espera >> Sala de espera")) add("Sala de espera")
            if (yes("Informação ao público >> Monitores de partidas /chegadas")) add("Monitores de partidas")
            if (yes("Parque de estacionamento")) add("Estacionamento")
            if (yes("Zona de estacionamento de velocípedes >> Existe")) add("Parque de bicicletas")
            if (yes("Taxis >> Existem")) add("Táxis")
            if (yes("Autocarros/Eléctricos")) add("Autocarros")
            if (yes("Metropolitano")) add("Metro")
            if (yes("Barcos")) add("Barcos")
            if (yes("ATM")) add("Multibanco")
            if (yes("Lojas/Zona Comercial")) add("Lojas")
            if (yes("Possibilidade de acesso à internet")) add("Internet")
            if (yes("Posto de perdidos e achados")) add("Perdidos e achados")
            if (yes("Depósito automático de bagagem")) add("Cacifos")
        }
}
