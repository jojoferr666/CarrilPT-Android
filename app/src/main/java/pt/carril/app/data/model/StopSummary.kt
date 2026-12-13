package pt.carril.app.data.model

/** Linha da lista resumida de paragens: uma paragem (índice) ou um grupo escondido ("Ver mais X paragens"). */
sealed interface StopRow {
    data class Stop(val index: Int) : StopRow
    data class Hidden(val from: Int, val to: Int) : StopRow { val count: Int get() = to - from + 1 }
}

/**
 * Resume as paragens de um comboio: a partida, as [around] antes e depois de [anchor]
 * (posição atual ou paragem do utilizador) e o destino. Até [threshold] paragens, todas.
 * Um grupo escondido de uma só paragem mostra-se (não vale um botão).
 */
fun summarizeStops(total: Int, anchor: Int?, around: Int = 2, threshold: Int = 8): List<StopRow> {
    if (total <= 0) return emptyList()
    if (total <= threshold) return (0 until total).map { StopRow.Stop(it) }
    val a = (anchor ?: 0).coerceIn(0, total - 1)
    val keep = sortedSetOf(0, total - 1).apply { for (i in a - around..a + around) if (i in 0 until total) add(i) }
    val out = ArrayList<StopRow>()
    var prev = -1
    for (i in keep) {
        val gap = i - prev - 1
        when {
            gap == 1 -> out += StopRow.Stop(prev + 1)
            gap > 1 -> out += StopRow.Hidden(prev + 1, i - 1)
        }
        out += StopRow.Stop(i)
        prev = i
    }
    return out
}
