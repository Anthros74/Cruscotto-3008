package it.antonio.cruscotto

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.Application
import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Installs the crash recorder before anything else runs, including the Bluetooth receiver. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Diagnostics.install(this)
    }
}

object Diagnostics {
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ITALIAN)

    private fun file(ctx: Context) = File(ctx.filesDir, "crash.txt")

    private fun rev(ctx: Context): Long = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode } catch (e: Exception) { 0L }

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val sw = StringWriter(); error.printStackTrace(PrintWriter(sw))
                file(app).writeText("${fmt.format(Date())} · rev ${rev(app)} · thread ${thread.name}\n$sw".take(12000))
            } catch (e: Exception) { }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Small notes from places that recovered on their own (e.g. Android refusing the auto-start). */
    fun note(ctx: Context, what: String, e: Throwable? = null) {
        try {
            val f = File(ctx.filesDir, "notes.txt")
            val line = "${fmt.format(Date())} · $what" + (e?.let { " · ${it.javaClass.simpleName}: ${it.message}" } ?: "") + "\n"
            val old = if (f.exists()) f.readText().takeLast(4000) else ""
            f.writeText(old + line)
        } catch (x: Exception) { }
    }

    private fun reason(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH NATIVO"
        ApplicationExitInfo.REASON_ANR -> "NON RISPONDE (ANR)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "chiusa da te"
        ApplicationExitInfo.REASON_USER_STOPPED -> "arresto forzato"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "memoria piena"
        ApplicationExitInfo.REASON_EXIT_SELF -> "uscita normale"
        ApplicationExitInfo.REASON_SIGNALED -> "terminata dal sistema"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "troppe risorse"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dipendenza chiusa"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "errore all'avvio"
        else -> "altro ($r)"
    }

    /** Everything Android and the app recorded about recent stops, ready to read or to send. */
    fun report(ctx: Context): String {
        val sb = StringBuilder("Cruscotto 3008 · rev ${rev(ctx)}\n\n")
        sb.append("Ascolto notifiche: ${if (MediaListener.connected) "collegato" else "NON collegato"}\n")
        sb.append("Notifiche di Waze/Maps viste: ${MediaListener.navSeen}${if (MediaListener.lastNavPkg.isNotEmpty()) " (ultima da ${MediaListener.lastNavPkg})" else ""}\n")
        sb.append("Viaggio letto: ${Nav.trip?.let { "${it.app}, ${it.raw.take(120)}" } ?: "nessuno"}\n\n")
        try {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val exits = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 12)
            sb.append("Ultime chiusure (Android):\n")
            if (exits.isEmpty()) sb.append("  nessuna registrata\n")
            for (x in exits) {
                sb.append("  ${fmt.format(Date(x.timestamp))} · ${reason(x.reason)}")
                x.description?.let { sb.append(" · ").append(it.take(160)) }
                sb.append("\n")
                if (x.reason == ApplicationExitInfo.REASON_ANR) {
                    try {
                        x.traceInputStream?.bufferedReader()?.use { r ->
                            val main = r.readText().substringAfter("\"main\"", "").take(1500)
                            if (main.isNotEmpty()) sb.append("    main:").append(main.replace("\n", "\n    ")).append("\n")
                        }
                    } catch (e: Exception) { }
                }
            }
        } catch (e: Exception) { sb.append("Chiusure non leggibili: ${e.message}\n") }
        val crash = file(ctx)
        sb.append("\nUltimo crash dell'app:\n").append(if (crash.exists()) crash.readText() else "  nessuno\n")
        val notes = File(ctx.filesDir, "notes.txt")
        if (notes.exists()) sb.append("\nNote:\n").append(notes.readText())
        return sb.toString()
    }

    fun clear(ctx: Context) {
        file(ctx).delete(); File(ctx.filesDir, "notes.txt").delete()
    }
}
