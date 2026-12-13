package pt.carril.app.data.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import pt.carril.app.data.model.Cancellation
import pt.carril.app.data.model.CandidateStop
import pt.carril.app.data.model.CategoryReliability
import pt.carril.app.data.model.GtfsStop
import pt.carril.app.data.model.GtfsTripDetail
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.StationDelay
import pt.carril.app.data.model.StationService
import pt.carril.app.data.model.TimetableTrip
import pt.carril.app.data.model.TrainReliability
import pt.carril.app.data.model.RouteReliability
import pt.carril.app.data.model.RouteTrain
import pt.carril.app.data.model.WorstTrain
import pt.carril.app.data.rail.LatLon
import pt.carril.app.data.rail.PlanStop
import pt.carril.app.data.rail.PlanTrip
import pt.carril.app.util.arr
import pt.carril.app.util.bool
import pt.carril.app.util.double
import pt.carril.app.util.int
import pt.carril.app.util.list
import pt.carril.app.util.obj
import pt.carril.app.util.parseJson
import pt.carril.app.util.str
import java.time.LocalDate

/**
 * Base de dados própria no Supabase (horários GTFS da CP + métricas recolhidas).
 * Só leitura: a app usa a chave pública ("anon" ou "publishable").
 * Se não estiver configurada, [enabled] é falso e a app funciona como antes.
 */
class SupabaseApi(baseUrl: String, private val key: String) {
    private val base = baseUrl.trim().trimEnd('/')
    val enabled: Boolean get() = base.startsWith("http") && key.isNotBlank()

    private val headers: Map<String, String>
        get() = buildMap {
            put("apikey", key)
            put("Accept", "application/json")
            // As chaves antigas ("anon") são JWT e vão também no Authorization; as novas (sb_publishable_…) não podem.
            if (key.startsWith("eyJ")) put("Authorization", "Bearer $key")
        }

    /**
     * Chama uma função que devolve linhas. A Supabase corta cada resposta em 1000 linhas
     * ("Max rows"), por isso pede página a página até vir uma página incompleta.
     */
    private suspend fun rpc(fn: String, args: JsonObject): List<JsonObject> {
        check(enabled) { "Supabase não configurado" }
        val all = ArrayList<JsonObject>()
        var offset = 0
        while (true) {
            val url = "$base/rest/v1/rpc/$fn".toHttpUrl().newBuilder()
                .addQueryParameter("limit", PAGE.toString())
                .addQueryParameter("offset", offset.toString())
                .build()
            val page = (parseJson(Http.postJson(url, args.toString(), headers)).arr() ?: JsonArray(emptyList()))
                .mapNotNull { it.obj() }
            all += page
            if (page.size < PAGE) return all
            offset += PAGE
        }
    }

    private fun cat(s: String?): ServiceCategory = ServiceCategory.from(s)

