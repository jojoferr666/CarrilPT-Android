package pt.carril.app.widget

import android.content.Context

/** Configuração de cada widget (por appWidgetId). */
object WidgetPrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun setTrain(context: Context, id: Int, number: Int) =
        prefs(context).edit().putInt("train_$id", number).apply()

    fun train(context: Context, id: Int): Int? =
        prefs(context).getInt("train_$id", -1).takeIf { it > 0 }

    fun setStation(context: Context, id: Int, code: String, name: String) =
        prefs(context).edit().putString("station_$id", code).putString("station_name_$id", name).apply()

    fun station(context: Context, id: Int): Pair<String, String>? {
        val p = prefs(context)
        val code = p.getString("station_$id", null) ?: return null
        return code to (p.getString("station_name_$id", null) ?: code)
    }

    fun remove(context: Context, ids: IntArray) {
        val e = prefs(context).edit()
        ids.forEach { id -> e.remove("train_$id").remove("station_$id").remove("station_name_$id") }
        e.apply()
    }
}
