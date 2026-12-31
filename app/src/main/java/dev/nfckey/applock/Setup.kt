package dev.nfckey.applock

import android.content.Context
import android.net.Uri
import android.security.advancedprotection.AdvancedProtectionManager
import android.os.Build
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.json.JSONObject

/** What moves to a new phone: your keys, modes, schedules and devices. Not the lock itself, nor the emergency unlocks already used. */
// "gray" and "night" are only in files from up to 0.32.
private val MOVES = listOf("modes", "selected", "schedules", "cars", "keys", "alwaysOn", "islandHome", "driving", "drivingOffUntil", "drivingFilled", "listening", "listeningFilled", "pauseApps", "toDo", "gray", "night", "nightCalls", "limits")
private const val MARK = "skerrySetup"

fun State.setupFile(): String = JSONObject(toJson()).let { all ->
    JSONObject().put(MARK, 1).also { o -> MOVES.forEach { o.put(it, all.opt(it)) } }.toString(2)
}

/** This phone's state with the setup in [file], or null if it isn't one of our files. */
fun State.withSetup(file: String, now: Long, zone: java.time.ZoneId): State? = runCatching {
    val from = JSONObject(file)
    require(from.has(MARK))
    val longest = offFor(MAX_DAYS_OFF, now, zone)
    State.fromJson(JSONObject(toJson()).also { o -> MOVES.forEach { if (from.has(it)) o.put(it, from.get(it)) else o.remove(it) } }.toString()).let { s ->
        // A setup saved before its first key was added shouldn't take this phone's key away.
        s.copy(keys = s.keys.ifEmpty { keys }, schedules = s.schedules.map { it.copy(offUntil = minOf(it.offUntil, longest)) }, cars = s.cars.map { it.copy(offUntil = minOf(it.offUntil, longest)) })
    }
}.getOrNull()

object SetupFile {
    const val NAME = "skerry-setup.json"
    private const val MOST = 1_000_000

    fun save(context: Context, to: Uri) = runCatching {
        context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(Repo.state.value.setupFile().toByteArray()) }
    }.isSuccess

    /** Null if it can't be read or isn't a setup file. */
    fun read(context: Context, from: Uri): String? = runCatching {
        // Someone could pick a huge file by mistake.
        context.contentResolver.openAssetFileDescriptor(from, "r")!!.use { require(it.length < MOST) }
        String(context.contentResolver.openInputStream(from)!!.use { it.readBytes() }).takeIf { Repo.state.value.withSetup(it, SteadyClock.now(), Repo.zone()) != null }
    }.getOrNull()

    fun use(file: String) {
        Repo.setUp { it, now, zone -> it.withSetup(file, now, zone)?.openLists(Repo::apps)?.holdSchedules(now, zone) ?: it }
        Repo.fillBuiltIn()
    }
}

/** The page with both files. */
const val FILES = "Save or move your setup"

@Composable
fun MoveScreen(a: MainActivity) = Page(
    FILES, "To move to a new phone, put your setup in a file, copy it there and load it. It holds your modes and their times, driving, headphones, extras and tags, so the same tags keep working.",
) {
    a.message?.let { Text(it, color = Accent) }
    Card("On this phone", "Makes a file where you choose, such as Downloads or a memory stick. Anyone with the file can see your setup, but can't unlock your phone with it.", "Make a setup file", a::saveSetup)
    Card("On the new phone", "Install ${BuildConfig.APP_NAME} there and turn on app blocking first. Pair your Bluetooth devices again too.", "Load a setup", a::loadSetup)
    AppListCard(a)
    a.setup?.let { file ->
        AlertDialog(
            onDismissRequest = { a.setup = null },
            title = { Text("Replace this phone's setup?") },
            text = { Text("The modes, their times, Bluetooth devices and tags on this phone are replaced by the ones in the file. If one of those devices is connected now, your phone locks right away.") },
            confirmButton = { TextButton(onClick = { Night.forget(a); SetupFile.use(file); Night.set(a, Repo.state.value); Repo.lookForRoutines(); a.setup = null; a.message = "Your setup is loaded." }) { Text("Replace") } },
            dismissButton = { TextButton(onClick = { a.setup = null }) { Text("Cancel") } },
        )
    }
}

/** An Android security setting, off unless someone turns it on. From Android 17 it stops blockers like this one. */
fun advancedProtection(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
    runCatching { context.getSystemService(AdvancedProtectionManager::class.java).isAdvancedProtectionEnabled }.getOrDefault(false)
