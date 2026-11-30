package pt.carril.app.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import pt.carril.app.data.model.Occurrence
import pt.carril.app.data.model.TrainStatusHome

/**
 * Lê a página inicial pública do trainstatus.pt.
 *
 * Não depende de IDs/classes do HTML (que mudam): lê o texto da página e corta-o
 * pelos títulos das secções ("Recent Occurrences", "Recent Contributions", …),
 * em inglês ou português. As entradas vêm no formato "61260 | Quintãs 16:37 (Nome) || …".
 * O trainstatus.pt não tem API pública: isto é "best effort" e deve ser usado com moderação.
 */
class TrainStatusWeb(private val baseUrl: String = BASE_URL) {

    suspend fun home(): TrainStatusHome {
        val html = Http.get(
            baseUrl.toHttpUrl(),
            mapOf("Accept" to "text/html,application/xhtml+xml", "Accept-Language" to "pt-PT,pt;q=0.9"),
        )
        val text = Jsoup.parse(html, baseUrl).body().text()
        val occurrencesText = slice(text, OCCURRENCES)
        val occurrences = (occurrencesText ?: text)
            .split("||")
            .flatMap { parseOccurrences(it) }
            .distinct()
        return TrainStatusHome(
            occurrences = occurrences,
            contributions = lines(slice(text, CONTRIBUTIONS)),
            topTrains = lines(slice(text, TOP_TRAINS)),
            topStations = lines(slice(text, TOP_STATIONS)),
            rollingStock = lines(slice(text, ROLLING_STOCK)),
        )
    }

    /** Texto entre o título de uma secção e o título seguinte. */
    private fun slice(text: String, titles: List<String>): String? {
        val lower = text.lowercase()
        // lastIndexOf: o mesmo título pode aparecer antes no menu de navegação.
        val hits = titles.map { t -> t to lower.lastIndexOf(t) }.filter { it.second >= 0 }
        val (title, start) = hits.maxByOrNull { it.second } ?: return null
        val afterTitle = start + title.length
        val end = ALL_TITLES.map { lower.indexOf(it, afterTitle) }.filter { it > afterTitle }.minOrNull() ?: text.length
        return text.substring(afterTitle, end).trim()
    }

    private fun lines(section: String?): List<String> =
        section.orEmpty()
            .split("||")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isDescription(it) }
            .take(30)

    private fun isDescription(line: String): Boolean {
        val l = line.lowercase()
        return DESCRIPTIONS.any { l.startsWith(it) }
    }

    private fun parseOccurrences(chunk: String): List<Occurrence> =
        OCCURRENCE.findAll(chunk).mapNotNull { m ->
            val number = m.groupValues[1].toIntOrNull()
            var body = m.groupValues[2].trim()
            var author: String? = null
            AUTHOR.find(body)?.let { a ->
                author = a.groupValues[1].trim().takeIf { it.isNotEmpty() }
                body = body.removeRange(a.range).trim()
            }
            if (body.isEmpty()) null else Occurrence(number, body, author)
        }.toList()

    companion object {
        const val BASE_URL = "https://trainstatus.pt/"

        private val OCCURRENCES = listOf("recent occurrences", "ocorrências recentes", "ocorrencias recentes")
        private val CONTRIBUTIONS = listOf("recent contributions", "contribuições recentes", "contribuicoes recentes")
        private val TOP_TRAINS = listOf("top trains", "comboios mais pesquisados")
        private val TOP_STATIONS = listOf("top stations", "estações mais pesquisadas", "estacoes mais pesquisadas")
        private val ROLLING_STOCK = listOf("rolling stock", "material circulante")
        private val OTHER = listOf("user login", "login", "android", "search train", "pesquisar comboio")
        private val ALL_TITLES = OCCURRENCES + CONTRIBUTIONS + TOP_TRAINS + TOP_STATIONS + ROLLING_STOCK + OTHER

        private val DESCRIPTIONS = listOf("the most", "os mais", "as mais", "most ", "mais ")

        /** "61260 | Quintãs 16:37 (Joana Oliveira)" */
        private val OCCURRENCE = Regex("""(\d{2,6})\s*\|\s*([^|]+?)(?=\s*\d{2,6}\s*\||$)""")
        private val AUTHOR = Regex("""\(([^()]{2,60})\)\s*$""")
    }
}
