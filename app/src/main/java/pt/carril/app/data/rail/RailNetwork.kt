package pt.carril.app.data.rail

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import pt.carril.app.data.remote.Http
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.util.PriorityQueue
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

/**
 * Ponto de exploração do OpenStreetMap (estação, apeadeiro ou estação técnica sem passageiros,
 * ex.: Amieira). [kind] = "station", "halt" ou "service_station".
 */
data class OpPoint(val name: String, val lat: Double, val lon: Double, val kind: String) {
    val passengerless: Boolean get() = kind == "service_station"
    /** Apeadeiros não têm via de cruzamento. */
    val canCross: Boolean get() = kind != "halt"
}

/** Estação que o comboio atravessa sem parar, entre duas paragens. */
data class PassingStation(
    val code: String,
    val name: String,
    /** Posição no troço (índice do ponto do percurso mais próximo). */
    val index: Int = -1,
    val point: LatLon? = null,
    /** Só do OpenStreetMap (sem serviço de passageiros, ex.: Amieira). */
    val passengerless: Boolean = false,
    /** Pode haver cruzamento aqui (falso para apeadeiros). */
    val canCross: Boolean = true,
)

/** Percurso de um comboio pela via, troço a troço (entre paragens consecutivas). */
data class TrainPath(
    val segments: List<List<LatLon>>,
    /** passing[i] = estações entre a paragem i e a i+1 onde o comboio passa sem parar. */
    val passing: Map<Int, List<PassingStation>>,
    /** Troços desenhados pela via (os restantes são linha reta, por falta de dados). */
    val routedSegments: Int,
    /** Índices dos troços sem via conhecida: desenham-se tracejados, nunca como linha cheia (B2). */
    val unrouted: Set<Int> = emptySet(),
) {
    val points: List<LatLon> get() = segments.flatten()

    /** Índice do ponto do troço [segment] mais próximo de [p] (posição do comboio no troço). */
    fun indexNear(segment: Int, p: LatLon): Int? {
        val pts = segments.getOrNull(segment) ?: return null
        if (pts.size < 2) return null
        var best = -1
        var bestD = Double.MAX_VALUE
        pts.forEachIndexed { k, q ->
            val d = RailGraph.distance(p.lat, p.lon, q.lat, q.lon)
            if (d < bestD) { bestD = d; best = k }
        }
        // Mais de 2 km do troço: posição pouco fiável.
        return best.takeIf { it >= 0 && bestD < 2_000 }
    }
}

/**
 * Rede ferroviária (via larga e métrica) de Portugal continental, do OpenStreetMap via Overpass.
 * Descarregada uma vez (~poucos MB), guardada comprimida e usada para:
 *  - desenhar as linhas no mapa (por cima do mapa base, a qualquer zoom);
 *  - encaminhar o percurso de um comboio pela via entre as paragens (A*);
 *  - descobrir as estações onde o comboio passa sem parar.
 */
class RailNetwork(private val dir: File, private val scope: CoroutineScope) {

    private val cache = File(dir, "railnet.bin.gz")
    private val mutex = Mutex()
    private val _graph = MutableStateFlow<RailGraph?>(null)
    val graph: StateFlow<RailGraph?> = _graph.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** Pede o carregamento em segundo plano (cache ou download). */
    fun ensure() {
        if (_graph.value != null || _loading.value) return
        scope.launch { load() }
    }

    suspend fun load(): RailGraph? = mutex.withLock {
        _graph.value?.let { return@withLock it }
        _loading.value = true
        try {
            val fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < 60L * 24 * 3600 * 1000
            val data = withContext(Dispatchers.IO) {
                if (fresh) runCatching { readCache() }.getOrNull() else null
            } ?: download() ?: withContext(Dispatchers.IO) {
                // Sem rede: usa a cache mesmo que antiga.
                if (cache.exists()) runCatching { readCache(strict = false) }.getOrNull() else null
            }
            val g = data?.let { withContext(Dispatchers.Default) { RailGraph.build(it.ways, it.points) } }
            _graph.value = g
            g
        } finally {
            _loading.value = false
        }
    }

    private suspend fun download(): Parsed? {
        val tmp = File(dir, "railnet.json.tmp")
        // Primeiro a rede publicada no GitHub (um pedido ao Overpass por semana, não um por telemóvel).
        val urls = listOf(pt.carril.app.Config.RAILNET_URL.toHttpUrl()) + ENDPOINTS.map(::overpassUrl)
        for (url in urls) {
            val ok = runCatching { Http.download(url, tmp) }.isSuccess
            if (!ok || tmp.length() < 10_000) continue
            val parsed = withContext(Dispatchers.IO) { runCatching { parseOverpass(tmp) }.getOrNull() }
            tmp.delete()
            if (parsed != null && parsed.ways.isNotEmpty()) {
                withContext(Dispatchers.IO) { runCatching { writeCache(parsed) } }
                return parsed
            }
        }
        tmp.delete()
        return null
    }

