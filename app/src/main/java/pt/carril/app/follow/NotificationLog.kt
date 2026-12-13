package pt.carril.app.follow

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Histórico do sininho (só no telemóvel; nada vai para o servidor).
 * Cada notificação que a app mostra fica aqui 30 dias. As do seguimento de um comboio ficam
 * agrupadas (group = "train:521:2026-12-13"): as principais à vista, as outras (paragens,
 * cada subida do atraso) no pormenor.
 */
object NotificationLog {
    enum class Kind { FOLLOW, TRIP, OCCURRENCE, IP_ALERT, NOTICE }

    @Serializable
    data class Entry(
        val id: Long,
        val at: Long,
        val kind: Kind,
        val title: String,
        val text: String,
        val main: Boolean = true,
        val group: String? = null,
        /** Ecrã a abrir ao tocar (rota da navegação) ou um endereço https. */
        val route: String? = null,
    )

    private const val FILE = "notificacoes.json"
    private const val KEEP_MS = 30L * 24 * 3600_000
    private const val MAX = 600
    private val json = Json { ignoreUnknownKeys = true }

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()
    private val _unseen = MutableStateFlow(0)
    /** Quantas há por ver (para o ponto no sininho). */
    val unseen: StateFlow<Int> = _unseen.asStateFlow()
    private var loaded = false

    private fun file(c: Context) = File(c.filesDir, FILE)
    private fun prefs(c: Context) = c.getSharedPreferences("notificacoes", Context.MODE_PRIVATE)

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val list = runCatching { json.decodeFromString(ListSerializer(Entry.serializer()), file(context).readText()) }.getOrDefault(emptyList())
        publish(context, list)
    }

    @Synchronized
    fun add(context: Context, kind: Kind, title: String, text: String, main: Boolean = true, group: String? = null, route: String? = null) {
        load(context)
        val now = System.currentTimeMillis()
        val e = Entry(now * 1000 + (_entries.value.size % 1000), now, kind, title.take(200), text.take(600), main, group, route)
        save(context, listOf(e) + _entries.value)
    }

    @Synchronized
    fun markSeen(context: Context) {
        prefs(context).edit().putLong("seen", System.currentTimeMillis()).apply()
        _unseen.value = 0
    }

    @Synchronized
    fun clear(context: Context) = save(context, emptyList())

    private fun save(context: Context, list: List<Entry>) {
        val kept = list.filter { it.at > System.currentTimeMillis() - KEEP_MS }.take(MAX)
        runCatching { file(context).writeText(json.encodeToString(ListSerializer(Entry.serializer()), kept)) }
        publish(context, kept)
    }

    private fun publish(context: Context, list: List<Entry>) {
        _entries.value = list
        val seen = prefs(context).getLong("seen", 0L)
        _unseen.value = list.count { it.at > seen && it.main }
    }
}
