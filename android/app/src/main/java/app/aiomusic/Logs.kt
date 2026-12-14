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

data class LogLine(val time: String, val level: String, val tag: String, val msg: String)

object Logs {
    val lines = mutableStateListOf<LogLine>()
    var verbose by mutableStateOf(false)
    private var file: File? = null
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private const val MAX = 600
    private const val MAX_FILE = 512 * 1024L

    fun init(dir: File, verboseOn: Boolean) {
        verbose = verboseOn
        dir.mkdirs()
        val f = File(dir, "museio.log")
        file = f
        try {
            if (f.exists() && f.length() > MAX_FILE) f.writeText("")
        } catch (_: Exception) {
        }
        i("app", "Museio started (alpha)")
    }

    private fun add(level: String, tag: String, msg: String) {
        val line = LogLine(SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date()), level, tag, msg)
        synchronized(lock) {
            try {
                file?.appendText("${line.time} ${line.level} ${line.tag}: ${line.msg}" + System.lineSeparator())
            } catch (_: Exception) {
            }
        }
        main.post {
            lines.add(line)
            while (lines.size > MAX) lines.removeAt(0)
        }
    }

    fun i(tag: String, msg: String) = add("INFO", tag, msg)
    fun w(tag: String, msg: String) = add("WARN", tag, msg)
    fun e(tag: String, msg: String) = add("ERROR", tag, msg)
    fun v(tag: String, msg: String) {
        if (verbose) add("DEBUG", tag, msg)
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

    fun text(): String = lines.joinToString(System.lineSeparator()) { "${it.time} ${it.level} ${it.tag}: ${it.msg}" }
}
