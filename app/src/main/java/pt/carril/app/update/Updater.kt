package pt.carril.app.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import pt.carril.app.BuildConfig
import pt.carril.app.Config
import pt.carril.app.data.remote.Http
import pt.carril.app.util.AppJson
import java.io.File
import java.security.MessageDigest

/**
 * Atualizações sem Play Store: lê docs/app/version.json (escrito pela Action "Publicar versão"),
 * descarrega o APK do GitHub Releases, confirma o SHA-256 e abre o instalador do Android.
 * O Android só aceita a atualização se o APK estiver assinado com a mesma chave.
 */
object Updater {
    @Serializable
    data class Version(
        val versionCode: Int,
        val versionName: String,
        val date: String = "",
        val notes: List<String> = emptyList(),
        val apk: String,
        val sha256: String,
        val size: Long = 0,
        val minSdk: Int = 26,
    )

    sealed interface State {
        data object Idle : State
        data class Available(val v: Version) : State
        data class Downloading(val v: Version, val progress: Float) : State
        data class Failed(val v: Version?, val message: String) : State
        data object UpToDate : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private const val PREFS = "atualizacoes"
    private const val DAY = 24 * 3600_000L

    /** Procura uma versão nova (no máximo 1 vez por dia, a não ser que [force]). */
    suspend fun checkForUpdate(ctx: Context, force: Boolean = false) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("ultima", 0) < DAY) {
            prefs.getString("versao", null)?.let { cached ->
                runCatching { AppJson.decodeFromString(Version.serializer(), cached) }.getOrNull()?.let { publish(it) }
            }
            return
        }
        val v = runCatching { withContext(Dispatchers.IO) { fetch() } }.getOrElse {
            if (force) _state.value = State.Failed(null, "Não foi possível procurar atualizações. Verifica a ligação.")
            return
        }
        prefs.edit().putLong("ultima", now).putString("versao", AppJson.encodeToString(Version.serializer(), v)).apply()
        publish(v)
    }

    private fun publish(v: Version) {
        _state.value = if (v.versionCode > BuildConfig.VERSION_CODE && android.os.Build.VERSION.SDK_INT >= v.minSdk) State.Available(v) else State.UpToDate
    }

    private fun fetch(): Version {
        val req = Request.Builder().url(Config.VERSION_URL).header("Cache-Control", "no-cache").build()
        Http.client.newCall(req).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            return AppJson.decodeFromString(Version.serializer(), r.body!!.string())
        }
    }

    /** O APK só pode vir do GitHub Releases deste repositório. */
    internal fun trustedApk(url: String): Boolean =
        url.startsWith("${Config.REPO_URL}/releases/download/") && url.endsWith(".apk") && !url.contains("..")

    /** Descarrega, confirma o SHA-256 e abre o instalador. */
    suspend fun downloadAndInstall(ctx: Context, v: Version) {
        if (!trustedApk(v.apk)) { _state.value = State.Failed(v, "Endereço do ficheiro inválido."); return }
        _state.value = State.Downloading(v, 0f)
        val file = runCatching { withContext(Dispatchers.IO) { download(ctx, v) } }.getOrElse {
            _state.value = State.Failed(v, it.message ?: "Falhou o download.")
            return
        }
        _state.value = State.Available(v)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun download(ctx: Context, v: Version): File {
        val dir = File(ctx.cacheDir, "atualizacoes").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "carrilpt-${v.versionName.filter { it.isLetterOrDigit() || it == '.' }}.apk")
        val md = MessageDigest.getInstance("SHA-256")
        // Sem limite total de tempo: o APK tem vários MB e a ligação pode ser lenta.
        val client = Http.client.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url(v.apk).build()).execute().use { r ->
            check(r.isSuccessful) { "Falhou o download (HTTP ${r.code})." }
            val body = r.body!!
            val total = body.contentLength().takeIf { it > 0 } ?: v.size
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (total > 0) _state.value = State.Downloading(v, (done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        if (!hash.equals(v.sha256, ignoreCase = true)) {
            out.delete()
            error("O ficheiro descarregado não corresponde ao publicado. Tenta outra vez.")
        }
        return out
    }
}
