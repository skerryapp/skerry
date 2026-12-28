package dev.nfckey.applock

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

const val LIMITS = "Daily time limits"

/** An app opens for this many [minutes] a day. From the moment [from] on it's [next] instead, where 0 means no limit anymore. */
data class Limit(val app: String, val minutes: Int, val next: Int? = null, val from: Long = 0, /** When it was set for an app without one. */ val added: Long = 0) {
    fun at(now: Long) = if (next != null && now >= from) next else minutes
}

private fun tomorrow(now: Long, zone: ZoneId) = now.toDate(zone).span(zone).end

/** How long a new limit can still be changed freely, for a tap by mistake. */
private const val SECOND_THOUGHTS = 5 * 60_000L

/** Less time counts at once. More time, or none at all (0), waits until tomorrow, so that it's no way out of today's limit. */
fun State.setLimit(app: String, minutes: Int, now: Long, zone: ZoneId): State {
    val limit = limits.find { it.app == app }
    val old = limit?.at(now) ?: 0
    val added = if (old == 0) now else limit!!.added
    // Without a key nothing is limited yet, so there is nothing to get out of.
    val looser = old > 0 && keys.isNotEmpty() && (minutes == 0 || minutes > old) && now - added > SECOND_THOUGHTS
    val new = if (looser) Limit(app, old, minutes, tomorrow(now, zone), added) else Limit(app, minutes, added = added).takeIf { minutes > 0 }
    return copy(limits = (limits.filter { it.app != app } + listOfNotNull(new)).sortedBy { it.app })
}

/** Brings the limits up to date. One for an app that was put in Always On since goes away tomorrow, like any other you take off. */
fun State.limitsDue(now: Long, zone: ZoneId): State {
    if (limits.isEmpty() && extraTime.isEmpty()) return this
    val due = copy(limits = limits.mapNotNull { l -> l.copy(minutes = l.at(now), next = null, from = 0).takeIf { it.minutes > 0 }?.let { if (l.next == null || now >= l.from) it else l } }, extraTime = extraTime.filterValues { it > now })
    return due.limits.filter { it.app in alwaysOn && it.next != 0 }.fold(due) { s, l -> s.setLimit(l.app, 0, now, zone) }
}

/** How many minutes a day [app] has now, or 0 if it has no limit. The car comes first, and without a key there is no way to get more, so there is no limit. */
fun State.limitFor(app: String, now: Long) = if (keys.isEmpty() || now < limitsOffUntil || isDriving) 0 else limits.find { it.app == app }?.at(now) ?: 0

/** Whether [app] had its time for today. [used] is in milliseconds. */
fun State.usedUp(app: String, used: Long, now: Long) = limitFor(app, now).let { it > 0 && used >= it * 60_000L } && now >= (extraTime[app] ?: 0)

/** What a key does for an app that had its time. */
fun State.moreTime(keyId: String?, app: String, now: Long) = if (keys.none { it.id == keyId }) this else copy(extraTime = extraTime + (app to now + DEFAULT_UNLOCK * 60_000L))

/** An emergency unlock, spent on the limits instead of on a lock. They are back tomorrow. */
fun State.liftLimits(month: String, now: Long, zone: ZoneId): State {
    val left = emergencyLeft(month)
    return if (left == 0) this else copy(limitsOffUntil = tomorrow(now, zone), emergencyMonth = month, emergencyUsed = EMERGENCY_PER_MONTH - left + 1)
}

/** Knows how long the apps with a limit were open today. Android counts, and this asks it now and then. Nothing is saved. */
object Limits {
    private const val STALE = 60_000L
    private val main = Handler(Looper.getMainLooper())
    private val counter = Executors.newSingleThreadExecutor()
    private var used = emptyMap<String, Long>()
    private var countedAt = 0L
    private var countedOn: LocalDate? = null
    private var counting = false
    /** The app with a limit that is open now, whose time goes on between two counts. */
    private var front: String? = null
    /** Whatever is open now, as counting takes a moment. */
    private var open: String? = null

    fun limited(pkg: String) = Repo.state.value.limitFor(pkg, SteadyClock.now()) > 0

    /** Whether [pkg] had its time for today, as far as is known. */
    fun over(pkg: String) = limited(pkg) && Repo.state.value.usedUp(pkg, soFar(pkg), SteadyClock.now()) && pkg !in Repo.neverBlock()

    /** Nothing yet after midnight, until it has been counted again. */
    private fun soFar(pkg: String) = if (countedOn != today()) 0 else (used[pkg] ?: 0) + if (pkg == front) SystemClock.elapsedRealtime() - countedAt else 0

    private fun today() = SteadyClock.now().toDate(Repo.zone())

    /** The apps that had their time for today. */
    fun allOver() = Repo.state.value.limits.map { it.app }.filter(::over)

    /** Called whenever [pkg] comes to the front, and every few seconds while it stays there. */
    fun seen(context: Context, pkg: String) {
        val now = SystemClock.elapsedRealtime()
        val limited = limited(pkg)
        open = pkg
        val opened = limited && pkg != front
        if (front != pkg) {
            front?.let { used = used + (it to soFar(it)) }
            front = null
        }
        if (limited && (opened || now - countedAt > STALE)) count(context)
    }

