package pt.carril.app.ui.navigation

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Pedido para mostrar um separador do ecrã principal (e, no mapa, focar um comboio). */
data class TabRequest(val tab: Int, val train: Int?, val focus: Pair<Double, Double>? = null, val id: Long = System.nanoTime())

/** Separadores do ecrã principal, pela ordem da barra. */
object Tabs {
    const val HOME = 0
    const val PUNCTUALITY = 1
    const val MAP = 2
    const val TRIPS = 3
    const val MORE = 4
}

object MainTabs {
    private val _request = MutableStateFlow<TabRequest?>(null)
    val request: StateFlow<TabRequest?> = _request.asStateFlow()
    fun select(tab: Int, train: Int? = null, focus: Pair<Double, Double>? = null) { _request.value = TabRequest(tab, train, focus) }
    fun consume(r: TabRequest) { if (_request.value == r) _request.value = null }
}

/** Tocar no separador que já está aberto: o ecrã volta ao topo. */
object TabReselect {
    private val _events = kotlinx.coroutines.flow.MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val events: kotlinx.coroutines.flow.SharedFlow<Int> = _events
    fun emit(tab: Int) { _events.tryEmit(tab) }
}

/** Pedidos de navegação vindos de notificações e widgets. */
object DeepLinks {
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()
    fun open(route: String) { _pending.value = route }
    fun consume() { _pending.value = null }
}

enum class TrainListMode(val title: String) {
    ALL("Comboios"),
    RUNNING("Em circulação"),
    CANCELED("Comboios suprimidos"),
    SPECIAL("Comboios especiais"),
    DELAYED("Comboios atrasados"),
}

object Routes {
    const val MAIN = "main"
    const val HOME = "home"
    const val MAP = "map?train={train}"
    const val MORE = "more"

    const val TRAIN = "train/{number}?date={date}"
    const val STATION = "station/{code}"
    const val TRAINS = "trains/{mode}"
    const val OCCURRENCES = "occurrences"
    const val ROLLING_STOCK = "rollingstock"
    const val UNIT = "unit/{unit}"
    const val SHARED = "shared/{id}"
    const val FAVORITES = "favorites"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val PRIVACY = "privacy"
    const val NOTIFICATIONS = "notifications"
    const val TERMS = "terms"
    /** "A minha viagem" (igual a MyTripService.ROUTE). */
    const val MYTRIP = "mytrip"
    const val TRIP_STATS = "trip_stats"
    const val CONTACT = "contact"
    const val ALERTS = "alerts"
    const val RELIABILITY = "reliability"
    const val RELIABILITY_ROUTES = "reliability/routes"
    const val JOURNEYS = "journeys?from={from}&to={to}&date={date}&time={time}"
    const val JOURNEY = "journey?key={key}"
    const val SAVED_JOURNEYS = "journeys/saved"
    const val JOURNEY_SETTINGS = "journeys/settings"
    const val RELIABILITY_ROUTE = "reliability/route?a={a}&b={b}&name={name}"

    fun map(train: Int? = null) = if (train == null) "map" else "map?train=$train"
    fun train(number: Int, date: String? = null) = "train/$number" + (date?.let { "?date=$it" } ?: "")
    fun station(code: String) = "station/${Uri.encode(code)}"
    fun trains(mode: TrainListMode) = "trains/${mode.name}"
    /** [time] em minutos desde a meia-noite, ou nulo = agora. */
    fun journeys(from: String, to: String, date: String, time: Int?) =
        "journeys?from=${Uri.encode(from)}&to=${Uri.encode(to)}&date=$date&time=${time ?: -1}"
    fun journey(key: String) = "journey?key=${Uri.encode(key)}"
    fun unit(unit: String) = "unit/${Uri.encode(unit)}"
    fun shared(id: String) = "shared/$id"
    val topLevel = setOf(MAIN)
}