    private fun overpassUrl(endpoint: String): HttpUrl =
        endpoint.toHttpUrl().newBuilder().addQueryParameter("data", QUERY).build()

    // ---------- leitura do JSON do Overpass (em streaming) ----------

    /** Troço de via. [maxspeed] em km/h e [tracks] = n.º de vias (0 = desconhecido). */
    class Way(val ids: LongArray, val lat: FloatArray, val lon: FloatArray, val maxspeed: Int = 0, val tracks: Int = 0)

    class Parsed(val ways: List<Way>, val points: List<OpPoint>)

    private fun leadingInt(s: String?): Int = s?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0

    private fun parseOverpass(file: File): Parsed {
        val out = ArrayList<Way>(8000)
        val points = ArrayList<OpPoint>(1200)
        val raw = BufferedInputStream(file.inputStream()).apply { mark(2) }
        // A rede publicada no GitHub vem em gzip; a do Overpass vem em JSON simples.
        val gz = raw.read() == 0x1f && raw.read() == 0x8b
        raw.reset()
        JsonReader(InputStreamReader(if (gz) GZIPInputStream(raw) else raw, Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "elements") { r.skipValue(); continue }
                r.beginArray()
                while (r.hasNext()) {
                    var type = ""
                    var ids = LongArray(0)
                    var nodeLat = Double.NaN
                    var nodeLon = Double.NaN
                    val tags = HashMap<String, String>()
                    val lats = ArrayList<Float>()
                    val lons = ArrayList<Float>()
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "type" -> type = r.nextString()
                            "lat" -> nodeLat = r.nextDouble()
                            "lon" -> nodeLon = r.nextDouble()
                            "tags" -> {
                                r.beginObject()
                                while (r.hasNext()) {
                                    val k = r.nextName()
                                    if (r.peek() == JsonToken.STRING) tags[k] = r.nextString() else r.skipValue()
                                }
                                r.endObject()
                            }
                            "nodes" -> {
                                val list = ArrayList<Long>()
                                r.beginArray(); while (r.hasNext()) list.add(r.nextLong()); r.endArray()
                                ids = list.toLongArray()
                            }
                            "geometry" -> {
                                r.beginArray()
                                while (r.hasNext()) {
                                    if (r.peek() == JsonToken.NULL) { r.nextNull(); lats.add(Float.NaN); lons.add(Float.NaN); continue }
                                    var la = Float.NaN
                                    var lo = Float.NaN
                                    r.beginObject()
                                    while (r.hasNext()) {
                                        when (r.nextName()) {
                                            "lat" -> la = r.nextDouble().toFloat()
                                            "lon" -> lo = r.nextDouble().toFloat()
                                            else -> r.skipValue()
                                        }
                                    }
                                    r.endObject()
                                    lats.add(la); lons.add(lo)
                                }
                                r.endArray()
                            }
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (type == "way" && ids.size >= 2 && ids.size == lats.size && lats.none { it.isNaN() }) {
                        // Corta a via na fronteira: só fica a parte em Portugal (ex.: pontes de Valença e do Caia).
                        val ms = leadingInt(tags["maxspeed"]); val tr = leadingInt(tags["tracks"])
                        var from = -1
                        for (k in 0..ids.size) {
                            val inside = k < ids.size && Portugal.contains(lats[k].toDouble(), lons[k].toDouble())
                            if (inside && from < 0) from = k
                            if (!inside && from >= 0) {
                                if (k - from >= 2) out.add(
                                    Way(ids.copyOfRange(from, k), lats.subList(from, k).toFloatArray(), lons.subList(from, k).toFloatArray(), ms, tr)
                                )
                                from = -1
                            }
                        }
                    } else if (type == "node" && !nodeLat.isNaN() && !nodeLon.isNaN() && Portugal.contains(nodeLat.toDouble(), nodeLon.toDouble())) {
                        val name = tags["name"]
                        val kind = tags["railway"]
                        if (!name.isNullOrBlank() && kind != null) points.add(OpPoint(name, nodeLat, nodeLon, kind))
                    }
                }
                r.endArray()
            }
            r.endObject()
        }
        return Parsed(out, points)
    }

    // ---------- cache binária ----------

    private fun writeCache(data: Parsed) {
        val tmp = File(dir, "railnet.bin.gz.tmp")
        DataOutputStream(BufferedOutputStream(GZIPOutputStream(tmp.outputStream()))).use { o ->
            o.writeInt(CACHE_VERSION)
            o.writeInt(data.ways.size)
            data.ways.forEach { w ->
                o.writeInt(w.ids.size)
                o.writeShort(w.maxspeed); o.writeByte(w.tracks)
                for (i in w.ids.indices) {
                    o.writeLong(w.ids[i]); o.writeFloat(w.lat[i]); o.writeFloat(w.lon[i])
                }
            }
            o.writeInt(data.points.size)
            data.points.forEach { p -> o.writeUTF(p.name); o.writeDouble(p.lat); o.writeDouble(p.lon); o.writeUTF(p.kind) }
        }
        tmp.renameTo(cache)
    }

    /** [strict] = false: aceita uma cache de versão anterior (mesmo formato) quando não há download. */
    private fun readCache(strict: Boolean = true): Parsed =
        DataInputStream(BufferedInputStream(GZIPInputStream(cache.inputStream()))).use { i ->
            val v = i.readInt()
            check(v == CACHE_VERSION || !strict && v in 3 until CACHE_VERSION)
            val n = i.readInt()
            val ways = List(n) {
                val m = i.readInt()
                val maxspeed = i.readShort().toInt()
                val tracks = i.readByte().toInt()
                val ids = LongArray(m); val lat = FloatArray(m); val lon = FloatArray(m)
                for (k in 0 until m) { ids[k] = i.readLong(); lat[k] = i.readFloat(); lon[k] = i.readFloat() }
                Way(ids, lat, lon, maxspeed, tracks)
            }
            val np = i.readInt()
            val points = List(np) { OpPoint(i.readUTF(), i.readDouble(), i.readDouble(), i.readUTF()) }
            Parsed(ways, points)
        }

    companion object {
        private const val CACHE_VERSION = 4

        /**
         * Via larga e métrica em serviço (sem ramais de serviço, feixes e resguardos), só dentro de
         * Portugal continental: a área administrativa de Portugal exclui Espanha (Tui, Badajoz…).
         * Inclui as diagonais entre vias (crossover): sem elas, numa via dupla cada sentido fica isolado
         * e o caminho mais curto pode ir dar a volta a Lisboa (ex.: 95205 Entroncamento → Vilar Formoso).
         */
        private val QUERY = """
            [out:json][timeout:150];
            area["ISO3166-1"="PT"]["admin_level"="2"]->.pt;
            (
              way["railway"="rail"][!"service"](area.pt)(36.8,-9.6,42.2,-6.15);
              way["railway"="narrow_gauge"][!"service"](area.pt)(36.8,-9.6,42.2,-6.15);
              way["railway"~"^(rail|narrow_gauge)$"]["service"="crossover"](area.pt)(36.8,-9.6,42.2,-6.15);
              node["railway"~"^(station|halt|service_station)$"]["name"]["station"!~"subway|light_rail|monorail|funicular|tram"](area.pt)(36.8,-9.6,42.2,-6.15);
            );
            out body geom;
        """.trimIndent()

        private val ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        )
    }
}

