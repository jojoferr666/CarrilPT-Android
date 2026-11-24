package pt.carril.app.ui.navigation

import android.net.Uri

enum class TrainListMode(val title: String) {
    ALL("Comboios"),
    RUNNING("Em circulação"),
    CANCELED("Comboios suprimidos"),
    SPECIAL("Comboios especiais"),
    DELAYED("Comboios atrasados"),
}

object Routes {
    const val HOME = "home"
    const val MAP = "map?train={train}"
    const val STATIONS = "stations"
    const val MORE = "more"

    const val TRAIN = "train/{number}?date={date}"
    const val STATION = "station/{code}"
    const val TRAINS = "trains/{mode}"
    const val OCCURRENCES = "occurrences"
    const val ROLLING_STOCK = "rollingstock"
    const val UNIT = "unit/{unit}"
    const val CONTRIBUTIONS = "contributions"
    const val CONTRIBUTE = "contribute?train={train}&date={date}"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val PRIVACY = "privacy"
    const val CONTACT = "contact"

    fun map(train: Int? = null) = if (train == null) "map" else "map?train=$train"
    fun train(number: Int, date: String? = null) = "train/$number" + (date?.let { "?date=$it" } ?: "")
    fun station(code: String) = "station/${Uri.encode(code)}"
    fun trains(mode: TrainListMode) = "trains/${mode.name}"
    fun unit(unit: String) = "unit/${Uri.encode(unit)}"
    fun contribute(train: Int? = null, date: String? = null): String {
        val params = buildList {
            if (train != null) add("train=$train")
            if (date != null) add("date=$date")
        }
        return "contribute" + if (params.isEmpty()) "" else "?" + params.joinToString("&")
    }

    val topLevel = setOf(HOME, MAP, STATIONS, MORE)
}
