package pt.carril.app.data.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import pt.carril.app.util.arr
import pt.carril.app.util.int
import pt.carril.app.util.long
import pt.carril.app.util.obj
import pt.carril.app.util.parseJson
import pt.carril.app.util.str
import java.time.LocalDate

/** Sessão do contribuidor (Supabase Auth). */
data class ContribSession(
    val accessToken: String,
    val refreshToken: String,
    /** epoch ms */
    val expiresAt: Long,
    val email: String?,
)

/** Unidade(s) indicadas pelo contribuidor para um comboio num dia. */
data class UnitContribution(
    val train: Int,
    val date: LocalDate,
    val units: List<String>,
    val model: String?,
    val author: String?,
    /** Hora de partida do serviço ("HH:mm"), quando conhecida. */
    val dep: String? = null,
    /** "carril" (contribuidor da CarrilPT) ou "trainstatus" (arquivado do trainstatus.pt). */
    val source: String = "carril",
    /** Quando foi indicada (ISO). */
    val reportedIso: String? = null,
    /** Nota do trainstatus (ex.: "Us", "Isolada"). */
    val note: String? = null,
) {
    val fromTrainStatus: Boolean get() = source == "trainstatus"
}

/** Ocorrência escrita pelo contribuidor. */
data class CarrilOccurrence(
    val id: Long,
    val createdIso: String?,
    val train: Int?,
    val station: String?,
    val text: String,
    val author: String?,
    val source: String = "carril",
) {
    val fromTrainStatus: Boolean get() = source == "trainstatus"
}

class AuthException(message: String) : Exception(message)

/**
 * Contribuições da CarrilPT guardadas no Supabase (tabelas do 03_contribuidor.sql).
 * Leitura com a chave pública; escrita só com a sessão de uma conta registada como contribuidor.
 */
class ContribApi(baseUrl: String, private val key: String) {
    private val base = baseUrl.trim().trimEnd('/')
    val enabled: Boolean get() = base.startsWith("http") && key.isNotBlank()

    private fun headers(token: String? = null): Map<String, String> = buildMap {
        put("apikey", key)
        put("Accept", "application/json")
        when {
            token != null -> put("Authorization", "Bearer $token")
            key.startsWith("eyJ") -> put("Authorization", "Bearer $key")
        }
    }

    // ---------- Autenticação ----------

    suspend fun signIn(email: String, password: String): ContribSession {
        val body = buildJsonObject { put("email", email.trim()); put("password", password) }.toString()
        val text = try {
            Http.postJson("$base/auth/v1/token?grant_type=password".toHttpUrl(), body, headers())
        } catch (e: HttpException) {
            throw AuthException(if (e.code == 400 || e.code == 401) "Email ou palavra-passe errados." else e.userMessage())
        }
        return parseSession(text)
    }

    suspend fun refresh(refreshToken: String): ContribSession {
        val body = buildJsonObject { put("refresh_token", refreshToken) }.toString()
        val text = Http.postJson("$base/auth/v1/token?grant_type=refresh_token".toHttpUrl(), body, headers())
        return parseSession(text)
    }

    suspend fun signOut(token: String) {
        runCatching { Http.send("POST", "$base/auth/v1/logout".toHttpUrl(), "{}", headers(token)) }
    }

    private fun parseSession(text: String): ContribSession {
        val o = parseJson(text).obj() ?: throw AuthException("Resposta inválida do servidor.")
        val access = o.str("access_token") ?: throw AuthException("Sessão inválida.")
        val refresh = o.str("refresh_token") ?: throw AuthException("Sessão inválida.")
        val expiresIn = o.long("expires_in") ?: 3600
        return ContribSession(access, refresh, System.currentTimeMillis() + expiresIn * 1000, o["user"].obj()?.str("email"))
    }

    /** A conta está registada em carril_contributors? Devolve o nome, ou null se não estiver. */
    suspend fun contributorName(token: String): String? {
        val h = headers(token)
        val ok = Http.postJson("$base/rest/v1/rpc/is_contributor".toHttpUrl(), "{}", h).trim()
        if (ok != "true") return null
        return Http.postJson("$base/rest/v1/rpc/contributor_name".toHttpUrl(), "{}", h).trim().trim('"').ifBlank { "CarrilPT" }
    }

    // ---------- Unidades ----------

    suspend fun units(train: Int, date: LocalDate): UnitContribution? {
        val url = "$base/rest/v1/public_units".toHttpUrl().newBuilder()
            .addQueryParameter("train", "eq.$train")
            .addQueryParameter("service_date", "eq.$date")
            .addQueryParameter("select", UNIT_COLS)
            .addQueryParameter("order", "source.asc")
            .build()
        return parseUnits(Http.get(url, headers())).firstOrNull()
    }

    /** Unidades indicadas num dia (para o histórico de material circulante). */
    suspend fun unitsOn(date: LocalDate): List<UnitContribution> {
        val url = "$base/rest/v1/public_units".toHttpUrl().newBuilder()
            .addQueryParameter("service_date", "eq.$date")
            .addQueryParameter("select", UNIT_COLS)
            .build()
        return parseUnits(Http.get(url, headers()))
    }

