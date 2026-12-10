package pt.carril.app.ui.mytrip

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.GpsNotFixed
import androidx.compose.material.icons.outlined.GpsOff
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.carril.app.data.local.MyTrip
import pt.carril.app.data.local.TripRecord
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.rail.TripMath
import pt.carril.app.data.repo.clock
import pt.carril.app.follow.GpsState
import pt.carril.app.follow.MyTripLive
import pt.carril.app.follow.MyTripService
import pt.carril.app.follow.MyTripState
import pt.carril.app.ui.LocalAppContainer
import pt.carril.app.ui.components.FlatCard
import pt.carril.app.ui.components.InfoBanner
import pt.carril.app.ui.components.MessageState
import pt.carril.app.ui.components.ScreenScaffold
import pt.carril.app.ui.components.SectionHeader
import pt.carril.app.ui.components.ServiceBadge
import pt.carril.app.ui.navigation.AppNav
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import pt.carril.app.ui.navigation.Routes
import pt.carril.app.util.TimeUtils
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

// ---------- Começar ----------

/**
 * Começa "A minha viagem": pede as notificações e a localização (o modo usa sempre o GPS, com a
 * explicação mostrada antes) e abre o ecrã da viagem. Se a localização for recusada, segue sem GPS.
 */
class MyTripStarter(val start: (MyTrip) -> Unit)

@Composable
fun rememberMyTripStarter(nav: AppNav): MyTripStarter {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<MyTrip?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        pending?.let { MyTripState.start(context, it); nav.go(MyTripService.ROUTE) }
        pending = null
    }
    return MyTripStarter { trip ->
        fun missing(p: String) = ContextCompat.checkSelfPermission(context, p) != PackageManager.PERMISSION_GRANTED
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= 33 && missing(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
            if (missing(Manifest.permission.ACCESS_FINE_LOCATION)) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        if (perms.isEmpty()) {
            MyTripState.start(context, trip)
            nav.go(MyTripService.ROUTE)
        } else {
            pending = trip
            launcher.launch(perms.toTypedArray())
        }
    }
}

/** Texto curto antes de pedir a localização (aparece onde se começa a viagem). */
const val LOCATION_EXPLANATION =
    "Para confirmar que vais a bordo e acertar a posição entre estações, a app usa a localização do telemóvel " +
        "enquanto a viagem estiver ativa. A localização não sai do telemóvel e não fica guardada."