    /** Horário completo de um dia, com as paragens de cada comboio (para o planeador de viagens). */
    suspend fun dayTimetable(date: LocalDate): List<PlanTrip> =
        rpc("day_timetable", buildJsonObject { put("d", date.toString()) }).mapNotNull { o ->
            val stops = o.list("stops")?.mapNotNull { e ->
                val a = e.arr() ?: return@mapNotNull null
                fun p(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.takeUnless { it is JsonNull }
                PlanStop(
                    code = p(0)?.content ?: return@mapNotNull null,
                    name = p(1)?.content.orEmpty(),
                    arr = p(2)?.intOrNull,
                    dep = p(3)?.intOrNull,
                    platform = p(4)?.content,
                )
            } ?: return@mapNotNull null
            PlanTrip(
                tripId = o.str("trip_id") ?: return@mapNotNull null,
                train = o.int("train") ?: return@mapNotNull null,
                category = if (o.str("agency") == "FT") "FT" else o.str("category") ?: "R",
                headsign = o.str("headsign"),
                stops = stops,
            )
        }

    suspend fun tripsOn(date: LocalDate): List<TimetableTrip> =
        rpc("trips_on", buildJsonObject { put("d", date.toString()) }).mapNotNull { o ->
            TimetableTrip(
                train = o.int("train") ?: return@mapNotNull null,
                tripId = o.str("trip_id") ?: return@mapNotNull null,
                category = cat(o.str("category")),
                line = o.str("line"),
                headsign = o.str("headsign"),
                originCode = o.str("origin"),
                originName = o.str("origin_name"),
                destinationCode = o.str("destination"),
                destinationName = o.str("destination_name"),
                depSeconds = o.int("dep"),
                arrSeconds = o.int("arr"),
                nStops = o.int("n_stops") ?: 0,
                shapeId = o.str("shape_id"),
                agencyId = o.str("agency") ?: "CP",
            )
        }

    suspend fun trip(train: Int, date: LocalDate): GtfsTripDetail? {
        val rows = rpc("trip_stops", buildJsonObject { put("p_train", train); put("d", date.toString()) })
        if (rows.isEmpty()) return null
        val first = rows.first()
        return GtfsTripDetail(
            tripId = first.str("trip_id") ?: return null,
            shapeId = first.str("shape_id"),
            category = cat(first.str("category")),
            stops = rows.mapNotNull { o ->
                GtfsStop(
                    seq = o.int("seq") ?: return@mapNotNull null,
                    code = o.str("code") ?: return@mapNotNull null,
                    name = o.str("name").orEmpty(),
                    platform = o.str("platform"),
                    arrSeconds = o.int("arr"),
                    depSeconds = o.int("dep"),
                    lat = o.double("lat"),
                    lon = o.double("lon"),
                )
            },
        )
    }

    /** Traçado oficial (shape) do comboio. */
    suspend fun shape(shapeId: String): List<LatLon> {
        check(enabled) { "Supabase não configurado" }
        val url = "$base/rest/v1/gtfs_shapes".toHttpUrl().newBuilder()
            .addQueryParameter("shape_id", "eq.$shapeId")
            .addQueryParameter("select", "polyline")
            .build()
        val row = parseJson(Http.get(url, headers)).arr()?.firstOrNull()?.obj() ?: return emptyList()
        return decodePolyline(row.str("polyline") ?: return emptyList())
    }

    suspend fun stationServices(code: String, date: LocalDate): List<StationService> =
        rpc("station_services", buildJsonObject { put("p_code", code); put("d", date.toString()) }).mapNotNull { o ->
            StationService(
                train = o.int("train") ?: return@mapNotNull null,
                category = cat(o.str("category")),
                line = o.str("line"),
                headsign = o.str("headsign"),
                originName = o.str("origin_name"),
                destinationName = o.str("destination_name"),
                arrSeconds = o.int("arr"),
                depSeconds = o.int("dep"),
                platform = o.str("platform"),
                originCode = o.str("origin"),
                destinationCode = o.str("destination"),
                serviceDate = o.str("service_date"),
                isOrigin = o.bool("is_origin") ?: false,
                isDestination = o.bool("is_destination") ?: false,
            )
        }

    suspend fun crossingCandidates(train: Int, date: LocalDate): List<CandidateStop> =
        rpc("crossing_candidates", buildJsonObject { put("p_train", train); put("d", date.toString()) }).mapNotNull { o ->
            CandidateStop(
                train = o.int("train") ?: return@mapNotNull null,
                category = cat(o.str("category")),
                headsign = o.str("headsign"),
                seq = o.int("seq") ?: return@mapNotNull null,
                code = o.str("code") ?: return@mapNotNull null,
                arrSeconds = o.int("arr"),
                depSeconds = o.int("dep"),
            )
        }

    suspend fun cancelledOn(date: LocalDate): List<Cancellation> =
        rpc("cancelled_on", buildJsonObject { put("d", date.toString()) }).mapNotNull { o ->
            Cancellation(o.int("train") ?: return@mapNotNull null, o.str("category")?.let(::cat))
        }

    suspend fun trainReliability(train: Int, days: Int = 30): TrainReliability? =
        rpc("train_reliability", buildJsonObject { put("p_train", train); put("p_days", days) }).firstOrNull()?.let { o ->
            TrainReliability(
                daysObserved = o.int("days_observed") ?: 0,
                daysCancelled = o.int("days_cancelled") ?: 0,
                onTimePct = o.double("on_time_pct"),
                avgFinalDelay = o.int("avg_final_delay"),
                p90FinalDelay = o.int("p90_final_delay"),
                maxFinalDelay = o.int("max_final_delay"),
                firstDay = o.str("first_day"),
            )
        }?.takeIf { it.daysObserved + it.daysCancelled > 0 }

    private fun weekdays(rows: List<JsonObject>): List<pt.carril.app.data.model.WeekdayReliability> = rows.mapNotNull { o ->
        pt.carril.app.data.model.WeekdayReliability(
            dow = o.int("dow") ?: return@mapNotNull null,
            runs = o.int("runs") ?: 0,
            cancelled = o.int("cancelled") ?: 0,
            onTimePct = o.double("on_time_pct"),
            avgFinalDelay = o.int("avg_final_delay"),
        )
    }

    suspend fun trainWeekdays(train: Int, days: Int = 90) =
        weekdays(rpc("train_weekdays", buildJsonObject { put("p_train", train); put("p_days", days) }))

    suspend fun routeWeekdays(a: String, b: String, days: Int = 90) =
        weekdays(rpc("route_weekdays", buildJsonObject { put("p_a", a); put("p_b", b); put("p_days", days) }))

    suspend fun trainStationDelays(train: Int, days: Int = 30): List<StationDelay> =
        rpc("train_station_delays", buildJsonObject { put("p_train", train); put("p_days", days) }).mapNotNull { o ->
            StationDelay(
                seq = o.int("seq") ?: return@mapNotNull null,
                code = o.str("code").orEmpty(),
                name = o.str("name").orEmpty(),
                samples = o.int("samples") ?: 0,
                avgDelay = o.int("avg_delay"),
                p90Delay = o.int("p90_delay"),
            )
        }

    suspend fun reliabilityOverview(days: Int = 30): List<CategoryReliability> =
        rpc("reliability_overview", buildJsonObject { put("p_days", days) }).map { o ->
            CategoryReliability(
                category = cat(o.str("category")),
                trains = o.int("trains") ?: 0,
                runs = o.int("runs") ?: 0,
                cancelled = o.int("cancelled") ?: 0,
                onTimePct = o.double("on_time_pct"),
                avgFinalDelay = o.int("avg_final_delay"),
            )
        }

    suspend fun reliabilityByRoute(days: Int = 30): List<RouteReliability> =
        rpc("reliability_by_route", buildJsonObject { put("p_days", days) }).mapNotNull { o ->
            RouteReliability(
                a = o.str("a") ?: return@mapNotNull null,
                aName = o.str("a_name") ?: "?",
                b = o.str("b") ?: return@mapNotNull null,
                bName = o.str("b_name") ?: "?",
                categories = o["categories"].arr()?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.let(::cat) }.orEmpty().distinct(),
                trains = o.int("trains") ?: 0,
                runs = o.int("runs") ?: 0,
                cancelled = o.int("cancelled") ?: 0,
                onTimePct = o.double("on_time_pct"),
                avgFinalDelay = o.int("avg_final_delay"),
                p90FinalDelay = o.int("p90_final_delay"),
            )
        }