    /** Todas as vezes que uma unidade foi indicada (mais recentes primeiro). */
    suspend fun unitHistory(unit: String, limit: Int = 60): List<UnitContribution> {
        val url = "$base/rest/v1/public_units".toHttpUrl().newBuilder()
            .addQueryParameter("units", "cs.{\"${unit.replace("\"", "")}\"}")
            .addQueryParameter("select", UNIT_COLS)
            .addQueryParameter("order", "service_date.desc,dep.desc.nullslast,reported.desc")
            .addQueryParameter("limit", limit.toString())
            .build()
        return parseUnits(Http.get(url, headers()))
    }

    /** Unidades que fizeram um comboio, dia a dia (mais recentes primeiro). */
    suspend fun trainUnitHistory(train: Int, limit: Int = 60): List<UnitContribution> {
        val url = "$base/rest/v1/public_units".toHttpUrl().newBuilder()
            .addQueryParameter("train", "eq.$train")
            .addQueryParameter("select", UNIT_COLS)
            .addQueryParameter("order", "service_date.desc,source.asc")
            .addQueryParameter("limit", limit.toString())
            .build()
        return parseUnits(Http.get(url, headers()))
    }

    private fun parseUnits(text: String): List<UnitContribution> =
        (parseJson(text).arr() ?: JsonArray(emptyList())).mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            UnitContribution(
                train = o.int("train") ?: return@mapNotNull null,
                date = runCatching { LocalDate.parse(o.str("service_date")) }.getOrNull() ?: return@mapNotNull null,
                units = o["units"].arr()?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(),
                model = o.str("model"),
                author = o.str("author"),
                dep = o.str("dep"),
                source = o.str("source") ?: "carril",
                reportedIso = o.str("reported"),
                note = o.str("note"),
            )
        }

    suspend fun setUnits(token: String, train: Int, date: LocalDate, units: List<String>, model: String?, dep: String?) {
        val body = buildJsonObject {
            put("train", train)
            put("service_date", date.toString())
            put("units", buildJsonArray { units.forEach { add(it) } })
            put("model", model)
            put("dep", dep)
        }.toString()
        val url = "$base/rest/v1/carril_units".toHttpUrl().newBuilder().addQueryParameter("on_conflict", "train,service_date").build()
        Http.send("POST", url, body, headers(token) + ("Prefer" to "resolution=merge-duplicates,return=minimal"))
    }

    suspend fun deleteUnits(token: String, train: Int, date: LocalDate) {
        val url = "$base/rest/v1/carril_units".toHttpUrl().newBuilder()
            .addQueryParameter("train", "eq.$train")
            .addQueryParameter("service_date", "eq.$date")
            .build()
        Http.send("DELETE", url, null, headers(token))
    }

    // ---------- Ocorrências ----------

    suspend fun occurrences(limit: Int = 50, train: Int? = null): List<CarrilOccurrence> {
        val b = "$base/rest/v1/public_occurrences".toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,created,train,station,text,author,source")
            .addQueryParameter("order", "created.desc")
            .addQueryParameter("limit", limit.toString())
        if (train != null) b.addQueryParameter("train", "eq.$train")
        return (parseJson(Http.get(b.build(), headers())).arr() ?: JsonArray(emptyList())).mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            CarrilOccurrence(
                id = o.long("id") ?: return@mapNotNull null,
                createdIso = o.str("created"),
                train = o.int("train"),
                station = o.str("station"),
                text = o.str("text") ?: return@mapNotNull null,
                author = o.str("author"),
                source = o.str("source") ?: "carril",
            )
        }
    }

    /** Arquiva no Supabase o que o trainstatus mostra (repetidos são ignorados). */
    suspend fun archiveTrainStatus(token: String, occurrences: List<TsOccurrence>, units: List<TsUnit>) {
        fun iso(lisbon: String) = java.time.LocalDateTime.parse(lisbon.replace(' ', 'T'))
            .atZone(pt.carril.app.util.TimeUtils.Lisbon).toOffsetDateTime().toString()
        val h = headers(token) + ("Prefer" to "resolution=ignore-duplicates,return=minimal")
        if (occurrences.isNotEmpty()) {
            val body = buildJsonArray {
                occurrences.forEach { o ->
                    add(buildJsonObject {
                        put("train", o.train); put("service_date", o.serviceDate); put("published", iso(o.published))
                        put("text", o.text.take(1000)); put("author", o.author)
                    })
                }
            }.toString()
            val url = "$base/rest/v1/ts_occurrences".toHttpUrl().newBuilder().addQueryParameter("on_conflict", "train,published,author").build()
            Http.send("POST", url, body, h)
        }
        if (units.isNotEmpty()) {
            val body = buildJsonArray {
                units.forEach { u ->
                    add(buildJsonObject {
                        put("train", u.train); put("service_date", u.serviceDate); put("unit", u.unit)
                        put("note", u.note); put("published", iso(u.published)); put("author", u.author)
                    })
                }
            }.toString()
            val url = "$base/rest/v1/ts_units".toHttpUrl().newBuilder().addQueryParameter("on_conflict", "train,service_date,unit,published").build()
            Http.send("POST", url, body, h)
        }
    }

    private companion object {
        const val UNIT_COLS = "train,service_date,units,model,author,dep,source,reported,note"
    }

    suspend fun addOccurrence(token: String, text: String, train: Int?, station: String?) {
        val body = buildJsonObject {
            put("text", text.trim())
            put("train", train)
            put("station", station?.trim()?.ifBlank { null })
        }.toString()
        Http.send("POST", "$base/rest/v1/carril_occurrences".toHttpUrl(), body, headers(token) + ("Prefer" to "return=minimal"))
    }

    suspend fun deleteOccurrence(token: String, id: Long) {
        val url = "$base/rest/v1/carril_occurrences".toHttpUrl().newBuilder().addQueryParameter("id", "eq.$id").build()
        Http.send("DELETE", url, null, headers(token))
    }
}