/**
 * "Estou neste comboio": escolher onde entraste e o destino. Sugere destinos das viagens guardadas
 * com este comboio, das estações favoritas no percurso e dos destinos que costumas escolher.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StartMyTripSheet(
    schedule: TrainSchedule,
    date: LocalDate,
    defaultFrom: Int,
    onDismiss: () -> Unit,
    onStart: (MyTrip) -> Unit,
) {
    val c = LocalAppContainer.current
    val data by c.local.data.collectAsStateWithLifecycle()
    val stops = schedule.stops
    var from by rememberSaveable { mutableStateOf(defaultFrom.coerceIn(0, (stops.lastIndex - 1).coerceAtLeast(0))) }
    var to by rememberSaveable { mutableStateOf<Int?>(null) }
    var pickFrom by rememberSaveable { mutableStateOf(false) }

    // Sugestões (sem repetir): viagens guardadas, favoritas no percurso, destinos habituais.
    val suggestions = remember(data, from) {
        fun idx(code: String?) = stops.indexOfFirst { TripMath.normCode(it.stationCode) == TripMath.normCode(code) }.takeIf { it > from }
        val saved = data.savedJourneys.flatMap { it.legs }.filter { it.train == schedule.trainNumber && it.serviceDate == date.toString() }
            .mapNotNull { idx(it.stops.last().code)?.let { i -> i to "Viagem guardada" } }
        val fav = data.favoriteStations.mapNotNull { code -> idx(code)?.let { i -> i to "Favorita" } }
        val usual = data.trips.groupingBy { it.toCode }.eachCount().entries.sortedByDescending { it.value }
            .mapNotNull { (code, n) -> idx(code)?.let { i -> i to "Já foste $n ${if (n == 1) "vez" else "vezes"}" } }
        (saved + fav + usual).distinctBy { it.first }.take(4)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Estou neste comboio", style = MaterialTheme.typography.titleLarge)
            Text(
                "${schedule.category.short} ${schedule.trainNumber} · ${TimeUtils.niceDate(date)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Entrei em ", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { pickFrom = !pickFrom }) { Text(stops.getOrNull(from)?.name ?: "—") }
            }
            if (pickFrom) {
                Column(Modifier.height(180.dp).verticalScroll(rememberScrollState())) {
                    stops.dropLast(1).forEachIndexed { i, st ->
                        StopChoice(st.name, st.scheduled, selected = i == from) { from = i; if ((to ?: 0) <= i) to = null; pickFrom = false }
                    }
                }
            }
            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Sugestões", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { (i, why) ->
                        FilterChip(selected = to == i, onClick = { to = i }, label = { Text("${stops[i].name} · $why", maxLines = 1) })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Destino", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.height(220.dp).verticalScroll(rememberScrollState())) {
                stops.forEachIndexed { i, st ->
                    if (i > from) StopChoice(st.name, st.scheduled, selected = i == to) { to = i }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(LOCATION_EXPLANATION, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val t = to ?: return@Button
                    onStart(MyTrip(listOf(MyTripState.legFromSchedule(schedule, date, from, t))))
                },
                enabled = to != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(to?.let { "Começar até ${stops[it].name}" } ?: "Escolhe o destino") }
        }
    }
}

@Composable
private fun StopChoice(name: String, time: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time ?: "--:--", Modifier.width(52.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

// ---------- Ecrã da viagem ----------

@Composable
fun MyTripScreen(nav: AppNav) {
    val live by MyTripState.live.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    val l = live
    ScreenScaffold(
        title = "A minha viagem",
        subtitle = l?.let { "${ServiceCategory.from(it.leg.category).short} ${it.leg.train} · ${it.destName}" },
        onBack = nav::back,
        actions = {
            if (l != null) IconButton(onClick = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText(l)), "Partilhar"))
            }) { Icon(Icons.Outlined.Share, "Partilhar") }
        },
    ) { padding ->
        if (l == null) {
            MessageState(
                Icons.Outlined.Train,
                "Nenhuma viagem ativa",
                modifier = Modifier.padding(padding),
                message = "Na página de um comboio, toca em \"Estou neste comboio\". Numa viagem guardada, toca em \"Começar viagem\".",
            )
            return@ScreenScaffold
        }
        val ref = LocalDate.parse(l.trip.legs.first().serviceDate)
        val delay = l.delaySec
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            if (l.offline) item {
                InfoBanner("Sem rede: a estimar pelo horário e pelo último atraso conhecido. Os avisos continuam.", icon = Icons.Outlined.CloudOff, modifier = Modifier.padding(bottom = 12.dp))
            }
            item {
                val next = l.nextStop
                Text(
                    when {
                        l.cancelled -> "Comboio suprimido"
                        l.waiting -> "À espera do ${ServiceCategory.from(l.leg.category).short} ${l.leg.train} em"
                        l.position.atIndex != null -> "Parado em"
                        next != null && l.position.passedIndex < 0 -> "Parte de"
                        else -> "Próxima paragem"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    (l.position.atIndex?.let { l.stops[it] } ?: next)?.name ?: l.destName,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (l.trip.legs.size > 1) Text(
                    "Troço ${l.legIndex + 1} de ${l.trip.legs.size} · até ${l.stops.last().name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Até ${l.destName}", "${l.minutesToDest} min", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    val (txt, col) = when {
                        delay == null -> "—" to MaterialTheme.colorScheme.onSurface
                        delay <= 60 -> "A horas" to MaterialTheme.colorScheme.onSurface
                        else -> (TimeUtils.formatDelaySeconds(delay) ?: "—") to (pt.carril.app.ui.theme.delayTint(delay) ?: MaterialTheme.colorScheme.onSurface)
                    }
                    Tile("Atraso", txt, col, Modifier.weight(1f))
                    l.arrivalPlatform?.let { Tile("Linha à chegada", it, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(10.dp))
                GpsLine(l.gps)
                // Próximo transbordo: como correu nos últimos 90 dias.
                l.trip.legs.getOrNull(l.legIndex + 1)?.let { nextLeg ->
                    pt.carril.app.ui.journey.OddsText(
                        pt.carril.app.ui.journey.rememberTransferOdds(l.leg, nextLeg, pt.carril.app.ui.LocalSettings.current.minTransferMin),
                        "Transbordo em ${l.leg.stops.last().name} correu bem",
                        Modifier.padding(top = 6.dp),
                    )
                }
                l.risk?.let { r ->
                    Spacer(Modifier.height(10.dp))
                    Surface(color = SmallDelay.copy(alpha = 0.16f), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.WarningAmber, null, tint = SmallDelay, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(r, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            item { SectionHeader("Paragens", caption = "Horas previstas com o atraso atual") }
            itemsIndexed(l.stops) { i, st ->
                val passed = i <= l.position.passedIndex && l.position.atIndex != i
                val current = i == (l.position.atIndex ?: l.position.nextIndex)
                val t = (st.arr ?: st.dep)?.let { clock(it + (delay ?: 0).coerceAtLeast(0), ref) } ?: "--:--"
                StopLine(t, st.name, passed, current, first = i == 0, last = i == l.stops.lastIndex, platform = if (i == l.stops.lastIndex) l.arrivalPlatform else null)
            }
            item {
                Spacer(Modifier.height(20.dp))
                // Confirmação manual (A2): passa à frente da estimativa da app.
                if (l.waiting) {
                    val first = l.leg.stops.first()
                    val dep = (first.dep ?: first.arr)?.let { clock(it + (l.delaySec ?: 0).coerceAtLeast(0), ref) }
                    Text(
                        "Sai às ${dep ?: "--:--"}" + (first.platform?.let { " da linha $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.Button(onClick = { MyTripState.boarded(context) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Entrei no ${ServiceCategory.from(l.leg.category).short} ${l.leg.train}")
                    }
                } else {
                    androidx.compose.material3.FilledTonalButton(onClick = { MyTripState.leftTrain(context) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Saí do comboio")
                    }
                }
                Spacer(Modifier.height(8.dp))
                ShareLiveButtons(l)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { confirmEnd = true }, modifier = Modifier.fillMaxWidth()) { Text("Parar viagem") }
            }
        }
    }
    if (confirmEnd) AlertDialog(
        onDismissRequest = { confirmEnd = false },
        title = { Text("Parar a viagem?") },
        text = { Text("Os avisos param. O que já fizeste fica no histórico das tuas viagens.") },
        confirmButton = { TextButton(onClick = { confirmEnd = false; MyTripState.stop(context); nav.back() }) { Text("Parar") } },
        dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Continuar") } },
    )
}

/** Partilhar a viagem em direto: link que abre no browser (iPhone, PC…) ou na app. */
@Composable
private fun ShareLiveButtons(l: MyTripLive) {
    val context = LocalContext.current
    val c = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val active by pt.carril.app.follow.TripShare.active.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { pt.carril.app.follow.TripShare.active(context) }
    var busy by remember { mutableStateOf(false) }
    fun send(link: String) {
        val text = "Segue a minha viagem em direto (até ${l.destName}): $link"
        context.startActivity(
            android.content.Intent.createChooser(
                android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text),
                "Partilhar viagem",
            ),
        )
    }
    val a = active
    if (a == null) {
        OutlinedButton(
            onClick = {
                busy = true
                scope.launch {
                    val link = pt.carril.app.follow.TripShare.start(context, c, l)
                    busy = false
                    if (link != null) send(link)
                    else android.widget.Toast.makeText(context, "Não foi possível partilhar. Verifica a ligação.", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "A preparar o link…" else "Partilhar em direto") }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { send(a.link) }, modifier = Modifier.weight(1f)) { Text("Enviar link") }
            OutlinedButton(onClick = { pt.carril.app.follow.TripShare.stop(context, c) }, modifier = Modifier.weight(1f)) { Text("Parar partilha") }
        }
        Text(
            "A partilha termina sozinha uma hora depois da chegada. Mostra o comboio, não a tua localização.",
            Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Tile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.headlineSmall, color = color, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun GpsLine(gps: GpsState) {
    val (icon, text) = when (gps) {
        GpsState.ON_BOARD -> Icons.Outlined.GpsFixed to "A bordo, confirmado pelo GPS"
        GpsState.NOT_ON_BOARD -> Icons.Outlined.GpsNotFixed to "O GPS diz que não estás perto deste comboio"
        GpsState.SEARCHING -> Icons.Outlined.GpsNotFixed to "GPS à procura (nos túneis segue pelo comboio e pelo horário)"
        GpsState.DENIED -> Icons.Outlined.GpsOff to "Sem acesso à localização: segue pelo comboio e pelo horário"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (gps == GpsState.ON_BOARD) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Linha de paragem ligada às outras por uma linha contínua (como na página do comboio). */
@Composable
private fun StopLine(time: String, name: String, passed: Boolean, current: Boolean, first: Boolean, last: Boolean, platform: String?) {
    val line = MaterialTheme.colorScheme.primary
    val dim = if (passed) 0.5f else 1f
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Text(time, Modifier.width(52.dp).padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim), fontWeight = if (current) FontWeight.Medium else FontWeight.Normal)
        Box(Modifier.width(22.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (!first) Box(Modifier.align(Alignment.TopCenter).width(2.dp).fillMaxHeight(0.5f).background(line.copy(alpha = if (passed || current) 0.5f else 1f)))
            if (!last) Box(Modifier.align(Alignment.BottomCenter).width(2.dp).fillMaxHeight(0.5f).background(line.copy(alpha = if (passed) 0.5f else 1f)))
            when {
                current -> Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.surface, CircleShape).border(3.dp, line, CircleShape))
                else -> Box(Modifier.size(8.dp).background(line.copy(alpha = if (passed) 0.5f else 1f), CircleShape))
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim),
            fontWeight = if (current || last) FontWeight.Medium else FontWeight.Normal,
        )
        platform?.let { Text("Linha $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private fun shareText(l: MyTripLive): String {
    val ref = LocalDate.parse(l.trip.legs.first().serviceDate)
    val first = l.trip.legs.first()
    val delay = (l.delaySec ?: 0).coerceAtLeast(0)
    val planned = l.trip.legs.last().stops.last().arr ?: 0L
    return buildString {
        append("Vou no ${ServiceCategory.from(l.leg.category).label} ${l.leg.train}, ")
        append("${first.stops.first().name} ${first.stops.first().dep?.let { clock(it, ref) } ?: ""} → ${l.destName} ${clock(planned, ref)}")
        if (delay >= 60) append(" (previsto ${clock(l.destEta, ref)}, ${TimeUtils.formatDelaySeconds(delay)})")
        append("\n(CarrilPT)")
    }
}

/** Cartão no topo do Início enquanto há uma viagem ativa. */
@Composable
fun MyTripHomeCard(nav: AppNav, modifier: Modifier = Modifier) {
    val l by MyTripState.live.collectAsStateWithLifecycle()
    val live = l ?: return
    FlatCard(modifier.fillMaxWidth(), onClick = { nav.go(MyTripService.ROUTE) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceBadge(ServiceCategory.from(live.leg.category))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("A tua viagem · ${live.destName} em ${live.minutesToDest} min", style = MaterialTheme.typography.titleSmall)
                Text(
                    listOfNotNull(live.nextStop?.let { "Próxima: ${it.name}" }, live.delaySec?.takeIf { it > 60 }?.let { TimeUtils.formatDelaySeconds(it) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------- Estatísticas ----------

/** As minhas viagens: estatísticas do histórico local (sem conta). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TripStatsScreen(nav: AppNav) {
    val c = LocalAppContainer.current
    val data by c.local.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TripRecord?>(null) }
    val trips = data.trips.sortedByDescending { it.depPlanned }
    // Códigos da IP ("ip-<nó>") passam a código de estação, para abrir a estação ou pesquisar o percurso.
    fun stationCode(raw: String): String = c.live.station(raw)?.code
        ?: raw.removePrefix("ip-").toLongOrNull()?.let { c.live.stationsByNode.value[it]?.code } ?: raw
    ScreenScaffold(title = "As minhas viagens", subtitle = "Só neste telemóvel", onBack = nav::back) { padding ->
        if (trips.isEmpty()) {
            MessageState(
                Icons.Outlined.Train,
                "Ainda sem viagens",
                modifier = Modifier.padding(padding),
                message = "Usa \"Estou neste comboio\" numa viagem: quando chegares, aparece aqui com os quilómetros, o tempo e a pontualidade.",
            )
            return@ScreenScaffold
        }
        val st = remember(trips) { stats(trips) }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Viagens", "${st.journeys}", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    Tile("Quilómetros", "~${st.km.toInt()}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    Tile("No comboio", hoursText(st.minutes), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Comboios", "${trips.size}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    Tile("Estações", "${st.stations}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                    Tile("Transbordos", "${st.transfers}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                }
            }
            item {
                SectionHeader("Pontualidade", caption = "Chegada das tuas viagens")
                FlatCard(Modifier.fillMaxWidth()) {
                    Text(st.onTimePct?.let { "${it}% chegaram a horas (até 5 min)" } ?: "Sem dados de atraso", style = MaterialTheme.typography.bodyLarge)
                    st.avgDelayMin?.let { Text("Atraso médio à chegada: $it min", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (st.atRisk > 0) Text("Transbordos em risco: ${st.atRisk}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                SectionHeader("Por mês")
                FlatCard(Modifier.fillMaxWidth()) {
                    val max = st.months.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
                    st.months.forEach { (m, n) ->
                        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m.month.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("pt-PT")).replaceFirstChar { it.uppercase() } + " ${m.year % 100}", Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium)
                            Box(Modifier.weight(1f).height(10.dp)) {
                                Box(Modifier.fillMaxWidth(n.toFloat() / max).fillMaxHeight().background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall))
                            }
                            Text("$n", Modifier.width(32.dp).padding(start = 8.dp), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            item { SectionHeader("Onde entraste") }
            item { Ranking(st.boarded) { nav.station(stationCode(it)) } }
            item { SectionHeader("Onde saíste") }
            item { Ranking(st.alighted) { nav.station(stationCode(it)) } }
            item { SectionHeader("Comboios mais usados") }
            item { Ranking(st.trains) { key -> key.toIntOrNull()?.let { nav.train(it) } } }
            item {
                SectionHeader("Recordes")
                FlatCard(Modifier.fillMaxWidth()) {
                    st.longest?.let { r -> Text("Viagem mais longa: ${r.fromName} → ${r.toName}${r.km?.let { " (~${it.toInt()} km)" } ?: ""}", style = MaterialTheme.typography.bodyMedium) }
                    st.worst?.let { r -> Text("Maior atraso: ${(r.arrDelaySec ?: 0) / 60} min, ${r.fromName} → ${r.toName} (${TimeUtils.niceDate(LocalDate.parse(r.date))})", style = MaterialTheme.typography.bodyMedium) }
                }
            }
            item { SectionHeader("Recentes", caption = "Toca para pesquisar outra vez o percurso; toque longo para apagar") }
            trips.take(10).forEach { r ->
                item {
                    val ref = LocalDate.parse(r.date)
                    // Repetir: da primeira estação à última da viagem (com transbordos), para hoje, a partir de agora.
                    val legs = r.journeyKey?.let { k -> trips.filter { it.journeyKey == k } } ?: listOf(r)
                    val from = legs.minBy { it.depPlanned }.fromCode
                    val to = legs.maxBy { it.arrPlanned }.toCode
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(
                            onClick = { nav.go(Routes.journeys(stationCode(from), stationCode(to), TimeUtils.today().toString(), null)) },
                            onLongClick = { deleting = r },
                            onLongClickLabel = "Apagar esta viagem",
                        ).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ServiceBadge(ServiceCategory.from(r.category))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${r.fromName} → ${r.toName}", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${TimeUtils.niceDate(ref)} · ${clock(r.depPlanned, ref)}–${clock(r.arrPlanned, ref)}" + (r.arrDelaySec?.takeIf { it > 60 }?.let { " · +${it / 60} min" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Outlined.Replay, "Repetir viagem", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) { Text("Apagar histórico") }
            }
        }
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Apagar esta viagem?") },
            text = { Text("${ServiceCategory.from(r.category).short} ${r.train}, ${r.fromName} → ${r.toName} (${TimeUtils.niceDate(LocalDate.parse(r.date))}). As outras viagens ficam.") },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { c.local.deleteTrip(r) } }) { Text("Apagar") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } },
        )
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Apagar o histórico?") },
        text = { Text("Apaga todas as viagens e estatísticas deste telemóvel. Não dá para desfazer.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; scope.launch { c.local.clearTrips() } }) { Text("Apagar") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } },
    )
}

@Composable
private fun Ranking(rows: List<Rank>, onClick: (String) -> Unit) {
    FlatCard(Modifier.fillMaxWidth()) {
        if (rows.isEmpty()) Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.forEach { (name, n, key) ->
            Row(Modifier.fillMaxWidth().clickable { onClick(key) }.padding(vertical = 6.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$n×", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Linha de um ranking: [key] é o código da estação ou o número do comboio. */
private data class Rank(val label: String, val n: Int, val key: String)

/** Conta por chave e mostra o nome mais recente de cada uma (as 5 mais frequentes). */
private fun rank(trips: List<TripRecord>, key: (TripRecord) -> String, label: (TripRecord) -> String): List<Rank> =
    trips.groupBy(key).map { (k, g) -> Rank(label(g.maxBy { it.depPlanned }), g.size, k) }.sortedByDescending { it.n }.take(5)

private fun hoursText(minutes: Long): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60}"

private class TripStats(
    val journeys: Int,
    val km: Double,
    val minutes: Long,
    val stations: Int,
    val transfers: Int,
    val atRisk: Int,
    val onTimePct: Int?,
    val avgDelayMin: Int?,
    val months: List<Pair<YearMonth, Int>>,
    val boarded: List<Rank>,
    val alighted: List<Rank>,
    val trains: List<Rank>,
    val longest: TripRecord?,
    val worst: TripRecord?,
)

private fun stats(trips: List<TripRecord>): TripStats {
    // Uma "viagem" junta os comboios da mesma viagem guardada; sem viagem guardada, cada comboio é uma.
    val groups = trips.groupBy { it.journeyKey ?: "${it.train}@${it.date}@${it.depPlanned}" }
    val withDelay = trips.mapNotNull { it.arrDelaySec }
    val lastOfGroup = groups.values.map { g -> g.maxBy { it.arrPlanned } }
    val arrivals = lastOfGroup.mapNotNull { it.arrDelaySec }
    val now = YearMonth.now(TimeUtils.Lisbon)
    val months = (5 downTo 0).map { k -> now.minusMonths(k.toLong()) }.map { m ->
        m to groups.values.count { g -> YearMonth.from(LocalDate.parse(g.first().date)) == m }
    }
    return TripStats(
        journeys = groups.size,
        km = trips.sumOf { it.km ?: 0.0 },
        minutes = trips.sumOf { ((it.arrPlanned - it.depPlanned) + (it.arrDelaySec ?: 0).coerceAtLeast(0)).coerceAtLeast(0) } / 60,
        stations = (trips.map { TripMath.normCode(it.fromCode) } + trips.map { TripMath.normCode(it.toCode) }).toSet().size,
        transfers = groups.values.sumOf { (it.size - 1).coerceAtLeast(0) },
        atRisk = trips.count { it.transferAtRisk },
        onTimePct = arrivals.takeIf { it.isNotEmpty() }?.let { a -> a.count { it <= 300 } * 100 / a.size },
        avgDelayMin = withDelay.takeIf { it.isNotEmpty() }?.let { d -> d.map { it.coerceAtLeast(0) }.average().toInt() / 60 },
        months = months,
        boarded = rank(trips, { TripMath.normCode(it.fromCode) ?: it.fromCode }, { it.fromName }),
        alighted = rank(trips, { TripMath.normCode(it.toCode) ?: it.toCode }, { it.toName }),
        trains = rank(trips, { "${it.train}" }, { "${ServiceCategory.from(it.category).short} ${it.train}" }),
        longest = trips.maxByOrNull { it.km ?: ((it.arrPlanned - it.depPlanned) / 600.0) },
        worst = trips.filter { (it.arrDelaySec ?: 0) > 60 }.maxByOrNull { it.arrDelaySec ?: 0 },
    )
}
