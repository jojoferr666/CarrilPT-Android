package pt.carril.app.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import pt.carril.app.data.model.Occurrence
import pt.carril.app.data.model.TrainStatusHome

/**
 * Lê a página inicial pública do trainstatus.pt para obter as ocorrências recentes
 * (e, quando presentes no HTML, contribuições, comboios/estações mais pesquisados e
 * material circulante). O trainstatus.pt não tem API pública: isto é "best effort" e
 * deve ser usado com moderação e com autorização do autor do site.
 */
class TrainStatusWeb(private val baseUrl: String = BASE_URL) {

    suspend fun home(): TrainStatusHome {
        val html = Http.get(baseUrl.toHttpUrl(), mapOf("Accept" to "text/html"))
        val doc = Jsoup.parse(html, baseUrl)
        return TrainStatusHome(
            occurrences = section(doc, "accordion-one").flatMap { parseOccurrences(it) }.distinct(),
            contributions = section(doc, "accordion-two").filterNot(::isDescription),
            topTrains = section(doc, "accordion-three").filterNot(::isDescription),
            topStations = section(doc, "accordion-four").filterNot(::isDescription),
            rollingStock = section(doc, "accordion-five").filterNot(::isDescription),
        )
    }

    /** Devolve as linhas de texto de uma secção do acordeão. */
    private fun section(doc: Document, id: String): List<String> {
        val anchor: Element = doc.getElementById(id) ?: return emptyList()
        val container = anchor.closest(".accordion-item") ?: anchor.closest(".card") ?: anchor
        val body = container.selectFirst(".accordion-body, .accordion-collapse, .collapse, .card-body") ?: container
        val items = body.select("li, tr, .list-group-item, a[href], p")
            .filter { it.children().none { c -> c.tagName() in setOf("li", "tr", "p") } }
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
        val lines = if (items.isNotEmpty()) items else listOf(body.text())
        return lines.flatMap { it.split("||") }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun isDescription(line: String): Boolean {
        val l = line.lowercase()
        return listOf("mais pesquisad", "most searched", "most contributions", "mais contribui", "recentes", "recent ")
            .any { l.contains(it) } && !line.first().isDigit()
    }

    private fun parseOccurrences(line: String): List<Occurrence> {
        val m = OCCURRENCE.find(line) ?: return emptyList()
        val number = m.groupValues[1].toIntOrNull()
        var text = m.groupValues[2].trim()
        var author: String? = null
        val authorMatch = AUTHOR.find(text)
        if (authorMatch != null) {
            author = authorMatch.groupValues[1].trim().takeIf { it.isNotEmpty() }
            text = text.removeRange(authorMatch.range).trim()
        }
        if (text.isEmpty()) return emptyList()
        return listOf(Occurrence(number, text, author))
    }

    companion object {
        const val BASE_URL = "https://trainstatus.pt/"
        private val OCCURRENCE = Regex("""^\s*(\d{1,6})\s*\|\s*(.+)$""")
        private val AUTHOR = Regex("""\(([^()]{2,60})\)\s*$""")
    }
}