    private fun count(context: Context) {
        if (counting) return
        counting = true
        val app = context.applicationContext
        counter.execute {
            val apps = Repo.state.value.limits.map { it.app }
            val at = SystemClock.elapsedRealtime()
            val on = today()
            val found = runCatching { Usage.today(app, apps) }.getOrNull()
            main.post {
                counting = false
                if (found != null) { used = found; countedAt = at; countedOn = on; front = open?.takeIf(::limited) }
                BlockerService.recheck()
            }
        }
    }

    /** For the page with the limits. */
    fun fresh(context: Context) = runCatching { Usage.today(context, Repo.state.value.limits.map { it.app }) }.getOrDefault(emptyMap())
}

private val CHOICES = listOf(5, 10, 15, 20, 30, 45, 60, 90, 120, 180)

/** What one tap sets. */
private const val USUAL = 30

/** What it will be, if that was changed. */
fun Limit.later() = when (next) { null -> ""; 0 -> ", no limit from tomorrow"; else -> ", ${minutesLabel(next)} from tomorrow" }

@Composable
fun LimitsPage(a: MainActivity, state: State) {
    var query by remember { mutableStateOf("") }
    var choosing by remember { mutableStateOf<Entry?>(null) }
    val limited = state.limits.map { it.app }.toSet()
    val apps = rememberApps(state.alwaysOn - limited) { false }
    val allowed = remember(a.refresh) { Usage.allowed(a) }
    val used by produceState(emptyMap<String, Long>(), a.refresh, limited) { value = withContext(Dispatchers.IO) { Limits.fresh(a) } }
    val (with, without) = apps.filter { it.label.contains(query.trim(), true) }.partition { it.pkg in limited }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            Text(LIMITS, Modifier.padding(top = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Text(
                "When the time is up, the app is blocked until midnight. Your tag or printed code gives it ${minutesLabel(DEFAULT_UNLOCK)} more.", color = Muted,
            )
            if (!allowed) Box(Modifier.padding(top = 16.dp)) {
                Card("Turn on usage access first", "${BuildConfig.APP_NAME} needs it to know how long an app was open today. Find ${BuildConfig.APP_NAME} in the list and switch it on.", "Turn on", a::openUsageAccess)
            } else if (state.keys.isEmpty()) Text("Limits start once you've added a tag or a printed code.", Modifier.padding(top = 12.dp), color = Accent)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Search") }, singleLine = true)
        }
        val (suggested, rest) = without.partition { it.tempting }
        for ((title, group) in listOf("With a limit" to with, "Suggested" to suggested, "Other apps" to rest)) if (group.isNotEmpty()) {
            item(key = title) { Text(title, Modifier.padding(top = 12.dp, bottom = 8.dp), color = Accent, fontWeight = FontWeight.SemiBold) }
            items(group, key = { it.pkg }) { e ->
                val limit = state.limits.find { it.app == e.pkg }
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(e.icon, null, Modifier.size(40.dp))
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(e.label)
                        if (limit != null) Text("${minutesLabel(((used[e.pkg] ?: 0) / 60_000).toInt())} used today" + limit.later(), color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (limit != null) Button({ choosing = e }, enabled = allowed) { Text(minutesLabel(limit.minutes)) }
                    else OutlinedButton({ Repo.edit { it.setLimit(e.pkg, USUAL, SteadyClock.now(), Repo.zone()) } }, enabled = allowed) { Text("+ ${minutesLabel(USUAL)}") }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    choosing?.let { e ->
        val now = state.limits.find { it.app == e.pkg }.let { it?.next ?: it?.minutes ?: 0 }
        AlertDialog(
            onDismissRequest = { choosing = null },
            title = { Text("${e.label}, each day") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Less time counts right away. More time, or no limit, counts from tomorrow.", Modifier.padding(bottom = 8.dp))
                    (listOf(0) + CHOICES).forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().selectable(now == m, role = Role.RadioButton) { Repo.edit { it.setLimit(e.pkg, m, SteadyClock.now(), Repo.zone()) }; choosing = null }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(now == m, null)
                            Text(if (m == 0) "No limit" else minutesLabel(m), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ choosing = null }) { Text("Cancel") } },
        )
    }
}

/** What covers an app that had its time. [more] once your key gave it some. How to do that is in Help, as this isn't an invitation. */
@Composable
fun UsedUp(name: String, minutes: Int, more: Boolean, note: String?, onScan: (() -> Unit)?, onHome: () -> Unit, onOpen: () -> Unit) {
    Dial(locked = true)
    Spacer(Modifier.height(32.dp))
    Text(if (more) "${minutesLabel(DEFAULT_UNLOCK)} more for $name" else "$name is done for today", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    if (!more) Text(note ?: "You've had your ${minutesLabel(minutes)}. It opens again at midnight.", color = Muted, textAlign = TextAlign.Center)
    Spacer(Modifier.height(32.dp))
    if (more) {
        Button(onOpen) { Text("Open $name") }
        OutlinedButton(onHome) { Text("Not now") }
    } else {
        Button(onHome) { Text("Go to home screen") }
        if (onScan != null) TextButton(onScan) { Text(SCAN) }
    }
}