    suspend fun routeTrains(a: String, b: String, days: Int = 30): List<RouteTrain> =
        rpc("route_trains", buildJsonObject { put("p_a", a); put("p_b", b); put("p_days", days) }).mapNotNull { o ->
            RouteTrain(
                train = o.int("train") ?: return@mapNotNull null,
                category = cat(o.str("category")),
                originName = o.str("origin_name"),
                destinationName = o.str("destination_name"),
                runs = o.int("runs") ?: 0,
                cancelled = o.int("cancelled") ?: 0,
                onTimePct = o.double("on_time_pct"),
                avgFinalDelay = o.int("avg_final_delay"),
            )
        }

    /** Comboios fora do GTFS vistos em tempo real no dia [d] (rt_extra_trains), da categoria [category] (ex.: "E" = especiais). */
    suspend fun extraTrains(d: LocalDate, category: String): List<Int> {
        check(enabled) { "Supabase não configurado" }
        val url = "$base/rest/v1/rt_extra_trains".toHttpUrl().newBuilder()
            .addQueryParameter("service_date", "eq.$d")
            .addQueryParameter("category", "eq.$category")
            .addQueryParameter("select", "train")
            .build()
        return parseJson(Http.get(url, headers)).arr().orEmpty().mapNotNull { it.obj()?.int("train") }
    }

