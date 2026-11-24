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
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import pt.carril.app.data.model.LiveStation
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.ServiceCategory
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.ui.LocalDarkTheme
import pt.carril.app.ui.theme.BigDelay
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
private const val LYR_STATIONS = "carril-stations-dots"
private const val LYR_STATION_LABELS = "carril-stations-labels"
private const val LYR_HALO = "carril-vehicle-halo"
private const val LYR_VEHICLES = "carril-vehicles-icons"
private const val LYR_VEHICLE_LABELS = "carril-vehicles-labels"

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
    fitRoute: Boolean = false,
    gesturesEnabled: Boolean = true,
    recenterTick: Int = 0,
    onVehicleClick: (LiveVehicle) -> Unit = {},
    onStationClick: (LiveStation) -> Unit = {},
    onMapClick: () -> Unit = {},
    onUserMovedCamera: () -> Unit = {},
) {
    val context = LocalContext.current
    val dark = LocalDarkTheme.current
    val colors = MaterialTheme.colorScheme
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val mapView = remember { MapView(context).also { it.onCreate(null) } }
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
            m.uiSettings.apply {
                isTiltGesturesEnabled = false
                isLogoEnabled = false
                isAttributionEnabled = true
                isCompassEnabled = true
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

    LaunchedEffect(style, vehicles, selectedKey, colorMode) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SRC_VEHICLES)?.setGeoJson(vehicleFeatures(vehicles, colorMode))
        s.getLayerAs<CircleLayer>(LYR_HALO)?.setFilter(
            Expression.eq(Expression.get("key"), Expression.literal(selectedKey ?: "__none__"))
        )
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

    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val fc = if (route.size >= 2) {
            FeatureCollection.fromFeature(
                Feature.fromGeometry(LineString.fromLngLats(route.map { Point.fromLngLat(it.longitude, it.latitude) }))
            )
        } else FeatureCollection.fromFeatures(emptyList<Feature>())
        s.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(fc)
    }

    LaunchedEffect(style, route, fitRoute) {
        val m = map ?: return@LaunchedEffect
        if (style == null || !fitRoute) return@LaunchedEffect
        val distinct = route.distinct()
        if (distinct.size < 2) return@LaunchedEffect
        runCatching {
            val bounds = LatLngBounds.Builder().includes(distinct).build()
            val pad = (36 * context.resources.displayMetrics.density).toInt()
            m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad))
        }
    }

    LaunchedEffect(map, recenterTick) {
        val m = map ?: return@LaunchedEffect
        if (recenterTick > 0) {
            m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(PortugalCenter).zoom(5.7).bearing(0.0).build()), 700)
        }
    }

    val selected = vehicles.firstOrNull { it.key == selectedKey }
    LaunchedEffect(map, selectedKey, follow, selected?.latitude, selected?.longitude) {
        val m = map ?: return@LaunchedEffect
        val v = selected ?: return@LaunchedEffect
        if (!follow || !v.hasPosition) return@LaunchedEffect
        val target = LatLng(v.latitude!!, v.longitude!!)
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(target, max(m.cameraPosition.zoom, 11.5)), 900)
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
        v.delaySeconds <= 300 -> "D_ONTIME"
        v.delaySeconds <= 900 -> "D_SMALL"
        else -> "D_BIG"
    }
}

private fun markerPalette(): Map<String, Color> =
    ServiceCategory.entries.associate { it.name to it.color } + mapOf(
        "D_ONTIME" to OnTime,
        "D_SMALL" to SmallDelay,
        "D_BIG" to BigDelay,
        "D_UNKNOWN" to Cancelled,
    )

private fun vehicleFeatures(vehicles: List<LiveVehicle>, mode: MarkerColorMode): FeatureCollection {
    val features = vehicles.filter { it.hasPosition && it.status != VehicleStatus.CANCELLED && it.status != VehicleStatus.COMPLETED }
        .map { v ->
            val directional = v.bearing != null
            Feature.fromGeometry(Point.fromLngLat(v.longitude!!, v.latitude!!)).apply {
                addStringProperty("key", v.key)
                addStringProperty("label", v.trainNumber.toString())
                addStringProperty("icon", "veh-${colorKey(v, mode)}${if (directional) "-d" else ""}")
                addNumberProperty("rotation", v.bearing ?: 0.0)
            }
        }
    return FeatureCollection.fromFeatures(features)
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
    }

    style.addSource(GeoJsonSource(SRC_ROUTE))
    style.addSource(GeoJsonSource(SRC_STATIONS))
    style.addSource(GeoJsonSource(SRC_VEHICLES))

    style.addLayer(
        LineLayer(LYR_ROUTE, SRC_ROUTE).withProperties(
            PropertyFactory.lineColor(colors.primary.toArgb()),
            PropertyFactory.lineWidth(4f),
            PropertyFactory.lineOpacity(0.85f),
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
private fun markerBitmap(size: Int, fill: Int, stroke: Int, directional: Boolean, density: Float): Bitmap {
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
