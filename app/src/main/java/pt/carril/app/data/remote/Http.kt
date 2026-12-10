package pt.carril.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, message: String) : IOException(message)

object Http {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 CarrilPT/1.4"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun get(url: HttpUrl, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "pt-PT,pt;q=0.9,en;q=0.8")
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} em ${url.host}")
                body
            }
        }

    /** POST com corpo JSON (usado para as funções do Supabase). */
    /** Conteúdo binário (ex.: miniatura de uma foto). */
    suspend fun bytes(url: HttpUrl): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} em ${url.host}")
            response.body?.bytes() ?: throw IOException("Resposta vazia")
        }
    }

    suspend fun postJson(url: HttpUrl, json: String, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/json")
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .post(json.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} em ${url.host}")
                body
            }
        }

    /** Pedido genérico (POST/PATCH/DELETE) com corpo JSON opcional; usado na escrita de contribuições. */
    suspend fun send(method: String, url: HttpUrl, json: String?, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val body = json?.toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .apply { if (json != null) header("Content-Type", "application/json") }
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .method(method, body)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} em ${url.host}: ${text.take(200)}")
                text
            }
        }

    /** Cliente para descargas grandes e lentas (ex.: rede ferroviária do OpenStreetMap). */
    private val slowClient: OkHttpClient by lazy {
        client.newBuilder()
            .readTimeout(150, TimeUnit.SECONDS)
            .callTimeout(240, TimeUnit.SECONDS)
            .build()
    }

    /** Descarrega para um ficheiro (em streaming, sem carregar tudo em memória). */
    suspend fun download(url: HttpUrl, target: java.io.File) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        slowClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpException(response.code, "HTTP ${response.code} em ${url.host}")
            val body = response.body ?: throw IOException("Resposta vazia")
            target.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
    }
}

fun Throwable.userMessage(): String = when (this) {
    is HttpException -> when (code) {
        404 -> "Sem resultados."
        429 -> "Demasiados pedidos. Tenta novamente daqui a pouco."
        in 500..599 -> "O serviço está indisponível de momento."
        else -> "Erro do servidor ($code)."
    }
    is java.net.UnknownHostException -> "Sem ligação à internet."
    is java.net.SocketTimeoutException -> "O servidor demorou demasiado a responder."
    is IOException -> "Erro de rede. Verifica a tua ligação."
    else -> message ?: "Ocorreu um erro inesperado."
}
