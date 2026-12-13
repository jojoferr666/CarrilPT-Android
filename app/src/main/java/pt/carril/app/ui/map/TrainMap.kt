package pt.carril.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import pt.carril.app.data.local.InfraMode
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.ui.LocalDarkTheme
import pt.carril.app.ui.theme.BigDelay
import pt.carril.app.ui.theme.DelayLevel
import pt.carril.app.ui.theme.delayLevel
import pt.carril.app.ui.theme.delayLevelColor
import pt.carril.app.ui.theme.Cancelled
import pt.carril.app.ui.theme.OnTime
import pt.carril.app.ui.theme.SmallDelay
import kotlin.math.max

enum class MarkerColorMode(val label: String) { SERVICE("Serviço"), DELAY("Atraso") }

private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

private const val SRC_VEHICLES = "carril-vehicles"
private const val SRC_STATIONS = "carril-stations"
private const val SRC_ROUTE = "carril-route"
private const val LYR_ROUTE = "carril-route-line"
private const val SRC_ROUTE_DONE = "carril-route-done"
private const val LYR_ROUTE_DONE = "carril-route-done-line"
private const val LYR_RAIL = "carril-rail-network"
private const val SRC_RAILNET = "carril-railnet"
private const val LYR_RAILNET = "carril-railnet-lines"
/** Fonte vetorial dos estilos OpenFreeMap (esquema OpenMapTiles). */
private const val SRC_BASE = "openmaptiles"
private const val LYR_STATIONS = "carril-stations-dots"
private const val LYR_STATION_LABELS = "carril-stations-labels"
private const val LYR_HALO = "carril-vehicle-halo"
private const val LYR_VEHICLES = "carril-vehicles-icons"
private const val LYR_VEHICLE_LABELS = "carril-vehicles-labels"
private const val SRC_STOPS = "carril-train-stops"
private const val LYR_STOPS = "carril-train-stops-dots"
private const val LYR_STOP_LABELS = "carril-train-stops-labels"

/** Paragem do comboio selecionado, destacada no mapa ([main]: nome sempre visível). */
data class MapStop(val name: String, val point: LatLng, val main: Boolean, val passed: Boolean)

private val FONT = arrayOf("Noto Sans Regular")
private val FONT_BOLD = arrayOf("Noto Sans Bold")

val PortugalCenter = LatLng(39.55, -8.1)

/**
 * Mapa MapLibre (tiles OpenFreeMap, sem chave de API) com os comboios em tempo real.
 * Estilo plano: marcadores circulares de cor sólida, seta de direção quando há rumo.
 */
