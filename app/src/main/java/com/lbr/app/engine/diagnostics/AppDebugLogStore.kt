package com.lbr.app.engine.diagnostics

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Persistent rolling debug logger and uncaught crash recorder.
 * Always sanitizes API keys, auth tokens, and raw GPS coordinates before persisting or exporting.
 */
object AppDebugLogStore {
    private const val LOGS_DIR = "logs"
    private const val SHARED_LOGS_DIR = "shared_logs"
    private const val DEBUG_LOG_FILE = "lbr_debug.log"
    private const val CRASH_LOG_FILE = "last_crash.log"
    private const val MAX_DEBUG_LOG_BYTES = 200_000L
    private const val TRIM_TARGET_BYTES = 120_000
    private const val MAX_MEMORY_LINES = 200

    private val initialized = AtomicBoolean(false)
    private val fileLock = Any()
    private val memoryRing = ArrayDeque<String>()

    @Volatile
    private var logDir: File? = null

    @Volatile
    private var appDeviceHeader: String = "Unknown device"

    private val _hasCrashLog = MutableStateFlow(false)
    val hasCrashLog: StateFlow<Boolean> = _hasCrashLog.asStateFlow()

    private val _entryCount = MutableStateFlow(0)
    val entryCount: StateFlow<Int> = _entryCount.asStateFlow()

