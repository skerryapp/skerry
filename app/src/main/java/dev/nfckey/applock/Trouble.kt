package dev.nfckey.applock

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Process
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Keeps blocking going when something in this app goes wrong, and writes down what it was, for [Report].
 * Android stops restarting an app that crashes twice in a short time: app blocking then stays off until the phone is
 * restarted, and nothing in the app gets a chance to notice. An app that simply ends is started again within seconds.
 */
object Trouble {
    private const val FILE = "trouble.txt"
    private const val MOST = 60
    private const val FRAMES = 14
    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
        val android = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { note("Crashed: ${describe(e)}") }
            // Only while there is blocking to keep going. Otherwise Android's own message is the honest one.
            if (BlockerService.running || BackupService.running || runCatching { Repo.state.value.locked }.getOrDefault(false)) Process.killProcess(Process.myPid())
            else android?.uncaughtException(thread, e)
        }
    }

    /** One line, with the time. It never holds the name of an app you use. */
    @Synchronized
    fun note(what: String) {
        runCatching {
            val file = File(app.filesDir, FILE)
            val lines = (if (file.exists()) file.readLines() else emptyList()) + "${System.currentTimeMillis()} ${what.replace("\n", " | ")}"
            file.writeText(lines.takeLast(MOST).joinToString("\n", postfix = "\n"))
        }
    }

    /** For the work of the background services: one bad moment must not end the blocking. */
    inline fun guard(where: String, work: () -> Unit) = try { work() } catch (e: Exception) { note("Went on after an error in $where: ${describe(e)}") }

    /** What went wrong and where, without the message, as that could name an app. */
    fun describe(e: Throwable): String = generateSequence(e) { it.cause }.take(3).joinToString("\ncaused by ") { c ->
        c.javaClass.name + c.stackTrace.take(FRAMES).joinToString("") { "\n${it.className}.${it.methodName}:${it.lineNumber}" }
    }

    fun lines(zone: ZoneId = ZoneId.systemDefault()): List<String> = runCatching { File(app.filesDir, FILE).readLines() }.getOrDefault(emptyList())
        .mapNotNull { l -> l.substringBefore(' ').toLongOrNull()?.let { "${stamp(it, zone)}  ${l.substringAfter(' ').replace(" | ", "\n    ")}" } }

    fun stamp(at: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("d MMM HH:mm:ss", Locale.ENGLISH))

    /** Why Android says this app ended, the last few times. */
    fun endings(context: Context): List<String> = runCatching {
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 8).map { "${stamp(it.timestamp)}  ${reason(it.reason)}${it.description?.let { d -> " ($d)" }.orEmpty()}" }
    }.getOrDefault(emptyList())

    private fun reason(code: Int) = when (code) {
        ApplicationExitInfo.REASON_ANR -> "Didn't respond in time"
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "Crashed"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Closed to free memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Closed for using too much"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "Closed by you, or updated"
        ApplicationExitInfo.REASON_USER_STOPPED -> "User stopped"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "A permission changed"
        ApplicationExitInfo.REASON_SIGNALED -> "Ended by a signal"
        ApplicationExitInfo.REASON_EXIT_SELF -> "Ended itself"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "Something it relied on ended"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Didn't start"
        // Android 14 and later.
        15 -> "Switched off by Android or by you"
        16 -> "Updated"
        else -> "Closed by Android, reason $code"
    }
}