    /** O que pode aparecer no topo do Início (15_avisos.sql): avisos da app, ocorrências no topo, último aviso da IP. */
    suspend fun appBanners(): List<AppBanner> =
        rpc("app_banners", buildJsonObject { }).mapNotNull { o ->
            AppBanner(
                id = o.str("id") ?: return@mapNotNull null,
                kind = o.str("kind") ?: "info",
                title = o.str("title") ?: return@mapNotNull null,
                body = o.str("body"),
                url = o.str("url")?.takeIf { it.startsWith("https://") },
                train = o.int("train"),
                station = o.str("station"),
            )
        }

    /** Fotos da estação (10_fotos.sql + 16_fotos.sql), pela ordem; cada uma com autor e licença para a legenda obrigatória. */
    suspend fun stationPhotos(code: String): List<StationPhoto> {
        check(enabled) { "Supabase não configurado" }
        val url = "$base/rest/v1/station_photos".toHttpUrl().newBuilder()
            .addQueryParameter("station_code", "eq.$code")
            .addQueryParameter("select", "thumb_url,author,license,license_url,page_url")
            .addQueryParameter("order", "position")
            .addQueryParameter("limit", "5")
            .build()
        return parseJson(Http.get(url, headers)).arr().orEmpty().mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            StationPhoto(
                thumbUrl = o.str("thumb_url") ?: return@mapNotNull null,
                author = o.str("author"),
                license = o.str("license"),
                licenseUrl = o.str("license_url"),
                pageUrl = o.str("page_url") ?: return@mapNotNull null,
            )
        }
    }

    // ---------- Partilha em direto (11_partilha.sql) ----------

    suspend fun shareUpsert(id: String, secret: String, payload: JsonObject, expiresEpoch: Long): Boolean {
        val body = buildJsonObject {
            put("p_id", id); put("p_secret", secret); put("p_payload", payload)
            put("p_expires", java.time.Instant.ofEpochSecond(expiresEpoch).toString())
        }
        return Http.postJson("$base/rest/v1/rpc/share_upsert".toHttpUrl(), body.toString(), headers).trim() == "true"
    }

    suspend fun shareStop(id: String, secret: String) {
        Http.postJson("$base/rest/v1/rpc/share_stop".toHttpUrl(), buildJsonObject { put("p_id", id); put("p_secret", secret) }.toString(), headers)
    }

    /** Estado partilhado, quando foi atualizado (epoch) e se já terminou. */
    suspend fun shareGet(id: String): Triple<JsonObject, Long, Boolean>? =
        rpc("share_get", buildJsonObject { put("p_id", id) }).firstOrNull()?.let { o ->
            val payload = o["payload"] as? JsonObject ?: return null
            val updated = o.str("updated")?.let { runCatching { java.time.OffsetDateTime.parse(it).toEpochSecond() }.getOrNull() } ?: 0L
            Triple(payload, updated, o["expired"]?.toString() == "true")
        }

    // ---------- Pontualidade (09_pontualidade.sql) ----------

    suspend fun punctualityByService(days: Int): List<pt.carril.app.data.model.ServicePunctuality> =
        rpc("punctuality_by_service", buildJsonObject { put("p_days", days) }).map { o ->
            pt.carril.app.data.model.ServicePunctuality(
                category = cat(o.str("category")),
                trains = o.int("trains") ?: 0,
                departures = o.int("departures") ?: 0,
                onTimePct = o.double("on_time_pct"),
                avgDelay = o.int("avg_delay"),
                highPct = o.double("high_pct"),
            )
        }

    suspend fun punctualityTrend(): List<pt.carril.app.data.model.PunctualityTrend> =
        rpc("punctuality_trend", buildJsonObject { }).mapNotNull { o ->
            pt.carril.app.data.model.PunctualityTrend(
                windowDays = o.int("window_days") ?: return@mapNotNull null,
                curPct = o.double("cur_pct"), curAvg = o.int("cur_avg"),
                prevPct = o.double("prev_pct"), prevAvg = o.int("prev_avg"),
            )
        }

    suspend fun punctualityByHour(days: Int): List<pt.carril.app.data.model.HourPunctuality> =
        rpc("punctuality_by_hour", buildJsonObject { put("p_days", days) }).mapNotNull { o ->
            pt.carril.app.data.model.HourPunctuality(o.int("hour") ?: return@mapNotNull null, o.int("departures") ?: 0, o.double("on_time_pct"), o.int("avg_delay"))
        }

    /** Comboios da Fertagus em circulação (JSON por número; ver fertagus_live no Supabase). */
    suspend fun fertagusLive(): String {
        check(enabled) { "Supabase não configurado" }
        return Http.postJson("$base/rest/v1/rpc/fertagus_live".toHttpUrl(), "{}", headers)
    }

    suspend fun punctualityDaily(days: Int): List<pt.carril.app.data.model.DayPunctuality> =
        rpc("punctuality_daily", buildJsonObject { put("p_days", days) }).mapNotNull { o ->
            pt.carril.app.data.model.DayPunctuality(o.str("service_date") ?: return@mapNotNull null, o.int("departures") ?: 0, o.double("on_time_pct"), o.int("avg_delay"))
        }

    suspend fun punctualityByWeekday(days: Int): List<pt.carril.app.data.model.WeekdayPunctuality> =
        rpc("punctuality_by_weekday", buildJsonObject { put("p_days", days) }).mapNotNull { o ->
            pt.carril.app.data.model.WeekdayPunctuality(o.int("dow") ?: return@mapNotNull null, o.int("days") ?: 0, o.int("departures") ?: 0, o.double("on_time_pct"), o.int("avg_delay"))
        }

    suspend fun stationRanking(days: Int): List<pt.carril.app.data.model.StationRank> =
        rpc("station_ranking", buildJsonObject { put("p_days", days) }).mapNotNull { o ->
            pt.carril.app.data.model.StationRank(
                code = o.str("code") ?: return@mapNotNull null, name = o.str("name").orEmpty(),
                departures = o.int("departures") ?: 0, onTimePct = o.double("on_time_pct"),
                avgDelay = o.int("avg_delay"), maxDelay = o.int("max_delay"),
            )
        }

    suspend fun stationPunctuality(code: String, days: Int = 7): pt.carril.app.data.model.DelayCounts? =
        rpc("station_punctuality", buildJsonObject { put("p_code", code); put("p_days", days) }).firstOrNull()?.let { o ->
            pt.carril.app.data.model.DelayCounts(
                total = o.int("departures") ?: 0, onTime = o.int("on_time") ?: 0, moderate = o.int("moderate") ?: 0,
                high = o.int("high") ?: 0, severe = o.int("severe") ?: 0, avgDelay = o.int("avg_delay"), maxDelay = o.int("max_delay"),
            )
        }?.takeIf { it.total > 0 }

    suspend fun trainPunctuality(train: Int, days: Int = 30): pt.carril.app.data.model.TrainPunctuality? {
        val o = rpc("train_punctuality", buildJsonObject { put("p_train", train); put("p_days", days) }).firstOrNull() ?: return null
        val trips = o.int("trips") ?: 0
        val cancelled = o.int("cancelled_days") ?: 0
        if (trips == 0 && cancelled == 0) return null
        val dayRows = rpc("train_punctuality_days", buildJsonObject { put("p_train", train); put("p_days", days) }).mapNotNull { d ->
            pt.carril.app.data.model.DayDelay(
                d.str("service_date") ?: return@mapNotNull null, d.int("avg_delay"), d.int("stops") ?: 0,
                d.int("max_delay"), d.int("final_delay"), d["cancelled"]?.toString() == "true",
            )
        }
        return pt.carril.app.data.model.TrainPunctuality(
            trips = trips,
            counts = pt.carril.app.data.model.DelayCounts(
                total = o.int("stops") ?: 0, onTime = o.int("on_time") ?: 0, moderate = o.int("moderate") ?: 0,
                high = o.int("high") ?: 0, severe = o.int("severe") ?: 0, avgDelay = o.int("avg_delay"), maxDelay = o.int("max_delay"),
            ),
            medianDelay = o.int("median_delay"),
            cancelledDays = cancelled,
            days = dayRows,
        )
    }

    suspend fun arrivalOdds(train: Int, code: String): pt.carril.app.data.model.Odds? =
        rpc("arrival_odds", buildJsonObject { put("p_train", train); put("p_code", code) }).firstOrNull()?.let { o ->
            pt.carril.app.data.model.Odds(o.int("days_observed") ?: 0, o.int("days_on_time") ?: 0, o.int("days_cancelled") ?: 0)
        }

    suspend fun transferOdds(trainA: Int, trainB: Int, code: String, plannedMin: Int, minTransfer: Int): pt.carril.app.data.model.Odds? =
        rpc("transfer_odds", buildJsonObject {
            put("p_train_a", trainA); put("p_train_b", trainB); put("p_code", code)
            put("p_planned_min", plannedMin); put("p_min_transfer", minTransfer)
        }).firstOrNull()?.let { o ->
            pt.carril.app.data.model.Odds(o.int("days_observed") ?: 0, o.int("days_ok") ?: 0, o.int("days_cancelled") ?: 0)
        }

    suspend fun worstTrains(days: Int = 30, limit: Int = 15): List<WorstTrain> =
        rpc("worst_trains", buildJsonObject { put("p_days", days); put("p_limit", limit) }).mapNotNull { o ->
            WorstTrain(
                train = o.int("train") ?: return@mapNotNull null,
                category = cat(o.str("category")),
                runs = o.int("runs") ?: 0,
                onTimePct = o.double("on_time_pct"),
                avgFinalDelay = o.int("avg_final_delay"),
            )
        }

    companion object {
        private const val PAGE = 1000

        /** Descodifica uma "encoded polyline" (precisão 5). */
        fun decodePolyline(s: String): List<LatLon> {
            val out = ArrayList<LatLon>(s.length / 4)
            var i = 0
            var lat = 0
            var lon = 0
            while (i < s.length) {
                for (k in 0..1) {
                    var shift = 0
                    var result = 0
                    while (i < s.length) {
                        val b = s[i++].code - 63
                        result = result or ((b and 0x1F) shl shift)
                        shift += 5
                        if (b < 0x20) break
                    }
                    val d = if (result and 1 != 0) (result shr 1).inv() else result shr 1
                    if (k == 0) lat += d else lon += d
                }
                out.add(LatLon(lat / 1e5, lon / 1e5))
            }
            return out
        }
    }
}

/** Foto de uma estação na Wikimedia Commons (licença livre: autor e licença têm de aparecer). */
data class StationPhoto(val thumbUrl: String, val author: String?, val license: String?, val licenseUrl: String?, val pageUrl: String)

/** Faixa do topo do Início. [kind]: greve, horarios, info, ocorrencia, ip. */
data class AppBanner(
    val id: String,
    val kind: String,
    val title: String,
    val body: String?,
    val url: String?,
    val train: Int? = null,
    val station: String? = null,
) {
    /** Ordem quando há várias: greve > aviso da app > ocorrência no topo > aviso da IP. */
    val priority: Int get() = when (kind) { "greve" -> 0; "horarios", "info" -> 1; "ocorrencia" -> 2; else -> 3 }
}