@Composable
fun TrainMap(
    vehicles: List<LiveVehicle>,
    stations: List<LiveStation>,
    modifier: Modifier = Modifier,
    selectedKey: String? = null,
    follow: Boolean = false,
    colorMode: MarkerColorMode = MarkerColorMode.SERVICE,
    showLabels: Boolean = true,
    route: List<LatLng> = emptyList(),
    /** Percurso já feito (linha cheia) e por fazer (tracejada), pela via. Substituem [route]. */
    routeDone: List<List<LatLng>> = emptyList(),
    routeAhead: List<List<LatLng>> = emptyList(),
    /** Pontos a enquadrar com [fitRoute] (por omissão, [route]). */
    fitPoints: List<LatLng>? = null,
    fitRoute: Boolean = false,
    /** Zoom mínimo ao seguir o comboio selecionado. */
    followZoom: Double = 11.5,
    gesturesEnabled: Boolean = true,
    recenterTick: Int = 0,
    showRailLines: Boolean = true,
    smoothMovement: Boolean = true,
    /** Rede ferroviária (OSM). Quando existe, substitui a camada de linhas do mapa base. */
    railLines: List<FloatArray>? = null,
    /** Velocidade máxima (km/h) e n.º de vias de cada linha de [railLines] (para os modos da infraestrutura). */
    railMaxspeed: IntArray? = null,
    railTracks: IntArray? = null,
    infraMode: InfraMode = InfraMode.LINES,
    /** Centra o mapa neste ponto (ex.: estação técnica encontrada na pesquisa). */
    focus: LatLng? = null,
    /** Muda para voltar a centrar no mesmo [focus] (ex.: a mesma estação escolhida outra vez). */
    focusTick: Int = 0,
    /** Mantém [focus] ao centro da parte visível enquanto a vinheta muda de altura. */
    keepFocus: Boolean = false,
    /**
     * Mapa grande: percurso já feito esbatido e por fazer forte, rede mais discreta
     * (no mapa pequeno da página do comboio fica feito = cheio, por fazer = tracejado).
     */
    routeEmphasis: Boolean = false,
    /** Paragens do comboio selecionado. */
    stops: List<MapStop> = emptyList(),
    /** Área tapada em cima (pesquisa) e em baixo (vinheta), em px: o centro passa a ser o da parte visível. */
    coveredTopPx: Int = 0,
    coveredBottomPx: Int = 0,
    onVehicleClick: (LiveVehicle) -> Unit = {},
    onStationClick: (LiveStation) -> Unit = {},
    onMapClick: () -> Unit = {},
    onUserMovedCamera: () -> Unit = {},
) {
    val context = LocalContext.current
    val dark = LocalDarkTheme.current
    val colors = MaterialTheme.colorScheme
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // TextureView: a vista do mapa acompanha corretamente deslizes, listas e animações.
    val mapView = remember {
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).also { it.onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }

    val currentVehicles by rememberUpdatedState(vehicles)
    val currentStations by rememberUpdatedState(stations)
    val onVehicle by rememberUpdatedState(onVehicleClick)
    val onStation by rememberUpdatedState(onStationClick)
    val onBackground by rememberUpdatedState(onMapClick)
    val onGesture by rememberUpdatedState(onUserMovedCamera)

    // Ciclo de vida do MapView, com proteção contra chamadas repetidas.
    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        fun start() { if (!started) { mapView.onStart(); started = true } }
        fun resume() { start(); if (!resumed) { mapView.onResume(); resumed = true } }
        fun pause() { if (resumed) { mapView.onPause(); resumed = false } }
        fun stop() { pause(); if (started) { mapView.onStop(); started = false } }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> start()
                Lifecycle.Event.ON_RESUME -> resume()
                Lifecycle.Event.ON_PAUSE -> pause()
                Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            val attributionMarginPx = (6 * context.resources.displayMetrics.density).toInt()
            m.uiSettings.apply {
                isTiltGesturesEnabled = false
                isLogoEnabled = false
                isAttributionEnabled = true
                isCompassEnabled = true
                // "i" da atribuição no canto inferior direito (à esquerda ficava por baixo do resumo).
                attributionGravity = android.view.Gravity.BOTTOM or android.view.Gravity.END
                setAttributionMargins(attributionMarginPx, attributionMarginPx, attributionMarginPx, attributionMarginPx)
            }
            m.cameraPosition = CameraPosition.Builder().target(PortugalCenter).zoom(5.7).build()
            m.addOnMapClickListener { point ->
                val p = m.projection.toScreenLocation(point)
                val r = 22f * context.resources.displayMetrics.density
                val rect = RectF(p.x - r, p.y - r, p.x + r, p.y + r)
                val vKey = m.queryRenderedFeatures(rect, LYR_VEHICLES).firstOrNull()?.getStringProperty("key")
                if (vKey != null) {
                    currentVehicles.firstOrNull { it.key == vKey }?.let(onVehicle)
                    return@addOnMapClickListener true
                }
                val sCode = m.queryRenderedFeatures(rect, LYR_STATIONS).firstOrNull()?.getStringProperty("code")
                if (sCode != null) {
                    currentStations.firstOrNull { it.code == sCode }?.let(onStation)
                    return@addOnMapClickListener true
                }
                onBackground()
                false
            }
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onGesture()
            }
            map = m
        }
    }

    LaunchedEffect(map, gesturesEnabled) {
        map?.uiSettings?.setAllGesturesEnabled(gesturesEnabled)
    }

    // (Re)carrega o estilo quando muda o tema.
    LaunchedEffect(map, dark) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromUri(if (dark) STYLE_DARK else STYLE_LIGHT)) { s ->
            installLayers(context, s, colors, dark)
            style = s
        }
    }

    // Posições atualmente desenhadas (para animar o movimento entre atualizações).
    val drawn = remember { HashMap<String, LatLng>() }

    LaunchedEffect(style, vehicles, colorMode) {
        val s = style ?: return@LaunchedEffect
        val source = s.getSourceAs<GeoJsonSource>(SRC_VEHICLES) ?: return@LaunchedEffect
        val targets = vehicles.filter { it.hasPosition }.associate { it.key to LatLng(it.latitude!!, it.longitude!!) }
        val starts = targets.mapValues { (k, target) ->
            val from = drawn[k]
            // Só anima deslocações plausíveis (< ~8 km); o resto aparece logo no sítio.
            if (smoothMovement && from != null && from.distanceTo(target) < 8_000) from else target
        }
        val animate = smoothMovement && starts.any { (k, v) -> v != targets[k] }
        if (!animate) {
            drawn.clear(); drawn.putAll(targets)
            source.setGeoJson(vehicleFeatures(vehicles, colorMode, targets))
            return@LaunchedEffect
        }
        val duration = 1_400_000_000L
        val t0 = withFrameNanos { it }
        var lastPush = 0L
        while (true) {
            val now = withFrameNanos { it }
            val f = ((now - t0).toDouble() / duration).coerceIn(0.0, 1.0)
            val eased = 1 - (1 - f) * (1 - f) * (1 - f)
            if (now - lastPush > 30_000_000L || f >= 1.0) {
                lastPush = now
                val current = targets.mapValues { (k, target) ->
                    val a = starts[k] ?: target
                    LatLng(a.latitude + (target.latitude - a.latitude) * eased, a.longitude + (target.longitude - a.longitude) * eased)
                }
                drawn.clear(); drawn.putAll(current)
                source.setGeoJson(vehicleFeatures(vehicles, colorMode, current))
            }
            if (f >= 1.0) break
        }
    }

    LaunchedEffect(style, selectedKey) {
        style?.getLayerAs<CircleLayer>(LYR_HALO)?.setFilter(
            Expression.eq(Expression.get("key"), Expression.literal(selectedKey ?: "__none__"))
        )
    }

    LaunchedEffect(style, showRailLines, railLines) {
        val s = style ?: return@LaunchedEffect
        val hasNet = railLines != null && railLines.isNotEmpty()
        s.getLayer(LYR_RAIL)?.setProperties(
            PropertyFactory.visibility(if (showRailLines && !hasNet) Property.VISIBLE else Property.NONE)
        )
        s.getLayer(LYR_RAILNET)?.setProperties(
            PropertyFactory.visibility(if (showRailLines && hasNet) Property.VISIBLE else Property.NONE)
        )
        if (hasNet) {
            val fc = withContext(Dispatchers.Default) { railNetworkFeatures(railLines!!, railMaxspeed, railTracks) }
            s.getSourceAs<GeoJsonSource>(SRC_RAILNET)?.setGeoJson(fc)
        }
    }

    // Modo da infraestrutura: linhas simples, velocidade máxima ou n.º de vias.
    LaunchedEffect(style, infraMode, dark) {
        val s = style ?: return@LaunchedEffect
        val base = if (dark) android.graphics.Color.rgb(110, 150, 136) else android.graphics.Color.rgb(96, 104, 102)
        val unknown = if (dark) android.graphics.Color.rgb(80, 86, 84) else android.graphics.Color.rgb(170, 175, 173)
        val color: Expression = when (infraMode) {
            InfraMode.LINES -> Expression.color(base)
            InfraMode.SPEED -> Expression.step(
                Expression.get("s"), Expression.color(unknown),
                Expression.stop(1, Expression.color(SpeedColors[0])),
                Expression.stop(61, Expression.color(SpeedColors[1])),
                Expression.stop(91, Expression.color(SpeedColors[2])),
                Expression.stop(121, Expression.color(SpeedColors[3])),
                Expression.stop(161, Expression.color(SpeedColors[4])),
            )
            InfraMode.TRACKS -> Expression.step(
                Expression.get("t"), Expression.color(unknown),
                Expression.stop(1, Expression.color(TrackColors[0])),
                Expression.stop(2, Expression.color(TrackColors[1])),
                Expression.stop(3, Expression.color(TrackColors[2])),
            )
        }
        s.getLayer(LYR_RAILNET)?.setProperties(
            PropertyFactory.lineColor(color),
            PropertyFactory.lineWidth(
                Expression.interpolate(
                    Expression.linear(), Expression.zoom(),
                    *(if (infraMode == InfraMode.LINES) arrayOf(Expression.stop(5, 0.9f), Expression.stop(8, 1.4f), Expression.stop(12, 2.4f), Expression.stop(16, 3.6f))
                    else arrayOf(Expression.stop(5, 1.6f), Expression.stop(8, 2.4f), Expression.stop(12, 3.4f), Expression.stop(16, 5f))),
                )
            ),
        )
    }

    // Centro da parte visível do mapa (abaixo da pesquisa, acima da vinheta): a margem vai dentro de
    // cada movimento da câmara, para não haver um movimento à parte que cancela o de centrar.
    val padTop by rememberUpdatedState(coveredTopPx)
    val padBottom by rememberUpdatedState(coveredBottomPx)
    fun centerOn(target: LatLng, zoom: Double) = CameraUpdateFactory.newCameraPosition(
        CameraPosition.Builder().target(target).zoom(zoom).padding(0.0, padTop.toDouble(), 0.0, padBottom.toDouble()).build()
    )

    // Altura da vinheta enquanto se mantém o foco; deixa de mudar quando o utilizador mexe no mapa
    // (assim, largar o foco não volta a centrar).
    val focusPad = remember { IntArray(1) }
    if (keepFocus) focusPad[0] = coveredTopPx * 100_003 + coveredBottomPx
    LaunchedEffect(map, focus, focusTick, focusPad[0]) {
        val m = map ?: return@LaunchedEffect
        val f = focus ?: return@LaunchedEffect
        // Junta as mudanças seguidas de altura da vinheta (a abrir, a carregar os comboios) numa só animação.
        kotlinx.coroutines.delay(150)
        // Mantém o zoom se já estiver perto; senão aproxima para ver a estação.
        val z = m.cameraPosition.zoom.coerceAtLeast(12.0)
        m.animateCamera(centerOn(f, z), 700)
    }

    LaunchedEffect(style, showLabels) {
        style?.getLayerAs<SymbolLayer>(LYR_VEHICLE_LABELS)?.setProperties(
            PropertyFactory.visibility(if (showLabels) Property.VISIBLE else Property.NONE)
        )
    }

    LaunchedEffect(style, stations) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SRC_STATIONS)?.setGeoJson(stationFeatures(stations))
    }

    LaunchedEffect(style, route, routeDone, routeAhead) {
        val s = style ?: return@LaunchedEffect
        val split = routeDone.isNotEmpty() || routeAhead.isNotEmpty()
        fun lines(ls: List<List<LatLng>>) = FeatureCollection.fromFeatures(
            ls.filter { it.size >= 2 }.map { l ->
                Feature.fromGeometry(LineString.fromLngLats(l.map { Point.fromLngLat(it.longitude, it.latitude) }))
            }
        )
        s.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(lines(if (split) routeAhead else listOf(route)))
        s.getSourceAs<GeoJsonSource>(SRC_ROUTE_DONE)?.setGeoJson(lines(routeDone))
        if (split && routeEmphasis) {
            // Mapa grande: por fazer forte, já feito esbatido; o resto da rede fica discreto.
            s.getLayer(LYR_ROUTE)?.setProperties(PropertyFactory.lineOpacity(1f), PropertyFactory.lineWidth(5f))
            s.getLayer(LYR_ROUTE_DONE)?.setProperties(PropertyFactory.lineOpacity(0.35f), PropertyFactory.lineWidth(4.5f))
        } else if (split) {
            // Por percorrer: tracejado e mais claro; percorrido: linha cheia por cima.
            s.getLayer(LYR_ROUTE)?.setProperties(
                PropertyFactory.lineDasharray(arrayOf(1.4f, 1.6f)),
                PropertyFactory.lineOpacity(0.6f),
                PropertyFactory.lineWidth(3.5f),
            )
        }
        if (routeEmphasis) {
            val dim = split
            s.getLayer(LYR_RAILNET)?.setProperties(PropertyFactory.lineOpacity(if (dim) 0.35f else 0.95f))
            s.getLayer(LYR_RAIL)?.setProperties(PropertyFactory.lineOpacity(if (dim) 0.35f else 0.9f))
        }
    }

    LaunchedEffect(style, stops) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SRC_STOPS)?.setGeoJson(
            FeatureCollection.fromFeatures(stops.map { st ->
                Feature.fromGeometry(Point.fromLngLat(st.point.longitude, st.point.latitude)).apply {
                    addStringProperty("name", st.name)
                    addBooleanProperty("main", st.main)
                    addBooleanProperty("passed", st.passed)
                }
            })
        )
    }

    val fitTarget = fitPoints ?: route
    LaunchedEffect(style, fitTarget, fitRoute) {
        val m = map ?: return@LaunchedEffect
        if (style == null || !fitRoute) return@LaunchedEffect
        val distinct = fitTarget.distinct()
        if (distinct.size < 2) return@LaunchedEffect
        runCatching {
            val bounds = LatLngBounds.Builder().includes(distinct).build()
            val pad = (36 * context.resources.displayMetrics.density).toInt()
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad), 600)
        }
    }

    LaunchedEffect(map, recenterTick) {
        val m = map ?: return@LaunchedEffect
        if (recenterTick > 0) {
            m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(PortugalCenter).zoom(5.7).bearing(0.0).build()), 700)
        }
    }

    val selected = vehicles.firstOrNull { it.key == selectedKey }
    // Recentra também quando a vinheta muda de altura (ex.: ao abrir ou deslizar), só enquanto segue.
    LaunchedEffect(map, selectedKey, follow, selected?.latitude, selected?.longitude, coveredTopPx, coveredBottomPx) {
        val m = map ?: return@LaunchedEffect
        val v = selected ?: return@LaunchedEffect
        if (!follow || !v.hasPosition) return@LaunchedEffect
        kotlinx.coroutines.delay(120) // junta as mudanças seguidas de altura numa só animação
        val target = LatLng(v.latitude!!, v.longitude!!)
        m.animateCamera(centerOn(target, max(m.cameraPosition.zoom, followZoom)), 600)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

/** Centra o mapa num comboio uma única vez (ex.: ao abrir a partir do detalhe). */
fun vehicleLatLng(v: LiveVehicle?): LatLng? =
    if (v != null && v.hasPosition) LatLng(v.latitude!!, v.longitude!!) else null

// ---------- Camadas e dados ----------

private fun colorKey(v: LiveVehicle, mode: MarkerColorMode): String = when (mode) {
    MarkerColorMode.SERVICE -> v.category.name
    MarkerColorMode.DELAY -> when {
        v.status == VehicleStatus.CANCELLED -> "D_UNKNOWN"
        v.delaySeconds == null -> "D_UNKNOWN"
        else -> "D_" + delayLevel(v.delaySeconds)!!.name
    }
}

private fun markerPalette(): Map<String, Color> =
    ServiceCategory.entries.associate { it.name to it.color } +
        DelayLevel.entries.associate { "D_${it.name}" to delayLevelColor(it) } +
        ("D_UNKNOWN" to Cancelled)

private fun vehicleFeatures(vehicles: List<LiveVehicle>, mode: MarkerColorMode, positions: Map<String, LatLng>): FeatureCollection {
    val features = vehicles.filter { it.hasPosition && it.status != VehicleStatus.CANCELLED && it.status != VehicleStatus.COMPLETED }
        .map { v ->
            val directional = v.bearing != null
            val p = positions[v.key] ?: LatLng(v.latitude!!, v.longitude!!)
            Feature.fromGeometry(Point.fromLngLat(p.longitude, p.latitude)).apply {
                addStringProperty("key", v.key)
                addStringProperty("label", v.trainNumber.toString())
                // Posição estimada (sem GPS): marcador vazado, só o contorno (B3).
                addStringProperty("icon", "veh-${colorKey(v, mode)}${if (v.positionEstimated) "-e" else if (directional) "-d" else ""}")
                addNumberProperty("rotation", v.bearing ?: 0.0)
            }
        }
    return FeatureCollection.fromFeatures(features)
}

/** Cores da velocidade máxima: ≤60, ≤90, ≤120, ≤160, >160 km/h. */
val SpeedColors = intArrayOf(
    android.graphics.Color.rgb(214, 69, 65),
    android.graphics.Color.rgb(232, 140, 48),
    android.graphics.Color.rgb(214, 190, 40),
    android.graphics.Color.rgb(70, 160, 90),
    android.graphics.Color.rgb(45, 110, 200),
)
val SpeedLabels = listOf("≤ 60", "61–90", "91–120", "121–160", "> 160 km/h")

/** Cores do n.º de vias: única, dupla, tripla ou mais. */
val TrackColors = intArrayOf(
    android.graphics.Color.rgb(232, 120, 48),
    android.graphics.Color.rgb(45, 110, 200),
    android.graphics.Color.rgb(140, 70, 190),
)
val TrackLabels = listOf("Via única", "Via dupla", "3 ou mais vias")

/**
 * Linhas da rede agrupadas por classe de velocidade e n.º de vias (poucos "features",
 * com as propriedades "s" = km/h e "t" = vias, usadas pelos modos de cor).
 */
private fun railNetworkFeatures(lines: List<FloatArray>, maxspeed: IntArray?, tracks: IntArray?): FeatureCollection {
    fun bucket(v: Int): Int = when {
        v <= 0 -> 0
        v <= 60 -> 60
        v <= 90 -> 90
        v <= 120 -> 120
        v <= 160 -> 160
        else -> 220
    }
    val groups = HashMap<Pair<Int, Int>, MutableList<List<Point>>>()
    lines.forEachIndexed { i, arr ->
        if (arr.size < 4) return@forEachIndexed
        val key = bucket(maxspeed?.getOrNull(i) ?: 0) to (tracks?.getOrNull(i) ?: 0).coerceAtMost(3)
        groups.getOrPut(key) { ArrayList() }.add(
            List(arr.size / 2) { k -> Point.fromLngLat(arr[2 * k + 1].toDouble(), arr[2 * k].toDouble()) }
        )
    }
    return FeatureCollection.fromFeatures(groups.map { (k, parts) ->
        Feature.fromGeometry(MultiLineString.fromLngLats(parts)).also {
            it.addNumberProperty("s", k.first)
            it.addNumberProperty("t", k.second)
        }
    })
}

private fun stationFeatures(stations: List<LiveStation>): FeatureCollection =
    FeatureCollection.fromFeatures(
        stations.filter { it.latitude != null && it.longitude != null }.map { s ->
            Feature.fromGeometry(Point.fromLngLat(s.longitude!!, s.latitude!!)).apply {
                addStringProperty("code", s.code)
                addStringProperty("name", s.name)
            }
        }
    )

private fun installLayers(context: Context, style: Style, colors: ColorScheme, dark: Boolean) {
    val density = context.resources.displayMetrics.density
    val sizePx = (30 * density).toInt()
    val stroke = if (dark) android.graphics.Color.rgb(17, 20, 19) else android.graphics.Color.WHITE
    markerPalette().forEach { (key, color) ->
        style.addImage("veh-$key", markerBitmap(sizePx, color.toArgb(), stroke, directional = false, density))
        style.addImage("veh-$key-d", markerBitmap(sizePx, color.toArgb(), stroke, directional = true, density))
        style.addImage("veh-$key-e", markerBitmap(sizePx, color.toArgb(), stroke, directional = false, density, hollow = true))
    }

    // Rede ferroviária (linhas da infraestrutura), por baixo dos nomes do mapa base.
    runCatching {
        val rail = LineLayer(LYR_RAIL, SRC_BASE).withProperties(
            PropertyFactory.lineColor(if (dark) android.graphics.Color.rgb(96, 130, 118) else android.graphics.Color.rgb(120, 128, 126)),
            PropertyFactory.lineWidth(
                Expression.interpolate(
                    Expression.linear(), Expression.zoom(),
                    Expression.stop(5, 0.7f), Expression.stop(8, 1.2f), Expression.stop(12, 2.2f), Expression.stop(16, 3.5f),
                )
            ),
            PropertyFactory.lineOpacity(0.9f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
        rail.sourceLayer = "transportation"
        rail.setFilter(
            Expression.all(
                Expression.eq(Expression.get("class"), Expression.literal("rail")),
                Expression.not(Expression.has("service")),
                // Só a infraestrutura portuguesa (o mapa base tem a rede de toda a Europa).
                Expression.within(
                    org.maplibre.geojson.Polygon.fromLngLats(
                        listOf(pt.carril.app.data.rail.Portugal.OUTLINE.map { (la, lo) -> Point.fromLngLat(lo, la) })
                    )
                ),
            )
        )
        // Por cima de todas as camadas do mapa base (estradas, nomes…).
        style.addLayer(rail)
    }
    style.addSource(GeoJsonSource(SRC_RAILNET))
    style.addLayer(
        LineLayer(LYR_RAILNET, SRC_RAILNET).withProperties(
            PropertyFactory.lineColor(if (dark) android.graphics.Color.rgb(110, 150, 136) else android.graphics.Color.rgb(96, 104, 102)),
            PropertyFactory.lineWidth(
                Expression.interpolate(
                    Expression.linear(), Expression.zoom(),
                    Expression.stop(5, 0.9f), Expression.stop(8, 1.4f), Expression.stop(12, 2.4f), Expression.stop(16, 3.6f),
                )
            ),
            PropertyFactory.lineOpacity(0.95f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.visibility(Property.NONE),
        )
    )

    style.addSource(GeoJsonSource(SRC_ROUTE))
    style.addSource(GeoJsonSource(SRC_ROUTE_DONE))
    style.addSource(GeoJsonSource(SRC_STATIONS))
    style.addSource(GeoJsonSource(SRC_VEHICLES))

    style.addLayer(
        LineLayer(LYR_ROUTE, SRC_ROUTE).withProperties(
            PropertyFactory.lineColor(colors.primary.toArgb()),
            PropertyFactory.lineWidth(3f),
            PropertyFactory.lineOpacity(0.85f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
    style.addLayer(
        LineLayer(LYR_ROUTE_DONE, SRC_ROUTE_DONE).withProperties(
            PropertyFactory.lineColor(colors.primary.toArgb()),
            PropertyFactory.lineWidth(4.5f),
            PropertyFactory.lineOpacity(1f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )

    style.addLayer(
        CircleLayer(LYR_STATIONS, SRC_STATIONS).withProperties(
            PropertyFactory.circleRadius(
                Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(8, 2f), Expression.stop(13, 5f))
            ),
            PropertyFactory.circleColor(colors.surfaceContainerLowest.toArgb()),
            PropertyFactory.circleStrokeColor(colors.outline.toArgb()),
            PropertyFactory.circleStrokeWidth(1.5f),
        ).apply { minZoom = 8f }
    )

    style.addLayer(
        SymbolLayer(LYR_STATION_LABELS, SRC_STATIONS).withProperties(
            PropertyFactory.textField(Expression.get("name")),
            PropertyFactory.textFont(FONT),
            PropertyFactory.textSize(11f),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, 0.8f)),
            PropertyFactory.textColor(colors.onSurfaceVariant.toArgb()),
            PropertyFactory.textHaloColor(colors.surface.toArgb()),
            PropertyFactory.textHaloWidth(1.2f),
        ).apply { minZoom = 11f }
    )

    // Paragens do comboio selecionado: por cima das estações; nomes das principais sempre, das outras ao aproximar.
    style.addSource(GeoJsonSource(SRC_STOPS))
    style.addLayer(
        CircleLayer(LYR_STOPS, SRC_STOPS).withProperties(
            PropertyFactory.circleRadius(Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(6, 3.5f), Expression.stop(13, 7f))),
            PropertyFactory.circleColor(colors.surfaceContainerLowest.toArgb()),
            PropertyFactory.circleStrokeColor(colors.primary.toArgb()),
            PropertyFactory.circleStrokeWidth(2.5f),
            PropertyFactory.circleStrokeOpacity(Expression.switchCase(Expression.toBool(Expression.get("passed")), Expression.literal(0.45f), Expression.literal(1f))),
        )
    )
    fun stopLabels(id: String, main: Boolean) = SymbolLayer(id, SRC_STOPS).withProperties(
        PropertyFactory.textField(Expression.get("name")),
        PropertyFactory.textFont(FONT_BOLD),
        PropertyFactory.textSize(11.5f),
        PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
        PropertyFactory.textOffset(arrayOf(0f, 0.9f)),
        PropertyFactory.textColor(colors.onSurface.toArgb()),
        PropertyFactory.textHaloColor(colors.surface.toArgb()),
        PropertyFactory.textHaloWidth(1.4f),
        PropertyFactory.textOptional(true),
    ).withFilter(Expression.eq(Expression.get("main"), Expression.literal(main)))
    style.addLayer(stopLabels(LYR_STOP_LABELS, true))
    style.addLayer(stopLabels("$LYR_STOP_LABELS-other", false).apply { minZoom = 10f })

    style.addLayer(
        CircleLayer(LYR_HALO, SRC_VEHICLES).withProperties(
            PropertyFactory.circleRadius(22f),
            PropertyFactory.circleColor(colors.primary.toArgb()),
            PropertyFactory.circleOpacity(0.18f),
            PropertyFactory.circleStrokeColor(colors.primary.toArgb()),
            PropertyFactory.circleStrokeWidth(2f),
        ).withFilter(Expression.eq(Expression.get("key"), Expression.literal("__none__")))
    )

    style.addLayer(
        SymbolLayer(LYR_VEHICLES, SRC_VEHICLES).withProperties(
            PropertyFactory.iconImage(Expression.get("icon")),
            PropertyFactory.iconRotate(Expression.get("rotation")),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconSize(
                Expression.interpolate(
                    Expression.linear(), Expression.zoom(),
                    Expression.stop(5, 0.5f), Expression.stop(9, 0.75f), Expression.stop(13, 1f),
                )
            ),
        )
    )

    style.addLayer(
        SymbolLayer(LYR_VEHICLE_LABELS, SRC_VEHICLES).withProperties(
            PropertyFactory.textField(Expression.get("label")),
            PropertyFactory.textFont(FONT_BOLD),
            PropertyFactory.textSize(11f),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
            PropertyFactory.textColor(colors.onSurface.toArgb()),
            PropertyFactory.textHaloColor(colors.surface.toArgb()),
            PropertyFactory.textHaloWidth(1.5f),
            PropertyFactory.textOptional(true),
        ).apply { minZoom = 8.5f }
    )
}

/** Marcador plano: círculo de cor sólida, contorno e seta (ou ponto) a branco. */
private fun markerBitmap(size: Int, fill: Int, stroke: Int, directional: Boolean, density: Float, hollow: Boolean = false): Bitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val strokeW = 2f * density
    val r = size / 2f - strokeW
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.style = Paint.Style.FILL
    paint.color = stroke
    c.drawCircle(cx, cx, r + strokeW / 2f, paint)
    paint.color = fill
    c.drawCircle(cx, cx, r - strokeW / 2f, paint)
    if (hollow) {
        // Vazado: anel da cor do serviço com o centro da cor do contorno.
        paint.color = stroke
        c.drawCircle(cx, cx, r * 0.55f, paint)
        return bmp
    }

    paint.color = android.graphics.Color.WHITE
    if (directional) {
        val path = Path().apply {
            moveTo(cx, cx - r * 0.58f)
            lineTo(cx + r * 0.44f, cx + r * 0.38f)
            lineTo(cx, cx + r * 0.14f)
            lineTo(cx - r * 0.44f, cx + r * 0.38f)
            close()
        }
        c.drawPath(path, paint)
    } else {
        c.drawCircle(cx, cx, r * 0.26f, paint)
    }
    return bmp
}
