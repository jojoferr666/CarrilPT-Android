package pt.carril.app.follow

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import pt.carril.app.AppContainer
import pt.carril.app.Config
import pt.carril.app.data.model.ServiceCategory
import java.security.SecureRandom

/**
 * Partilhar "A minha viagem" em direto (11_partilha.sql): o serviço envia o estado a cada minuto;
 * quem tem o link vê-o na página web (docs/v/) ou na app. O código e o segredo ficam só neste telemóvel.
 */
object TripShare {
    data class Active(val id: String, val secret: String) {
        val link: String get() = "${Config.SHARE_URL}?id=$id"
    }

    private const val PREFS = "trip_share"
    private val _active = MutableStateFlow<Active?>(null)
    val active: StateFlow<Active?> = _active.asStateFlow()
    @Volatile private var lastSent = 0L
    private var loaded = false

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = p.getString("id", null)
        val secret = p.getString("secret", null)
        if (id != null && secret != null) _active.value = Active(id, secret)
    }

    fun active(context: Context): Active? { load(context); return _active.value }

    /** Começa a partilhar a viagem em curso; devolve o link (ou null se falhar o envio). */
    suspend fun start(context: Context, c: AppContainer, live: MyTripLive): String? {
        load(context)
        val a = _active.value ?: Active(random(12), random(32)).also { new ->
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("id", new.id).putString("secret", new.secret).apply()
            _active.value = new
        }
        lastSent = 0L
        return runCatching { c.supabase.shareUpsert(a.id, a.secret, payload(live, null, null), expires(live)); a.link }.getOrNull()
    }

    /** Chamado pelo serviço a cada atualização: envia no máximo uma vez por minuto. */
    fun push(context: Context, c: AppContainer, live: MyTripLive, lat: Double?, lon: Double?) {
        val a = active(context) ?: return
        val now = System.currentTimeMillis()
        if (now - lastSent < 60_000) return
        lastSent = now
        c.appScope.launch { runCatching { c.supabase.shareUpsert(a.id, a.secret, payload(live, lat, lon), expires(live)) } }
    }

    /** Para a partilha (o link passa a "viagem terminada"). */
    fun stop(context: Context, c: AppContainer) {
        val a = active(context) ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        _active.value = null
        c.appScope.launch { runCatching { c.supabase.shareStop(a.id, a.secret) } }
    }

    // Termina uma hora depois da chegada prevista ao destino.
    private fun expires(live: MyTripLive): Long = live.destEta + 3600

    /** Só o necessário para quem segue: comboio, paragens, atraso e chegada prevista. Sem nomes nem GPS do telemóvel. */
    internal fun payload(live: MyTripLive, lat: Double?, lon: Double?): JsonObject = buildJsonObject {
        put("v", 1)
        put("dest", live.destName)
        put("eta", live.destEta)
        live.delaySec?.let { put("delay", it) }
        put("waiting", live.waiting)
        put("cancelled", live.cancelled)
        put("leg", live.legIndex)
        live.position.atIndex?.let { live.stops.getOrNull(it) }?.let { put("at", it.name) }
        live.nextStop?.let { s -> putJsonObject("next") { put("name", s.name); s.time?.let { put("time", it) } } }
        if (lat != null && lon != null) putJsonObject("pos") { put("lat", lat); put("lon", lon) }
        put("legs", buildJsonArray {
            live.trip.legs.forEach { l ->
                add(buildJsonObject {
                    put("train", l.train)
                    put("cat", ServiceCategory.from(l.category).short)
                    put("from", l.stops.first().name)
                    put("to", l.stops.last().name)
                    (l.stops.first().dep ?: l.stops.first().arr)?.let { put("dep", it) }
                    (l.stops.last().arr ?: l.stops.last().dep)?.let { put("arr", it) }
                })
            }
        })
        put("updated", System.currentTimeMillis() / 1000)
    }

    private fun random(n: Int): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val r = SecureRandom()
        return (1..n).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }
}
