package pt.carril.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

/** Base comum: qualquer atualização pede um refresh ao WorkManager. */
abstract class BaseWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetUpdater.renderPlaceholder(context, manager, it, this::class.java) }
        WidgetWorker.runNow(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) WidgetWorker.runNow(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetPrefs.remove(context, appWidgetIds)
    }

    override fun onEnabled(context: Context) {
        WidgetWorker.schedule(context)
    }

    companion object {
        const val ACTION_REFRESH = "pt.carril.app.widget.REFRESH"
    }
}

/** Comboio favorito: atraso, estação atual / próxima paragem. */
class TrainWidgetProvider : BaseWidgetProvider()

/** Estação favorita: próximos comboios. */
class StationWidgetProvider : BaseWidgetProvider()

/** Mapa com os comboios em tempo real. */
class MapWidgetProvider : BaseWidgetProvider()
