package pt.carril.app.util

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Guarda o último erro fatal num ficheiro local (sem enviar nada para lado nenhum), para o
 * utilizador o poder copiar em Definições → "Último erro" e reportar o problema.
 */
object CrashLog {
    private const val FILE = "last_crash.txt"

    fun install(context: Context, version: String) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                val text = buildString {
                    append("CarrilPT ").append(version).append('\n')
                    append("Quando: ").append(java.time.ZonedDateTime.now()).append('\n')
                    append("Android ").append(android.os.Build.VERSION.RELEASE)
                        .append(" · ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append('\n')
                    lastScreen?.let { append("Ecrã: ").append(it).append('\n') }
                    append("Thread: ").append(thread.name).append("\n\n")
                    append(sw.toString().take(20_000))
                }
                File(app.filesDir, FILE).writeText(text)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Ecrã aberto no momento (ex.: "comboio 529 · 2026-12-01"), para contexto do erro. */
    @Volatile var lastScreen: String? = null

    fun read(context: Context): String? = File(context.filesDir, FILE).takeIf { it.exists() }?.readText()

    fun clear(context: Context) { File(context.filesDir, FILE).delete() }
}
