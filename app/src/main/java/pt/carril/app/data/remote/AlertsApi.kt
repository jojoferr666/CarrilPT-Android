package pt.carril.app.data.remote

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

enum class AlertLevel { SUSPENDED, CONDITIONED, NORMALIZED, INFO }

/** Alerta ferroviário da página servicos.infraestruturasdeportugal.pt/pt-pt/alertas. */
data class RailAlert(
    val title: String,
    val link: String,
    val summary: String?,
    val level: AlertLevel,
    val line: String?,
    /** Quando a app viu este alerta pela 1.ª vez (a página da IP não tem data de publicação). */
    val firstSeen: Long? = null,
)

data class IpAlert(
    val title: String,
    val link: String,
    val publishedAt: ZonedDateTime?,
    val summary: String?,
    val isRail: Boolean,
)

/**
 * Avisos da Infraestruturas de Portugal: feed RSS da categoria
 * "Alertas / Avisos / Condicionamentos" (inclui ferrovia e rodovia; a app filtra os ferroviários).
 */
class AlertsApi {

    /**
     * Lê a lista de alertas ferroviários (2 páginas) e o primeiro parágrafo de cada um.
     * A página é HTML normal (Drupal): cada alerta é um link para /pt-pt/alertas/ferrovia/<slug>.
     */
    suspend fun railAlerts(): List<RailAlert> = coroutineScope {
        val pages = listOf(RAIL_ALERTS_PAGE, "$RAIL_ALERTS_PAGE?page=1").map { url ->
            async { runCatching { Http.get(url.toHttpUrl(), mapOf("Accept" to "text/html")) }.getOrNull() }
        }.awaitAll()
        if (pages.all { it == null }) throw java.io.IOException("Não foi possível obter os alertas da IP")
        val links = LinkedHashMap<String, String>()
        pages.filterNotNull().forEach { html ->
            val doc = Jsoup.parse(html, RAIL_ALERTS_BASE)
            doc.select("a[href*=/alertas/ferrovia/]").forEach { a ->
                val href = a.absUrl("href").ifBlank { a.attr("href") }
                val text = a.text().trim()
                if (href.isNotBlank() && text.isNotBlank() && !text.equals("Saiba mais", true)) {
                    links.putIfAbsent(href.substringBefore('#'), text)
                }
            }
        }
        val gate = Semaphore(4)
        links.entries.take(20).mapIndexed { i, (link, title) ->
            async {
                val summary = if (i < 12) gate.withPermit { runCatching { summaryOf(link, title) }.getOrNull() } else null
                RailAlert(title = title, link = link, summary = summary, level = levelOf(title), line = lineOf(title))
            }
        }.awaitAll()
    }

    private suspend fun summaryOf(link: String, title: String): String? {
        val doc = Jsoup.parse(Http.get(link.toHttpUrl(), mapOf("Accept" to "text/html")), link)
        val main = doc.selectFirst("main, article, .node__content, .region-content") ?: doc.body()
        return main.select("p")
            .map { it.text().trim() }
            .filter { it.length > 25 && it != title && !it.startsWith("Voltar") && !it.contains("©") && !it.contains("cookies", true) }
            .take(2)
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
            ?.take(320)
    }

    private fun levelOf(title: String): AlertLevel {
        val t = title.lowercase()
        return when {
            "normaliz" in t || "retomad" in t || "restabelec" in t || "reabert" in t || "reposta" in t -> AlertLevel.NORMALIZED
            "suspens" in t || "interromp" in t || "interdi" in t || "cortad" in t -> AlertLevel.SUSPENDED
            "condicion" in t || "constrang" in t || "perturba" in t || "limita" in t || "via única" in t -> AlertLevel.CONDITIONED
            else -> AlertLevel.INFO
        }
    }

    private fun lineOf(title: String): String? =
        Regex("""(Linha|Ramal|Concordância) d[aoe]s? [A-ZÁÉÍÓÚÂÊÔÃÕÇ][\wÀ-ÿ-]*(?: [A-ZÁÉÍÓÚÂÊÔÃÕÇ][\wÀ-ÿ-]*)?""").find(title)?.value

    suspend fun ipAlerts(): List<IpAlert> {
        val xml = Http.get(IP_FEED.toHttpUrl(), mapOf("Accept" to "application/rss+xml, application/xml, text/xml"))
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        return doc.select("item").map { item ->
            val title = item.selectFirst("title")?.text()?.trim().orEmpty()
            val link = item.selectFirst("link")?.text()?.trim().orEmpty()
            val date = item.selectFirst("pubDate")?.text()?.trim()?.let {
                runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME) }.getOrNull()
            }
            val summary = item.selectFirst("description")?.text()
                ?.let { Jsoup.parse(it).text() }
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != title }
            val category = item.select("category").joinToString(" ") { it.text() }
            IpAlert(
                title = title,
                link = link,
                publishedAt = date,
                summary = summary?.take(280),
                isRail = RAIL.containsMatchIn("$title $category ${summary.orEmpty()}"),
            )
        }.filter { it.title.isNotEmpty() }
    }

    companion object {
        const val IP_FEED = "https://www.infraestruturasdeportugal.pt/pt-pt/taxonomy/term/446/feed"
        const val IP_ALERTS_PAGE = "https://www.infraestruturasdeportugal.pt/pt-pt/taxonomy/term/446"
        const val CP_ALERTS_PAGE = "https://www.cp.pt/avisos"
        const val RAIL_ALERTS_BASE = "https://servicos.infraestruturasdeportugal.pt"
        const val RAIL_ALERTS_PAGE = "https://servicos.infraestruturasdeportugal.pt/pt-pt/alertas"

        private val RAIL = Regex(
            """ferrovi|comboio|\blinha d[aoe]s?\b|\bramal\b|esta[çc][ãa]o|catenária|catenaria|apeadeiro|\bcp\b|fertagus|passagem de nível""",
            RegexOption.IGNORE_CASE,
        )
    }
}