/** Grafo da rede: nós = pontos OSM, arestas = troços de via (em metros). */
class RailGraph private constructor(
    val lat: DoubleArray,
    val lon: DoubleArray,
    private val adjStart: IntArray,
    private val adjTo: IntArray,
    private val adjW: FloatArray,
    /** Linhas para desenhar: cada FloatArray = [lat0, lon0, lat1, lon1, …]. */
    val lines: List<FloatArray>,
    /** Velocidade máxima (km/h) e n.º de vias de cada linha de [lines] (0 = desconhecido). */
    val lineMaxspeed: IntArray,
    val lineTracks: IntArray,
    /** N.º de vias em cada nó (máximo das vias que lá passam). */
    private val nodeTracks: IntArray,
    /** Estações, apeadeiros e estações técnicas (OSM). */
    val points: List<OpPoint>,
) {
    private val grid = HashMap<Long, IntArray>()

    init {
        val tmp = HashMap<Long, ArrayList<Int>>()
        for (i in lat.indices) tmp.getOrPut(cell(lat[i], lon[i])) { ArrayList(4) }.add(i)
        tmp.forEach { (k, v) -> grid[k] = v.toIntArray() }
    }

    val size: Int get() = lat.size

    private val byName: Map<String, OpPoint> by lazy { points.associateBy { nameKey(it.name) } }

    /**
     * Ponto do OSM com este nome (para paragens que não estão na lista de estações de passageiros,
     * como terminais de mercadorias, bifurcações e estações técnicas).
     */
    fun pointNamed(name: String?): LatLon? {
        val k = nameKey(name ?: return null)
        if (k.length < 3) return null
        val p = byName[k] ?: byName[k.removePrefix("bif ").removePrefix("bifurcacao ")]
            ?: points.firstOrNull { nameKey(it.name).let { n -> n.startsWith(k) || k.startsWith(n) && n.length >= 5 } }
        return p?.let { LatLon(it.lat, it.lon) }
    }

    private fun nameKey(s: String): String {
        val n = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return n.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    /** Rede ligada de cada nó (ex.: a via métrica do Vouga não está ligada à via larga). */
    private val component: IntArray by lazy {
        val comp = IntArray(size) { -1 }
        val stack = ArrayDeque<Int>()
        var c = 0
        for (s in 0 until size) {
            if (comp[s] >= 0) continue
            comp[s] = c
            stack.addLast(s)
            while (stack.isNotEmpty()) {
                val u = stack.removeLast()
                for (e in adjStart[u] until adjStart[u + 1]) {
                    val v = adjTo[e]
                    if (comp[v] < 0) { comp[v] = c; stack.addLast(v) }
                }
            }
            c++
        }
        comp
    }

    /** Nó mais próximo (até [maxMeters]); com [sameNetworkAs], só da mesma rede ligada que esse nó. */
    fun nearest(p: LatLon, maxMeters: Double = 1_500.0, sameNetworkAs: Int? = null): Int? {
        val cy = floor(p.lat / CELL).toLong()
        val cx = floor(p.lon / CELL).toLong()
        val want = sameNetworkAs?.let { component[it] }
        var best = -1
        var bestD = maxMeters
        for (dy in -1L..1L) for (dx in -1L..1L) {
            grid[key(cy + dy, cx + dx)]?.forEach { i ->
                if (want != null && component[i] != want) return@forEach
                val d = distance(p.lat, p.lon, lat[i], lon[i])
                if (d < bestD) { bestD = d; best = i }
            }
        }
        return best.takeIf { it >= 0 }
    }

    /**
     * Nós de partida e chegada para ir de [a] a [b] pela via. Numa estação com duas redes (Aveiro:
     * via larga e via métrica do Vouga) o nó mais próximo pode ficar na rede que não chega a [b]:
     * nesse caso usa-se, numa das pontas, o nó mais próximo da mesma rede da outra (o mais perto da estação).
     */
    fun endpoints(a: LatLon, b: LatLon, maxMeters: Double = 1_500.0): Pair<Int, Int>? {
        val na = nearest(a, maxMeters) ?: return null
        val nb = nearest(b, maxMeters) ?: return null
        if (component[na] == component[nb]) return na to nb
        val nb2 = nearest(b, maxMeters, sameNetworkAs = na)
        val na2 = nearest(a, maxMeters, sameNetworkAs = nb)
        val db = nb2?.let { distance(b.lat, b.lon, lat[it], lon[it]) } ?: Double.MAX_VALUE
        val da = na2?.let { distance(a.lat, a.lon, lat[it], lon[it]) } ?: Double.MAX_VALUE
        return when {
            na2 != null && da <= db -> na2 to nb
            nb2 != null -> na to nb2
            else -> na to nb
        }
    }

    /** Caminho mais curto pela via (A*). */
    fun path(from: Int, to: Int, maxExpanded: Int = 400_000): IntArray? {
        if (from == to) return intArrayOf(from)
        val g = HashMap<Int, Double>()
        val prev = HashMap<Int, Int>()
        val open = PriorityQueue<DoubleArray>(compareBy { it[0] })
        g[from] = 0.0
        open.add(doubleArrayOf(h(from, to), from.toDouble()))
        var expanded = 0
        val closed = HashSet<Int>()
        while (open.isNotEmpty()) {
            val cur = open.poll()!![1].toInt()
            if (cur == to) break
            if (!closed.add(cur)) continue
            if (++expanded > maxExpanded) return null
            val gc = g[cur] ?: continue
            for (e in adjStart[cur] until adjStart[cur + 1]) {
                val nb = adjTo[e]
                val ng = gc + adjW[e]
                if (ng < (g[nb] ?: Double.MAX_VALUE)) {
                    g[nb] = ng
                    prev[nb] = cur
                    open.add(doubleArrayOf(ng + h(nb, to), nb.toDouble()))
                }
            }
        }
        if (!prev.containsKey(to)) return null
        val out = ArrayList<Int>()
        var c = to
        out.add(c)
        while (c != from) { c = prev[c] ?: return null; out.add(c) }
        out.reverse()
        return out.toIntArray()
    }

    /** N.º de vias no ponto da rede mais próximo de [p] (0 = desconhecido). */
    fun tracksAt(p: LatLon): Int = nearest(p, 400.0)?.let { nodeTracks[it] } ?: 0

    fun pathLength(p: IntArray): Double {
        var d = 0.0
        for (i in 1 until p.size) d += distance(lat[p[i - 1]], lon[p[i - 1]], lat[p[i]], lon[p[i]])
        return d
    }

    private fun h(a: Int, b: Int) = distance(lat[a], lon[a], lat[b], lon[b])

    companion object {
        private const val CELL = 0.02

        private fun key(cy: Long, cx: Long) = cy * 100_000L + cx
        private fun cell(la: Double, lo: Double) = key(floor(la / CELL).toLong(), floor(lo / CELL).toLong())

        fun distance(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
            val r = 6_371_000.0
            val p1 = Math.toRadians(la1)
            val p2 = Math.toRadians(la2)
            val dp = p2 - p1
            val dl = Math.toRadians(lo2 - lo1)
            val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
            return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }

        /**
         * N.º de vias de cada troço. No OSM cada via costuma ser desenhada à parte (sem "tracks"),
         * por isso conta-se pela geometria: quantas outras vias correm paralelas a menos de ~22 m.
         * Usa a etiqueta "tracks" quando é maior. Resultado: 1, 2, 3, 4… (0 = desconhecido).
         */
        fun estimateTracks(ways: List<RailNetwork.Way>): IntArray {
            val cell = 0.001 // ~110 m
            fun key(la: Double, lo: Double): Long = (Math.floor(la / cell).toLong() shl 32) xor (Math.floor(lo / cell).toLong() and 0xffffffffL)
            // Segmentos: (via, índice do 1.º ponto)
            val segWay = ArrayList<Int>()
            val segK = ArrayList<Int>()
            val grid = HashMap<Long, MutableList<Int>>()
            ways.forEachIndexed { wi, w ->
                for (k in 0 until w.ids.size - 1) {
                    val s = segWay.size
                    segWay.add(wi); segK.add(k)
                    val la1 = w.lat[k].toDouble(); val lo1 = w.lon[k].toDouble()
                    val la2 = w.lat[k + 1].toDouble(); val lo2 = w.lon[k + 1].toDouble()
                    val len = distance(la1, lo1, la2, lo2)
                    val steps = (len / 40).toInt().coerceIn(1, 400)
                    var last = Long.MIN_VALUE
                    for (j in 0..steps) {
                        val f = j.toDouble() / steps
                        val kk = key(la1 + (la2 - la1) * f, lo1 + (lo2 - lo1) * f)
                        if (kk != last) { grid.getOrPut(kk) { ArrayList(4) }.add(s); last = kk }
                    }
                }
            }
            val mLat = 110_540.0
            fun mLon(la: Double) = 111_320.0 * cos(Math.toRadians(la))
            // Comprimento de cada via: as muito curtas são quase sempre resguardos/linhas de estação
            // e não devem transformar uma via única em dupla.
            val wayLen = DoubleArray(ways.size) { wi ->
                val w = ways[wi]
                var l = 0.0
                for (k in 0 until w.ids.size - 1) l += distance(w.lat[k].toDouble(), w.lon[k].toDouble(), w.lat[k + 1].toDouble(), w.lon[k + 1].toDouble())
                l
            }
            val out = IntArray(ways.size)
            ways.forEachIndexed { wi, w ->
                val nSeg = w.ids.size - 1
                if (nSeg < 1) { out[wi] = w.tracks; return@forEachIndexed }
                val samples = (0 until 12).map { (it * nSeg) / 12 }.distinct()
                val counts = ArrayList<Int>()
                for (k in samples) {
                    val la1 = w.lat[k].toDouble(); val lo1 = w.lon[k].toDouble()
                    val la2 = w.lat[k + 1].toDouble(); val lo2 = w.lon[k + 1].toDouble()
                    val ml = mLon(la1)
                    val dx = (lo2 - lo1) * ml; val dy = (la2 - la1) * mLat
                    if (dx * dx + dy * dy < 25.0) continue // segmento muito curto
                    val ang = atan2(dy, dx)
                    val pla = (la1 + la2) / 2; val plo = (lo1 + lo2) / 2
                    val others = HashSet<Int>()
                    val ci = Math.floor(pla / cell).toLong(); val cj = Math.floor(plo / cell).toLong()
                    for (a in -1L..1L) for (b in -1L..1L) {
                        val kk = ((ci + a) shl 32) xor ((cj + b) and 0xffffffffL)
                        grid[kk]?.forEach { s ->
                            val ow = segWay[s]
                            if (ow == wi || ow in others) return@forEach
                            val o = ways[ow]; val ok = segK[s]
                            if (wayLen[ow] < 600 && o.tracks <= 1) return@forEach
                            val ax = (o.lon[ok] - plo) * ml; val ay = (o.lat[ok] - pla) * mLat
                            val bx = (o.lon[ok + 1] - plo) * ml; val by = (o.lat[ok + 1] - pla) * mLat
                            val sx = bx - ax; val sy = by - ay
                            val l2 = sx * sx + sy * sy
                            if (l2 < 1.0) return@forEach
                            // Paralela (±20°)
                            var dAng = abs(atan2(sy, sx) - ang) % Math.PI
                            if (dAng > Math.PI / 2) dAng = Math.PI - dAng
                            if (dAng > Math.toRadians(20.0)) return@forEach
                            // Projeção dentro do segmento (exclui a continuação da mesma via) e a < 14 m
                            // (entre-eixos típico 4–6 m; linhas vizinhas diferentes ficam mais afastadas).
                            val t = (-(ax * sx + ay * sy)) / l2
                            if (t <= 0.02 || t >= 0.98) return@forEach
                            val px = ax + t * sx; val py = ay + t * sy
                            if (px * px + py * py < 14.0 * 14.0) others.add(ow)
                        }
                    }
                    // Uma via paralela com "tracks=2" conta como duas.
                    counts.add(1 + others.sumOf { ways[it].tracks.coerceAtLeast(1) })
                }
                val geo = if (counts.isEmpty()) 0 else counts.sorted()[counts.size / 2]
                out[wi] = maxOf(geo, w.tracks).coerceAtMost(8)
            }
            return out
        }

        fun build(ways: List<RailNetwork.Way>, points: List<OpPoint> = emptyList()): RailGraph {
            val index = HashMap<Long, Int>(ways.sumOf { it.ids.size })
            val lats = ArrayList<Double>()
            val lons = ArrayList<Double>()
            fun idx(id: Long, la: Float, lo: Float): Int = index.getOrPut(id) {
                lats.add(la.toDouble()); lons.add(lo.toDouble()); lats.size - 1
            }
            val edgesA = ArrayList<Int>()
            val edgesB = ArrayList<Int>()
            val lines = ArrayList<FloatArray>(ways.size)
            val nodeTracksList = ArrayList<Int>()
            val effTracks = estimateTracks(ways)
            ways.forEachIndexed { wi, w ->
                var prevIdx = -1
                val line = FloatArray(w.ids.size * 2)
                for (k in w.ids.indices) {
                    val i = idx(w.ids[k], w.lat[k], w.lon[k])
                    while (nodeTracksList.size <= i) nodeTracksList.add(0)
                    if (effTracks[wi] > nodeTracksList[i]) nodeTracksList[i] = effTracks[wi]
                    if (prevIdx >= 0 && prevIdx != i) { edgesA.add(prevIdx); edgesB.add(i) }
                    prevIdx = i
                    line[2 * k] = w.lat[k]; line[2 * k + 1] = w.lon[k]
                }
                lines.add(line)
            }
            val n = lats.size
            val lat = lats.toDoubleArray()
            val lon = lons.toDoubleArray()
            val deg = IntArray(n + 1)
            for (e in edgesA.indices) { deg[edgesA[e]]++; deg[edgesB[e]]++ }
            val start = IntArray(n + 1)
            for (i in 0 until n) start[i + 1] = start[i] + deg[i]
            val fill = start.copyOf()
            val to = IntArray(start[n])
            val w = FloatArray(start[n])
            for (e in edgesA.indices) {
                val a = edgesA[e]; val b = edgesB[e]
                val d = distance(lat[a], lon[a], lat[b], lon[b]).toFloat()
                to[fill[a]] = b; w[fill[a]] = d; fill[a]++
                to[fill[b]] = a; w[fill[b]] = d; fill[b]++
            }
            while (nodeTracksList.size < n) nodeTracksList.add(0)
            return RailGraph(
                lat, lon, start, to, w, lines,
                IntArray(ways.size) { ways[it].maxspeed },
                effTracks,
                nodeTracksList.toIntArray(),
                points,
            )
        }
    }
}

/** Encaminhamento de um comboio pela rede + estações sem paragem. */
object TrainRouter {
    /** Paragem do comboio, com as linhas (ids do comboios.live) a que a estação pertence. */
    /** [approx]: ponto encontrado pelo nome (não pelo código), pode ser outra estação com nome parecido. */
    data class Stop(val code: String?, val point: LatLon?, val railways: List<String> = emptyList(), val approx: Boolean = false)

    /**
     * Pontos encontrados pelo nome que obrigam a um desvio absurdo (ex.: Entroncamento → "ponto perto de
     * Lisboa" → Vilar Formoso) ficam sem posição: o percurso segue direto entre as paragens vizinhas.
     */
    fun dropDetours(stops: List<Stop>): List<Stop> {
        fun km(a: LatLon, b: LatLon) = RailGraph.distance(a.lat, a.lon, b.lat, b.lon) / 1000
        return stops.mapIndexed { i, s ->
            val p = s.point ?: return@mapIndexed s
            if (!s.approx) return@mapIndexed s
            val prev = (i - 1 downTo 0).firstNotNullOfOrNull { stops[it].point }
            val next = (i + 1 until stops.size).firstNotNullOfOrNull { stops[it].point }
            if (prev != null && next != null && km(prev, p) + km(p, next) > 1.3 * km(prev, next) + 15) s.copy(point = null) else s
        }
    }
    data class StationPoint(val code: String, val name: String, val point: LatLon, val railways: List<String> = emptyList())

    /** Percurso pela rede OSM (A* entre paragens). */
    fun route(graph: RailGraph?, allStops: List<Stop>, stations: List<StationPoint>): TrainPath {
        val stops = dropDetours(allStops)
        val segments = ArrayList<List<LatLon>>()
        val passing = HashMap<Int, List<PassingStation>>()
        val unrouted = HashSet<Int>()
        var routed = 0
        val candidates = candidatesWithOsm(stations, graph)
        val stopCodes = stops.mapNotNull { it.code?.let(::normCode) }.toSet()
        for (i in 0 until stops.size - 1) {
            val a = stops[i].point
            // Paragens sem coordenadas (ex.: pontos de mercadorias): o troço que começa na última
            // paragem conhecida vai pela via até à seguinte conhecida; os do meio ficam vazios.
            if (a == null) { segments.add(emptyList()); continue }
            val b = stops[i + 1].point ?: (i + 2 until stops.size).firstNotNullOfOrNull { stops[it].point }
            if (b == null) { segments.add(listOf(a)); continue }
            val path = graph?.let { g ->
                val ends = g.endpoints(a, b)
                val na = ends?.first
                val nb = ends?.second
                // Troços longos (mercadorias com poucas paragens): procura mais longe antes de desistir.
                val km = RailGraph.distance(a.lat, a.lon, b.lat, b.lon) / 1000
                val budget = if (km > 60) 2_500_000 else 400_000
                if (na == null || nb == null) null else g.path(na, nb, budget)?.takeIf { p ->
                    // Rejeita só desvios absurdos (rede incompleta): > 10× a linha reta. Há percursos reais
                    // de ~7× (Barreiro → Lisboa pela Ponte 25 de Abril, invertendo no Pinhal Novo).
                    g.pathLength(p) < 10.0 * RailGraph.distance(a.lat, a.lon, b.lat, b.lon) + 2_000
                }
            }
            if (graph != null && path != null && path.size >= 2) {
                routed++
                val pts = ArrayList<LatLon>(path.size + 2)
                pts.add(a)
                path.forEach { pts.add(LatLon(graph.lat[it], graph.lon[it])) }
                pts.add(b)
                segments.add(pts)
                val between = stationsAlong(pts, candidates, stopCodes, lineFilter(stops[i], stops[i + 1]))
                if (between.isNotEmpty()) passing[i] = between
            } else {
                unrouted += i
                segments.add(listOf(a, b))
            }
        }
        return TrainPath(segments, passing, routed, unrouted)
    }

    /**
     * Percurso a partir do traçado oficial do GTFS (shape): corta-o em troços entre paragens
     * consecutivas, avançando sempre (o traçado pode passar duas vezes perto do mesmo sítio).
     */
    fun fromShape(shape: List<LatLon>, stops: List<Stop>, stations: List<StationPoint>, graph: RailGraph?): TrainPath? {
        if (shape.size < 2 || stops.size < 2) return null
        if (stops.first().point == null || stops.last().point == null) return null
        val idx = IntArray(stops.size)
        var from = 0
        var located = 0
        for (i in stops.indices) {
            // Paragem sem coordenadas: fica no mesmo ponto do traçado que a anterior.
            val p = stops[i].point ?: run { idx[i] = from; null } ?: continue
            var best = -1
            var bestD = Double.MAX_VALUE
            var k = from
            while (k < shape.size) {
                val d = RailGraph.distance(p.lat, p.lon, shape[k].lat, shape[k].lon)
                if (d < bestD) { bestD = d; best = k }
                // Primeiro mínimo local suficientemente perto: é esta passagem.
                if (bestD < 150 && d > bestD + 400) break
                k++
            }
            if (best >= 0 && bestD <= 3_000) { idx[i] = best; from = best; located++ } else idx[i] = from
        }
        if (located < stops.size / 2 + 1) return null
        val candidates = candidatesWithOsm(stations, graph)
        val stopCodes = stops.mapNotNull { it.code?.let(::normCode) }.toSet()
        val segments = ArrayList<List<LatLon>>()
        val passing = HashMap<Int, List<PassingStation>>()
        for (i in 0 until stops.size - 1) {
            val pts = ArrayList<LatLon>()
            stops[i].point?.let(pts::add)
            for (k in idx[i]..idx[i + 1]) pts.add(shape[k])
            stops[i + 1].point?.let(pts::add)
            segments.add(pts)
            val between = stationsAlong(pts, candidates, stopCodes, lineFilter(stops[i], stops[i + 1]))
            if (between.isNotEmpty()) passing[i] = between
        }
        return TrainPath(segments, passing, segments.count { it.size > 2 })
    }

    private class Candidate(
        val code: String,
        val name: String,
        val point: LatLon,
        val railways: List<String>,
        /** Tipo segundo o OSM ("station", "halt", "service_station"), se conhecido. */
        val kind: String?,
        /** Só existe no OSM (não é uma estação do comboios.live). */
        val fromOsm: Boolean,
    )

    /** Estações do comboios.live + pontos do OSM que não estejam já na lista (ex.: estações técnicas). */
    private fun candidatesWithOsm(stations: List<StationPoint>, graph: RailGraph?): List<Candidate> {
        val pts = graph?.points.orEmpty()
        fun nearestKind(p: LatLon): String? =
            pts.filter { abs(it.lat - p.lat) < 0.005 && abs(it.lon - p.lon) < 0.005 }
                .minByOrNull { RailGraph.distance(it.lat, it.lon, p.lat, p.lon) }
                ?.takeIf { RailGraph.distance(it.lat, it.lon, p.lat, p.lon) < 300 }?.kind
        val base = stations.map { Candidate(it.code, it.name, it.point, it.railways, nearestKind(it.point), false) }
        val osm = pts.filter { op ->
            stations.none { abs(it.point.lat - op.lat) < 0.01 && abs(it.point.lon - op.lon) < 0.01 &&
                RailGraph.distance(it.point.lat, it.point.lon, op.lat, op.lon) < 400 }
        }.map { Candidate("osm:${it.name}", it.name, LatLon(it.lat, it.lon), emptyList(), it.kind, true) }
        return base + osm
    }

    /**
     * Linhas aceitáveis para uma estação sem paragem entre [a] e [b]: as que as duas paragens têm.
     * Ex.: entre Espinho (Linha do Norte, "8") e Ovar ("8"), Espinho-Vouga ("16") fica de fora.
     * Vazio = sem informação (não filtra).
     */
    private fun lineFilter(a: Stop, b: Stop): Set<String> {
        val ra = a.railways.toSet()
        val rb = b.railways.toSet()
        return when {
            ra.isEmpty() && rb.isEmpty() -> emptySet()
            ra.isEmpty() -> rb
            rb.isEmpty() -> ra
            else -> (ra intersect rb).ifEmpty { ra + rb }
        }
    }

    private fun normCode(c: String): String {
        val p = c.split('-')
        return if (p.size == 2) "${p[0].toLongOrNull() ?: p[0]}-${p[1].toLongOrNull() ?: p[1]}" else c
    }

    /** Estações perto do percurso (que não são paragens e são da mesma linha), por ordem de passagem. */
    private fun stationsAlong(
        pts: List<LatLon>,
        stations: List<Candidate>,
        stopCodes: Set<String>,
        lines: Set<String>,
    ): List<PassingStation> {
        if (pts.size < 3) return emptyList()
        val minLat = pts.minOf { it.lat } - 0.01
        val maxLat = pts.maxOf { it.lat } + 0.01
        val minLon = pts.minOf { it.lon } - 0.01
        val maxLon = pts.maxOf { it.lon } + 0.01
        val candidates = stations.filter {
            it.point.lat in minLat..maxLat && it.point.lon in minLon..maxLon && normCode(it.code) !in stopCodes &&
                (lines.isEmpty() || it.railways.isEmpty() || it.railways.any { r -> r in lines })
        }
        val hits = ArrayList<Pair<Int, PassingStation>>()
        candidates.forEach { s ->
            var bestI = -1
            // Pontos do OSM ficam em cima da via: tolerância menor (evita estações de linhas vizinhas).
            var bestD = if (s.fromOsm) 90.0 else 180.0
            // Ignora as pontas (estações de partida/chegada do troço).
            for (k in 1 until pts.size - 1) {
                val d = RailGraph.distance(s.point.lat, s.point.lon, pts[k].lat, pts[k].lon)
                if (d < bestD) { bestD = d; bestI = k }
            }
            if (bestI > 0) hits.add(
                bestI to PassingStation(
                    code = s.code, name = s.name, index = bestI, point = s.point,
                    passengerless = s.fromOsm && s.kind == "service_station",
                    canCross = s.kind != "halt",
                )
            )
        }
        return hits.sortedBy { it.first }.map { it.second }.distinctBy { it.name }
    }
}


/** Contorno simplificado de Portugal continental (lat, lon), para recortar a rede ferroviária. */
object Portugal {
    val OUTLINE: List<Pair<Double, Double>> = listOf(
        41.87 to -8.90, 42.04 to -8.66, 42.10 to -8.40, 42.15 to -8.20, 41.90 to -8.08, 41.86 to -7.92,
        41.95 to -7.40, 41.93 to -6.95, 41.99 to -6.55, 41.68 to -6.30, 41.57 to -6.20, 41.03 to -6.78,
        40.60 to -6.835, 40.25 to -6.86, 39.85 to -6.98, 39.66 to -7.53, 39.46 to -7.29, 39.20 to -7.20,
        38.95 to -7.04, 38.85 to -7.035, 38.60 to -7.27, 38.20 to -6.98, 37.90 to -7.27, 37.55 to -7.52,
        37.17 to -7.40, 36.90 to -7.90, 36.95 to -9.05, 38.00 to -9.10, 38.70 to -9.60, 39.70 to -9.20,
        40.80 to -8.75, 41.87 to -8.90,
    )

    fun contains(lat: Double, lon: Double): Boolean {
        var inside = false
        var j = OUTLINE.size - 1
        for (i in OUTLINE.indices) {
            val (yi, xi) = OUTLINE[i]
            val (yj, xj) = OUTLINE[j]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }
}
