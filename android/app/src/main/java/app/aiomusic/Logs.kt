package app.aiomusic

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogLine(val time: String, val level: String, val tag: String, val msg: String, val ts: Long = 0L)

object Logs {
    const val AUTO = "auto"

    val lines = mutableStateListOf<LogLine>()
    var verbose by mutableStateOf(false)
    var autoVerbose by mutableStateOf(false)
    private var file: File? = null
    private var dir: File? = null
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private const val KEEP_MS = 20 * 60_000L
    private const val MAX_LINES = 6000
    private const val MAX_FILE = 256 * 1024L

    private fun encode(l: LogLine): String {
        val m = l.msg.replace("\r", "").replace("\n", " | ").replace('\t', ' ')
        return "${l.ts}\t${l.time}\t${l.level}\t${l.tag}\t$m"
    }

    private fun decode(s: String): LogLine? {
        val p = s.split("\t", limit = 5)
        if (p.size < 5) return null
        val ts = p[0].toLongOrNull() ?: return null
        return LogLine(p[1], p[2], p[3], p[4], ts)
    }

    private fun keptFromFile(f: File, now: Long): List<LogLine> =
        f.readLines().mapNotNull { decode(it) }.filter { it.ts >= now - KEEP_MS }

    fun init(dir: File, verboseOn: Boolean) {
        verbose = verboseOn
        dir.mkdirs()
        this.dir = dir
        autoVerbose = File(dir, "auto_verbose").exists()
        val f = File(dir, "museio.log")
        file = f
        try {
            val kept = if (f.exists()) keptFromFile(f, System.currentTimeMillis()) else emptyList()
            f.writeText(kept.joinToString("") { encode(it) + "\n" })
            lines.clear()
            lines.addAll(kept)
        } catch (_: Exception) {
        }
        i("app", "Museio started (alpha)")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, ex ->
            try {
                val frames = ex.stackTrace.take(8).joinToString(" <- ")
                val cause = ex.cause?.let { " | caused by ${it.javaClass.name}: ${it.message}" }.orEmpty()
                add("ERROR", "crash", "Crash on thread ${t.name}: ${ex.javaClass.name}: ${ex.message} at $frames$cause")
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, ex)
        }
    }

    private fun add(level: String, tag: String, msg: String) {
        val now = System.currentTimeMillis()
        val line = LogLine(SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(now)), level, tag, msg, now)
        synchronized(lock) {
            try {
                val f = file
                if (f != null) {
                    f.appendText(encode(line) + "\n")
                    if (f.length() > MAX_FILE) {
                        val kept = keptFromFile(f, now)
                        f.writeText(kept.joinToString("") { encode(it) + "\n" })
                    }
                }
            } catch (_: Exception) {
            }
        }
        main.post {
            lines.add(line)
            val cutoff = now - KEEP_MS
            while (lines.isNotEmpty() && (lines.size > MAX_LINES || lines[0].ts < cutoff)) lines.removeAt(0)
        }
    }

    fun i(tag: String, msg: String) = add("INFO", tag, msg)
    fun w(tag: String, msg: String) = add("WARN", tag, msg)
    fun e(tag: String, msg: String) = add("ERROR", tag, msg)
    fun v(tag: String, msg: String) {
        if (verbose) add("DEBUG", tag, msg)
    }

    fun va(msg: String) {
        if (autoVerbose) add("DEBUG", AUTO, msg)
    }

    fun changeAutoVerbose(on: Boolean) {
        autoVerbose = on
        try {
            val m = File(dir ?: return, "auto_verbose")
            if (on) m.writeText("1") else m.delete()
        } catch (_: Exception) {
        }
    }

    fun clear() {
        synchronized(lock) {
            try {
                file?.writeText("")
            } catch (_: Exception) {
            }
        }
        main.post { lines.clear() }
    }

    fun text(minutes: Int = 20, tag: String? = null): String {
        val cutoff = System.currentTimeMillis() - minutes * 60_000L
        return lines.filter { it.ts >= cutoff && (tag == null || it.tag == tag) }
            .joinToString(System.lineSeparator()) { "${it.time} ${it.level} ${it.tag}: ${it.msg}" }
    }
}
