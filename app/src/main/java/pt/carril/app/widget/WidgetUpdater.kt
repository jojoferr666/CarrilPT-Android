package pt.carril.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import pt.carril.app.CarrilApp
import pt.carril.app.MainActivity
import pt.carril.app.R
import pt.carril.app.data.model.LiveArrival
import pt.carril.app.data.model.LiveVehicle
import pt.carril.app.data.model.TrainSchedule
import pt.carril.app.data.model.VehicleStatus
import pt.carril.app.data.model.liveStatusText
import pt.carril.app.follow.FollowState
import pt.carril.app.util.TimeUtils
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

object WidgetUpdater {

    private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
    private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"

    private fun ids(context: Context, cls: Class<*>): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, cls))

    private fun now(): String = TimeUtils.now().toLocalTime().format(TimeUtils.hhmm)

    // ---------- intents ----------

    private fun openApp(context: Context, requestCode: Int, extras: Intent.() -> Unit): PendingIntent =
        PendingIntent.getActivity(
            context, requestCode,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .apply(extras),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun refresh(context: Context, cls: Class<*>, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, cls).setAction(BaseWidgetProvider.ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    // ---------- placeholder ----------

    fun renderPlaceholder(context: Context, manager: AppWidgetManager, id: Int, cls: Class<*>) {
        val views = when (cls) {
            TrainWidgetProvider::class.java -> RemoteViews(context.packageName, R.layout.widget_train).apply {
                val n = WidgetPrefs.train(context, id)
                setTextViewText(R.id.w_title, n?.let { "Comboio $it" } ?: "Toca para configurar")
                setTextViewText(R.id.w_delay, "…")
                setOnClickPendingIntent(R.id.w_root, openApp(context, 200 + id) { n?.let { putExtra(MainActivity.EXTRA_OPEN_TRAIN, it) } })
                setOnClickPendingIntent(R.id.w_refresh, refresh(context, cls, 300 + id))
            }
            StationWidgetProvider::class.java -> RemoteViews(context.packageName, R.layout.widget_station).apply {
                setTextViewText(R.id.w_title, WidgetPrefs.station(context, id)?.second ?: "Toca para configurar")
                setOnClickPendingIntent(R.id.w_refresh, refresh(context, cls, 300 + id))
            }
            else -> RemoteViews(context.packageName, R.layout.widget_map).apply {
                setTextViewText(R.id.w_caption, "A carregar mapa…")
                setOnClickPendingIntent(R.id.w_refresh, refresh(context, cls, 300 + id))
            }
        }
        runCatching { manager.updateAppWidget(id, views) }
    }

    // ---------- atualização completa ----------

    suspend fun refreshAll(context: Context) {
        val container = (context.applicationContext as CarrilApp).container
        container.live.ensureStations()
        val vehicles = runCatching { container.live.fetchNow() }.getOrNull()
        val manager = AppWidgetManager.getInstance(context)

        // Comboio
        ids(context, TrainWidgetProvider::class.java).forEach { id ->
            val number = WidgetPrefs.train(context, id) ?: return@forEach
            val v = vehicles?.firstOrNull { it.trainNumber == number && it.status != VehicleStatus.COMPLETED }
                ?: vehicles?.firstOrNull { it.trainNumber == number }
            val schedule = if (v != null && v.status.isRunning) {
                runCatching { container.rail.train(number, container.rail.runningDate(number, v)) }.getOrNull()
            } else null
            manager.updateAppWidget(id, trainViews(context, id, number, v, schedule, vehicles == null))
        }

        // Estação
        ids(context, StationWidgetProvider::class.java).forEach { id ->
            val (code, name) = WidgetPrefs.station(context, id) ?: return@forEach
            val arrivals = runCatching { container.rail.liveArrivals(code) }.getOrNull()
            manager.updateAppWidget(id, stationViews(context, id, code, name, arrivals))
        }

        // Mapa
        val mapIds = ids(context, MapWidgetProvider::class.java)
        if (mapIds.isNotEmpty() && vehicles != null) {
            val railLines = runCatching { container.railNetwork.load()?.lines }.getOrNull()
            val focusNumber = FollowState.targets.value.firstOrNull()?.trainNumber
                ?: container.local.data.value.favoriteTrains.firstOrNull { n -> vehicles.any { it.trainNumber == n && it.status.isRunning } }
            val focus = focusNumber?.let { n -> vehicles.firstOrNull { it.trainNumber == n && it.hasPosition } }
            mapIds.forEach { id ->
                val opts = manager.getAppWidgetOptions(id)
                // Em retrato o widget tem a largura MÍNIMA e a altura MÁXIMA (em paisagem, o contrário).
                val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                val wDp = (if (portrait) opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
                else opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 300)).coerceIn(120, 460)
                val hDp = (if (portrait) opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
                else opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)).coerceIn(100, 460)
                val bmp = renderMap(context, wDp, hDp, vehicles, focus, railLines)
                manager.updateAppWidget(id, mapViews(context, id, bmp, vehicles, focus))
            }
        }
    }

    /** Chamado pelo serviço de seguimento a cada atualização. */
    fun updateTrainWidgets(context: Context, number: Int, v: LiveVehicle?, schedule: TrainSchedule?) {
        val manager = AppWidgetManager.getInstance(context)
        ids(context, TrainWidgetProvider::class.java)
            .filter { WidgetPrefs.train(context, it) == number }
            .forEach { id -> runCatching { manager.updateAppWidget(id, trainViews(context, id, number, v, schedule, false)) } }
    }

    // ---------- comboio ----------

    private fun trainViews(
        context: Context,
        id: Int,
        number: Int,
        v: LiveVehicle?,
        schedule: TrainSchedule?,
        networkError: Boolean,
    ): RemoteViews {
        val container = (context.applicationContext as CarrilApp).container
        val views = RemoteViews(context.packageName, R.layout.widget_train)
        val category = v?.category ?: schedule?.category
        views.setTextViewText(R.id.w_badge, category?.short ?: "?")
        views.setInt(R.id.w_badge, "setBackgroundColor", (category?.color ?: pt.carril.app.ui.theme.ServiceColors.Outro).toArgb())
        views.setTextViewText(R.id.w_title, "${v?.service?.name ?: category?.label ?: "Comboio"} $number")

        val (delayText, delayColor) = when {
            v == null && networkError -> "Sem rede" to pt.carril.app.ui.theme.Cancelled
            v == null -> "Sem dados" to pt.carril.app.ui.theme.Cancelled
            v.status == VehicleStatus.CANCELLED -> "Suprimido" to pt.carril.app.ui.theme.BigDelay
            v.delaySeconds == null -> v.status.label to pt.carril.app.ui.theme.Cancelled
            v.delaySeconds <= 60 -> "A horas" to pt.carril.app.ui.theme.OnTime
            v.delaySeconds <= 300 -> (TimeUtils.formatDelaySeconds(v.delaySeconds) ?: "") to pt.carril.app.ui.theme.OnTime
            v.delaySeconds <= 900 -> (TimeUtils.formatDelaySeconds(v.delaySeconds) ?: "") to pt.carril.app.ui.theme.SmallDelay
            else -> (TimeUtils.formatDelaySeconds(v.delaySeconds) ?: "") to pt.carril.app.ui.theme.BigDelay
        }
        views.setTextViewText(R.id.w_delay, delayText)
        views.setTextColor(R.id.w_delay, delayColor.toArgb())
        views.setTextViewText(
            R.id.w_status,
            v?.let { liveStatusText(it, { c -> container.live.stationName(c) }, schedule) }
                ?: "Sem posição em tempo real neste momento",
        )
        val route = listOfNotNull(v?.origin?.name ?: schedule?.origin, v?.destination?.name ?: schedule?.destination).joinToString(" → ")
        views.setTextViewText(R.id.w_route, route)
        views.setViewVisibility(R.id.w_route, if (route.isBlank()) View.GONE else View.VISIBLE)
        views.setTextViewText(R.id.w_updated, "Atualizado ${now()}")
        views.setOnClickPendingIntent(R.id.w_root, openApp(context, 200 + id) { putExtra(MainActivity.EXTRA_OPEN_TRAIN, number) })
        views.setOnClickPendingIntent(R.id.w_refresh, refresh(context, TrainWidgetProvider::class.java, 300 + id))
        return views
    }

    // ---------- estação ----------

    private val rowIds = listOf(
        Triple(R.id.w_row1_time, R.id.w_row1_dest, R.id.w_row1_info),
        Triple(R.id.w_row2_time, R.id.w_row2_dest, R.id.w_row2_info),
        Triple(R.id.w_row3_time, R.id.w_row3_dest, R.id.w_row3_info),
        Triple(R.id.w_row4_time, R.id.w_row4_dest, R.id.w_row4_info),
    )
    private val rowContainers = listOf(R.id.w_row1, R.id.w_row2, R.id.w_row3, R.id.w_row4)

    private fun stationViews(context: Context, id: Int, code: String, name: String, arrivals: List<LiveArrival>?): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_station)
        views.setTextViewText(R.id.w_title, name)
        val items = arrivals.orEmpty()
            .filter { (TimeUtils.minutesUntil(it.etd ?: it.eta ?: it.departureTime ?: it.arrivalTime) ?: 0) >= -1 }
            .take(rowIds.size)
        rowIds.forEachIndexed { i, (t, d, info) ->
            val a = items.getOrNull(i)
            views.setViewVisibility(rowContainers[i], if (a == null) View.GONE else View.VISIBLE)
            if (a != null) {
                views.setTextViewText(t, a.departureTime ?: a.arrivalTime ?: "--:--")
                views.setTextViewText(d, "${a.destination?.name ?: "—"} · ${a.trainNumber}")
                val infoText = when {
                    a.suppressed -> "Suprimido"
                    (a.delayMinutes ?: 0) > 0 -> "+${a.delayMinutes} min"
                    a.platform != null -> "Linha ${a.platform}"
                    else -> ""
                }
                views.setTextViewText(info, infoText)
                val color = when {
                    a.suppressed -> pt.carril.app.ui.theme.BigDelay
                    (a.delayMinutes ?: 0) > 5 -> pt.carril.app.ui.theme.BigDelay
                    (a.delayMinutes ?: 0) > 0 -> pt.carril.app.ui.theme.SmallDelay
                    else -> pt.carril.app.ui.theme.Cancelled
                }
                views.setTextColor(info, color.toArgb())
            }
        }
        views.setViewVisibility(R.id.w_empty, if (items.isEmpty()) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.w_empty, if (arrivals == null) "Sem ligação" else "Sem comboios nas próximas horas")
        views.setTextViewText(R.id.w_updated, "Atualizado ${now()}")
        views.setOnClickPendingIntent(R.id.w_root, openApp(context, 200 + id) { putExtra(MainActivity.EXTRA_OPEN_STATION, code) })
        views.setOnClickPendingIntent(R.id.w_refresh, refresh(context, StationWidgetProvider::class.java, 300 + id))
        return views
    }

    // ---------- mapa ----------

    private fun mapViews(context: Context, id: Int, bmp: Bitmap?, vehicles: List<LiveVehicle>, focus: LiveVehicle?): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_map)
        if (bmp != null) views.setImageViewBitmap(R.id.w_map, bmp)
        val running = vehicles.count { it.status.isRunning && it.hasPosition }
        val caption = if (focus != null) {
            "Comboio ${focus.trainNumber} · ${TimeUtils.formatDelaySeconds(focus.delaySeconds) ?: "—"} · ${now()}"
        } else "$running comboios em circulação · ${now()}"
        views.setTextViewText(R.id.w_caption, caption)
        views.setOnClickPendingIntent(R.id.w_root, openApp(context, 200 + id) {
            putExtra(MainActivity.EXTRA_OPEN_MAP, true)
            focus?.let { putExtra(MainActivity.EXTRA_OPEN_TRAIN_ON_MAP, it.trainNumber) }
        })
        views.setOnClickPendingIntent(R.id.w_refresh, refresh(context, MapWidgetProvider::class.java, 300 + id))
        return views
    }

    /** Estilo minimalista para o widget: terra, água, fronteira, linhas férreas e cidades. */
    private fun widgetStyle(dark: Boolean): String {
        val land = if (dark) "#161A19" else "#F4F5F4"
        val water = if (dark) "#0E1F26" else "#D5E3E8"
        val border = if (dark) "#3A403E" else "#C3C8C6"
        val rail = if (dark) "#4E7A6C" else "#8A9290"
        val text = if (dark) "#A9B1AE" else "#5B6361"
        return """
        {
          "version": 8,
          "sources": { "openmaptiles": { "type": "vector", "url": "https://tiles.openfreemap.org/planet" } },
          "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
          "layers": [
            { "id": "bg", "type": "background", "paint": { "background-color": "$land" } },
            { "id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water", "paint": { "fill-color": "$water" } },
            { "id": "border", "type": "line", "source": "openmaptiles", "source-layer": "boundary",
              "filter": ["==", ["get", "admin_level"], 2], "paint": { "line-color": "$border", "line-width": 1 } },
            { "id": "rail", "type": "line", "source": "openmaptiles", "source-layer": "transportation",
              "filter": ["==", ["get", "class"], "rail"], "paint": { "line-color": "$rail", "line-width": 1 } },
            { "id": "city", "type": "symbol", "source": "openmaptiles", "source-layer": "place",
              "filter": ["==", ["get", "class"], "city"],
              "layout": { "text-field": ["get", "name"], "text-font": ["Noto Sans Regular"], "text-size": 9 },
              "paint": { "text-color": "$text", "text-halo-color": "$land", "text-halo-width": 1 } }
          ]
        }
        """.trimIndent()
    }

    private fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Mercator: posição em píxeis lógicos (tiles de 512) de uma coordenada. */
    private fun worldX(lon: Double, zoom: Double) = (lon + 180.0) / 360.0 * 512.0 * 2.0.pow(zoom)
    private fun worldY(lat: Double, zoom: Double): Double {
        val r = Math.toRadians(lat)
        return (1.0 - ln(tan(r) + 1.0 / kotlin.math.cos(r)) / PI) / 2.0 * 512.0 * 2.0.pow(zoom)
    }

    private suspend fun snapshot(
        context: Context,
        width: Int,
        height: Int,
        ratio: Float,
        center: LatLng,
        zoom: Double,
    ): Bitmap? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(25_000) {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                val options = MapSnapshotter.Options(width, height)
                    .withStyleBuilder(Style.Builder().fromJson(widgetStyle(isDark(context))))
                    .withCameraPosition(CameraPosition.Builder().target(center).zoom(zoom).build())
                    .withLogo(false)
                    .withPixelRatio(ratio)
                val snapshotter = MapSnapshotter(context, options)
                snapshotter.start(
                    { snapshot -> if (cont.isActive) cont.resume(snapshot.bitmap) },
                    { _ -> if (cont.isActive) cont.resume(null) },
                )
                cont.invokeOnCancellation { runCatching { snapshotter.cancel() } }
            }
        }
    }

    private suspend fun renderMap(
        context: Context,
        wDp: Int,
        hDp: Int,
        vehicles: List<LiveVehicle>,
        focus: LiveVehicle?,
        railLines: List<FloatArray>?,
    ): Bitmap? {
        val density = context.resources.displayMetrics.density
        val ratio = density
        // Tamanho real do widget em píxeis (limitado para respeitar o limite de memória dos widgets).
        val scaleDown = min(1f, 1400f / (maxOf(wDp, hDp) * density))
        val wPx = (wDp * density * scaleDown).toInt()
        val hPx = (hDp * density * scaleDown).toInt()
        val center: LatLng
        val zoom: Double
        if (focus != null) {
            center = LatLng(focus.latitude!!, focus.longitude!!)
            zoom = 10.5
        } else {
            center = LatLng(39.6, -8.0)
            // Portugal continental: ~3,6° de longitude por ~6,6° "Mercator" de latitude.
            zoom = min(log2(wDp * 360.0 / (3.8 * 512.0)), log2(hDp * 360.0 / (6.6 * 512.0))).coerceIn(4.0, 7.5)
        }

        // O MapSnapshotter pode interpretar o tamanho em pontos (× pixelRatio) ou em píxeis,
        // consoante a versão. Na primeira vez mede-se e guarda-se o modo correto.
        val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        var mode = prefs.getInt("snapshot_mode", 0) // 0 = desconhecido, 1 = pontos, 2 = píxeis
        var base = if (mode == 2) {
            snapshot(context, wPx, hPx, ratio * scaleDown, center, zoom)
        } else {
            snapshot(context, wDp, hDp, ratio * scaleDown, center, zoom)
        } ?: return null
        if (mode == 0) {
            mode = if (base.width >= wPx * 0.8f) 1 else 2
            prefs.edit().putInt("snapshot_mode", mode).apply()
            if (mode == 2) base = snapshot(context, wPx, hPx, ratio * scaleDown, center, zoom) ?: return null
        }
        if (base.width != wPx || base.height != hPx) {
            base = Bitmap.createScaledBitmap(base, wPx, hPx, true)
        }

        val bmp = base.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(bmp)
        // Escala entre píxeis lógicos (dp) e o bitmap final.
        val sx = bmp.width / wDp.toDouble()
        val sy = bmp.height / hDp.toDouble()
        val px = (sx.toFloat())
        val cx = worldX(center.longitude, zoom)
        val cy = worldY(center.latitude, zoom)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = 4f * px * (if (focus != null) 1.4f else 1f)
        // Rede ferroviária (se já estiver em cache), por baixo dos comboios.
        if (!railLines.isNullOrEmpty()) {
            val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (if (focus != null) 2.2f else 1.1f) * px
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = if (isDark(context)) 0xFF5F8F80.toInt() else 0xFF6C7472.toInt()
            }
            val path = Path()
            railLines.forEach { arr ->
                if (arr.size < 4) return@forEach
                for (k in 0 until arr.size / 2) {
                    val x = ((worldX(arr[2 * k + 1].toDouble(), zoom) - cx) + wDp / 2.0) * sx
                    val y = ((worldY(arr[2 * k].toDouble(), zoom) - cy) + hDp / 2.0) * sy
                    if (k == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
                }
            }
            canvas.drawPath(path, railPaint)
        }

        vehicles.filter { it.hasPosition && it.status.isRunning }.forEach { v ->
            val x = ((worldX(v.longitude!!, zoom) - cx) + wDp / 2.0) * sx
            val y = ((worldY(v.latitude!!, zoom) - cy) + hDp / 2.0) * sy
            if (x < -10 || y < -10 || x > bmp.width + 10 || y > bmp.height + 10) return@forEach
            val isFocus = focus != null && v.key == focus.key
            paint.style = Paint.Style.FILL
            paint.color = android.graphics.Color.WHITE
            canvas.drawCircle(x.toFloat(), y.toFloat(), (if (isFocus) r * 1.5f else r) + 1.5f * px, paint)
            paint.color = v.category.color.toArgb()
            canvas.drawCircle(x.toFloat(), y.toFloat(), if (isFocus) r * 1.5f else r, paint)
            if (isFocus && v.bearing != null) {
                paint.color = android.graphics.Color.WHITE
                canvas.save()
                canvas.rotate(v.bearing.toFloat(), x.toFloat(), y.toFloat())
                val s = r * 1.5f
                canvas.drawPath(Path().apply {
                    moveTo(x.toFloat(), (y - s * 0.6).toFloat())
                    lineTo((x + s * 0.45).toFloat(), (y + s * 0.4).toFloat())
                    lineTo(x.toFloat(), (y + s * 0.15).toFloat())
                    lineTo((x - s * 0.45).toFloat(), (y + s * 0.4).toFloat())
                    close()
                }, paint)
                canvas.restore()
            }
        }
        // Atribuição obrigatória do mapa base
        paint.color = if (isDark(context)) 0xCCFFFFFF.toInt() else 0xCC333333.toInt()
        paint.textSize = 8f * px
        canvas.drawText("© OpenStreetMap · OpenFreeMap", 6f * px, bmp.height - 6f * px, paint)
        return bmp
    }
}