    private val keyRegex = Regex("AIza[0-9A-Za-z\\-_]{20,}")
    private val headerRegex = Regex("(?i)(x-goog-api-key\\s*[:=]\\s*)\\S+")
    private val bearerRegex = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._\\-]+")
    private val gpsRegex = Regex("-?\\d{1,2}\\.\\d{4,}\\s*,\\s*-?\\d{1,3}\\.\\d{4,}")

    fun init(context: Context) {
        val appContext = context.applicationContext
        val dir = File(appContext.filesDir, LOGS_DIR).apply { mkdirs() }
        synchronized(fileLock) {
            logDir = dir
            appDeviceHeader = buildDeviceHeader(appContext)
            refreshStateLocked()
        }

        if (initialized.compareAndSet(false, true)) {
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    writeCrash(thread.name, throwable)
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    internal fun initForTest(dir: File) {
        synchronized(fileLock) {
            logDir = dir.apply { mkdirs() }
            appDeviceHeader = "UnitTest Device"
            memoryRing.clear()
            refreshStateLocked()
        }
    }

    fun i(tag: String, message: String) {
        appendEntry("I", tag, message, null)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        appendEntry("W", tag, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        appendEntry("E", tag, message, throwable)
    }

    internal fun recordCrashForTest(threadName: String, throwable: Throwable) {
        writeCrash(threadName, throwable)
    }

    private fun writeCrash(threadName: String, throwable: Throwable) {
        val ts = formatTimestamp(System.currentTimeMillis())
        val stack = formatStackTrace(throwable)
        val report = sanitize(
            buildString {
                appendLine("Crash Time: $ts")
                appendLine("Thread: $threadName")
                appendLine("Device/App: $appDeviceHeader")
                appendLine("Exception: ${throwable::class.java.name}: ${throwable.message.orEmpty()}")
                appendLine(stack)
            }.trimEnd()
        )
        synchronized(fileLock) {
            val dir = logDir
            if (dir != null) {
                runCatching {
                    dir.mkdirs()
                    File(dir, CRASH_LOG_FILE).writeText(report)
                }
            }
            _hasCrashLog.value = true
        }
        appendEntry("E", "CRASH", "Uncaught exception on thread '$threadName'", throwable)
    }

    private fun appendEntry(level: String, tag: String, message: String, throwable: Throwable?) {
        val ts = formatTimestamp(System.currentTimeMillis())
        val cleanMsg = sanitize(message)
        val line = buildString {
            append("[$ts] [$level] [$tag] $cleanMsg")
            if (throwable != null) {
                append('\n')
                append(sanitize(formatStackTrace(throwable)))
            }
        }
        synchronized(fileLock) {
            memoryRing.addLast(line)
            while (memoryRing.size > MAX_MEMORY_LINES) {
                memoryRing.removeFirst()
            }
            val dir = logDir
            if (dir != null) {
                runCatching {
                    dir.mkdirs()
                    val file = File(dir, DEBUG_LOG_FILE)
                    file.appendText(line + "\n")
                    if (file.length() > MAX_DEBUG_LOG_BYTES) {
                        val bytes = file.readBytes()
                        val start = (bytes.size - TRIM_TARGET_BYTES).coerceAtLeast(0)
                        val trimmed = String(bytes, start, bytes.size - start, Charsets.UTF_8)
                        val firstNewline = trimmed.indexOf('\n')
                        val cleanTail = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed
                        file.writeText(cleanTail)
                    }
                }
            }
            _entryCount.value += 1
        }
    }

    fun readCrashLog(): String? = synchronized(fileLock) {
        val file = logDir?.let { File(it, CRASH_LOG_FILE) } ?: return null
        if (!file.exists() || !file.isFile) return null
        runCatching { sanitize(file.readText()) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun readDebugLog(maxBytes: Int = 48_000): String = synchronized(fileLock) {
        val file = logDir?.let { File(it, DEBUG_LOG_FILE) }
        val raw = if (file != null && file.exists() && file.isFile) {
            runCatching {
                val bytes = file.readBytes()
                if (bytes.size <= maxBytes) {
                    String(bytes, Charsets.UTF_8)
                } else {
                    val start = bytes.size - maxBytes
                    val tail = String(bytes, start, maxBytes, Charsets.UTF_8)
                    val nl = tail.indexOf('\n')
                    if (nl >= 0) "...(older entries truncated)...\n" + tail.substring(nl + 1) else tail
                }
            }.getOrDefault("")
        } else {
            memoryRing.joinToString("\n")
        }
        sanitize(raw).trim()
    }

    fun clearLogs() {
        synchronized(fileLock) {
            memoryRing.clear()
            logDir?.let { dir ->
                runCatching { File(dir, DEBUG_LOG_FILE).delete() }
                runCatching { File(dir, CRASH_LOG_FILE).delete() }
            }
            _hasCrashLog.value = false
            _entryCount.value = 0
        }
    }

    fun sanitize(raw: String): String {
        return raw
            .replace(keyRegex, "[REDACTED_KEY]")
            .replace(headerRegex, "$1[REDACTED]")
            .replace(bearerRegex, "$1[REDACTED]")
            .replace(gpsRegex, "[REDACTED_GPS]")
    }

    fun buildExportReport(
        appVersion: String,
        deviceSummary: String,
        settingsSummary: String,
        healthLines: List<String>,
        deliveryReport: String
    ): String {
        val now = formatTimestamp(System.currentTimeMillis())
        val crash = readCrashLog()
        val debugLog = readDebugLog()
        return sanitize(
            buildString {
                appendLine("LBR Debug Diagnostic Report")
                appendLine("Generated: $now")
                appendLine("App Version: $appVersion")
                appendLine("Device: $deviceSummary")
                appendLine()
                appendLine("=== SETTINGS SUMMARY (NO SECRETS) ===")
                appendLine(settingsSummary.ifBlank { "(none)" })
                appendLine()
                appendLine("=== REMINDER HEALTH ===")
                if (healthLines.isEmpty()) {
                    appendLine("(none)")
                } else {
                    healthLines.forEach { appendLine(it) }
                }
                appendLine()
                appendLine("=== LAST CRASH REPORT ===")
                appendLine(crash ?: "(no crash recorded)")
                appendLine()
                appendLine("=== DELIVERY & PROBE EVENTS ===")
                appendLine(deliveryReport.ifBlank { "(none)" })
                appendLine()
                appendLine("=== PERSISTENT DEBUG LOG ===")
                appendLine(debugLog.ifBlank { "(no debug entries recorded)" })
            }.trimEnd()
        )
    }

    fun shareDebugLog(context: Context, reportText: String): Result<Unit> = runCatching {
        val cleanText = sanitize(reportText)
        val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val shareIntent = runCatching {
            val dir = File(context.cacheDir, SHARED_LOGS_DIR).apply { mkdirs() }
            val outFile = File(dir, "lbr-debug-log-$ts.txt")
            outFile.writeText(cleanText, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "LBR Debug Log ($ts)")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrElse { err ->
            w("DebugLog", "FileProvider share failed, falling back to EXTRA_TEXT", err)
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "LBR Debug Log ($ts)")
                putExtra(Intent.EXTRA_TEXT, cleanText)
            }
        }
        val chooser = Intent.createChooser(shareIntent, "Export LBR Debug Log").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun refreshStateLocked() {
        val crashFile = logDir?.let { File(it, CRASH_LOG_FILE) }
        _hasCrashLog.value = crashFile != null && crashFile.exists() && crashFile.length() > 0L
    }

    private fun buildDeviceHeader(context: Context): String {
        val pkgInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val versionName = pkgInfo?.versionName ?: "unknown"
        val versionCode = if (pkgInfo == null) {
            -1L
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        return "LBR $versionName ($versionCode) | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
    }

    private fun formatTimestamp(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(ms))

    private fun formatStackTrace(throwable: Throwable): String {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        throwable.printStackTrace(pw)
        pw.flush()
        return sw.toString().trimEnd()
    }
}
