package dev.nfckey.applock

import android.app.Notification
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Which notifications are asleep, so that ones you snoozed yourself are left alone. Remembers a number made from each
 * one's Android key and when it would wake by itself, and nothing of what it says.
 */
object Hidden {
    /** A safety net: if this app ever stopped working, Android would still bring them back. Longer locks extend it. */
    const val LONGEST = 12 * 3_600_000L
    private lateinit var prefs: SharedPreferences
    private val ends = mutableMapOf<Int, Long>()

    fun init(preferences: SharedPreferences) {
        prefs = preferences
        ends.clear()
        prefs.getString("hidden", null)?.let { s -> JSONObject(s).let { o -> o.keys().forEach { ends[it.toInt()] = o.getLong(it) } } }
    }

    @Synchronized fun has(sbn: StatusBarNotification) = sbn.key.hashCode() in ends
    @Synchronized fun endsSoon(sbn: StatusBarNotification) = ends[sbn.key.hashCode()]!! - System.currentTimeMillis() < LONGEST / 2
    @Synchronized fun add(sbn: StatusBarNotification) { ends[sbn.key.hashCode()] = System.currentTimeMillis() + LONGEST; save() }
    @Synchronized fun woke(all: List<StatusBarNotification>) { all.forEach { ends -= it.key.hashCode() }; save() }

    /**
     * Those not found asleep stay until their time is up: after a restart Android has lost the notification but not the
     * snooze, so the next one with the same key goes straight to sleep, and has to be woken too.
     */
    private fun save() {
        val now = System.currentTimeMillis()
        ends.values.removeAll { it < now }
        prefs.edit { putString("hidden", JSONObject(ends.mapKeys { it.key.toString() }).toString()) }
    }
}

/** How many notifications were hidden from each app. Only the count is kept, never what they said. */
object Missed {
    private lateinit var prefs: SharedPreferences
    private val flow = MutableStateFlow(emptyMap<String, Int>())
    val counts: StateFlow<Map<String, Int>> = flow
    private val last = mutableMapOf<String, Long>()
    /** The time on each one, so that one hidden again after a short unlock isn't counted twice. */
    private val counted = mutableMapOf<String, Long>()

    fun init(preferences: SharedPreferences) {
        prefs = preferences
        flow.value = prefs.getString("missed", null)?.let { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith(o::getInt) } }.orEmpty()
    }

    @Synchronized
    fun add(sbn: StatusBarNotification) {
        val n = sbn.notification
        // A group's heading and a moving progress bar aren't news.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0) return
        val now = SystemClock.elapsedRealtime()
        val again = last.put(sbn.key, now)?.let { now - it < 3_000 } == true
        // Android gives one that comes back a new post time, but its own time stays the same.
        val time = n.`when`.takeIf { it != 0L } ?: sbn.postTime
        val same = counted.put(sbn.key, time) == time
        if (!again && !same) save(flow.value + (sbn.packageName to (flow.value[sbn.packageName] ?: 0) + 1))
    }

    /** Android drops every notification in a restart, so then only the count is left. */
    fun lost(context: Context) = flow.value.isNotEmpty() && prefs.getInt("missedBoot", 0) != boots(context)
    private fun boots(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    fun hiding(context: Context) { if (flow.value.isEmpty()) prefs.edit { putInt("missedBoot", boots(context)) } }

    fun clear() = save(emptyMap())

    /** Marks the counts as seen, so that the next lock starts from zero. */
    fun seen() { if (flow.value.isNotEmpty()) prefs.edit { putBoolean("missedSeen", true) } }
    fun newLock() { if (prefs.getBoolean("missedSeen", false)) clear() }

    private fun save(counts: Map<String, Int>) {
        flow.value = counts
        prefs.edit { putString("missed", JSONObject(counts).toString()).putBoolean("missedSeen", false) }
    }
}

/** Shown once unlocked. Does nothing if nothing was hidden. */
@Composable
fun MissedCard() {
    val counts by Missed.counts.collectAsState()
    if (counts.isEmpty()) return
    LaunchedEffect(counts) { Missed.seen() }
    val context = LocalContext.current
    val pm = context.packageManager
    val text = remember(counts) {
        counts.entries.sortedByDescending { it.value }.mapNotNull { (pkg, n) ->
            runCatching { "${pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))} $n" }.getOrNull()
        }.joinToString(", ")
    }
    if (text.isNotEmpty()) Card("Notifications you missed", if (Missed.lost(context)) "$text. Your phone restarted during the lock, so open the apps to see them." else "$text. They're back with your other notifications.", "Got it", Missed::clear)
}
