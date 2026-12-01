package pt.carril.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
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
/** Ocorrência do trainstatus com a hora de publicação ("yyyy-MM-dd HH:mm", hora de Lisboa). */
data class TsOccurrence(val train: Int, val serviceDate: String, val published: String, val text: String, val author: String)

/** Unidade indicada no trainstatus para um comboio num dia (ex.: "1907", nota "Us"). */
data class TsUnit(val train: Int, val serviceDate: String, val unit: String, val note: String?, val published: String, val author: String)

class TrainStatusWeb(private val baseUrl: String = BASE_URL) {

    /** As listas recentes só respondem dentro de uma sessão (cookie da página inicial), como no browser. */
    private val sessionClient by lazy {
        Http.client.newBuilder().cookieJar(object : CookieJar {
            private val jar = HashMap<String, Cookie>()
            @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { cookies.forEach { jar[it.name] = it } }
            @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> =
                jar.values.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }
        }).build()
    }

    /** Ocorrências e contribuições recentes, com data e hora (as mesmas que o site mostra na página inicial). */
    suspend fun recentActivity(): Pair<List<TsOccurrence>, List<TsUnit>> = withContext(Dispatchers.IO) {
        fun get(path: String, ajax: Boolean): String {
            val request = Request.Builder().url(baseUrl + path)
                .header("User-Agent", Http.USER_AGENT)
                .header("Accept-Language", "pt-PT,pt;q=0.9")
                .apply {
                    if (ajax) {
                        header("X-Requested-With", "XMLHttpRequest")
                        header("Accept", "application/json, text/javascript, */*; q=0.01")
                        header("Referer", baseUrl)
                    }
                }
                .build()
            return sessionClient.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code} em trainstatus.pt")
                r.body?.string().orEmpty()
            }
        }
        get("", ajax = false)
        val occ = parseOccurrenceRows(ajaxHtml(get("occurrencesmain", ajax = true)))
        val units = parseContributionRows(ajaxHtml(get("contributionsmain", ajax = true)))
        occ to units
    }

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

    /**
     * Unidade que fez um serviço, segundo as contribuições da comunidade TrainStatus
     * (página pública trainstatus.pt/train/{n}; não precisa de sessão iniciada).
     * Devolve null se ninguém contribuiu (a página mostra então o material típico, ex. "UTD 592").
     */
    suspend fun contributedUnit(train: Int, date: java.time.LocalDate): String? {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("train").addPathSegment(train.toString())
            .addQueryParameter("date", date.toString())
            .build()
        val html = Http.get(url, mapOf("Accept" to "text/html,application/xhtml+xml"))
        return parseContributedUnit(html)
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

        /** As listas vêm como uma string JSON com HTML; sem sessão o site devolve uma página de erro. */
        fun ajaxHtml(body: String): String =
            runCatching { kotlinx.serialization.json.Json.parseToJsonElement(body).let { (it as kotlinx.serialization.json.JsonPrimitive).content } }
                .getOrDefault("")

        /** `<tr onclick="window.location='/train/804?date=2026-12-01'"><td>804 | 0457 | 2026-12-01 19:50 | Nome</td>` */
        private val ROW = Regex("""/train/(\d+)\?date=(\d{4}-\d{2}-\d{2})[^>]*>\s*<td>(.*?)</td>""", RegexOption.DOT_MATCHES_ALL)
        private val STAMP = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""")

        private fun rows(html: String, unescape: (String) -> String): List<Triple<Int, String, List<String>>> =
            ROW.findAll(html).mapNotNull { m ->
                val text = unescape(m.groupValues[3].replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ").replace(Regex("<[^>]+>"), ""))
                    .replace(Regex("\\s+"), " ").trim()
                val train = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                Triple(train, m.groupValues[2], text.split(" | ").map { it.trim() })
            }.toList()

        private val htmlUnescape: (String) -> String = { org.jsoup.parser.Parser.unescapeEntities(it, false) }

        /** "585 | 2026-12-01 09:58 | texto | Autor" */
        fun parseOccurrenceRows(html: String, unescape: (String) -> String = htmlUnescape): List<TsOccurrence> =
            rows(html, unescape).mapNotNull { (train, date, p) ->
                if (p.size < 4 || !STAMP.matches(p[1])) return@mapNotNull null
                TsOccurrence(train, date, p[1], p.subList(2, p.size - 1).joinToString(" | "), p.last())
            }

        /** "92204 | 1907 Us | 2026-12-01 19:54 | Autor" */
        fun parseContributionRows(html: String, unescape: (String) -> String = htmlUnescape): List<TsUnit> =
            rows(html, unescape).mapNotNull { (train, date, p) ->
                if (p.size < 4 || !STAMP.matches(p[p.size - 2])) return@mapNotNull null
                val unitText = p.subList(1, p.size - 2).joinToString(" ").trim()
                val unit = unitText.substringBefore(' ').takeIf { it.isNotBlank() && it.length <= 20 } ?: return@mapNotNull null
                TsUnit(train, date, unit, unitText.substringAfter(' ', "").trim().ifBlank { null }, p[p.size - 2], p.last())
            }

        /** Primeiro ícone "tram" seguido do texto da unidade: "0457" (contribuída) ou "UTD 592" (típica). */
        private val UNIT = Regex(""">\s*tram\s*</span>\s*([^<]{1,30})<""")

        fun parseContributedUnit(html: String): String? {
            val raw = UNIT.find(html)?.groupValues?.get(1)?.trim()?.replace("&nbsp;", " ")?.trim() ?: return null
            // Só números de unidade (ex.: "0457", "2296", "592.2xx"); modelos genéricos ficam de fora.
            val digits = raw.filter { it.isDigit() }
            return raw.takeIf { digits.length >= 3 && raw.none { it.isLetter() } }
        }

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
