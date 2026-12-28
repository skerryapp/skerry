package dev.nfckey.applock

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.concurrent.thread

data class Span(val start: Long, val end: Long)

/** Times in milliseconds. [screen] is null for a day this app has no record of. */
data class Day(val date: LocalDate, val locked: Long, val screen: Long?, val screenLocked: Long?)

/** Averages per day. Null when there is nothing to average. */
data class Average(val locked: Long?, val screen: Long?)

class UseEvent(val time: Long, val kind: Kind, val screen: String = "") {
    enum class Kind { OPEN, CLOSE, SCREEN_OFF }

    /** The app that [screen] belongs to. */
    val pkg get() = if (kind == Kind.SCREEN_OFF) "" else screen.substringBefore('/')
}

/** The stretches when some app was open on a lit screen. Overlapping screens count once. */
fun screenSpans(events: List<UseEvent>, now: Long): List<Span> {
    val open = mutableSetOf<String>()
    val spans = mutableListOf<Span>()
    var since = 0L
    for (e in events) {
        val was = open.isNotEmpty()
        when (e.kind) {
            UseEvent.Kind.OPEN -> open += e.screen
            UseEvent.Kind.CLOSE -> open -= e.screen
            UseEvent.Kind.SCREEN_OFF -> open.clear()
        }
        if (!was && open.isNotEmpty()) since = e.time
        if (was && open.isEmpty()) spans += Span(since, e.time)
    }
    if (open.isNotEmpty()) spans += Span(since, now)
    return spans
}

/** A stretch of being locked in one mode. [on] while it's still going. */
data class ModeSpan(val mode: String, val span: Span, val on: Boolean = false)

/** What the lines of [modeChange] add up to. */
fun modeSpans(lines: List<String>, now: Long): List<ModeSpan> {
    val changes = lines.mapNotNull { l -> l.substringBefore(',').toLongOrNull()?.let { it to l.substringAfter(',', "").split('\t').filter(String::isNotEmpty) } }
    return changes.flatMapIndexed { i, (start, modes) ->
        // The same mode may go on after another one joined or left.
        modes.filter { i == 0 || it !in changes[i - 1].second }.map { mode ->
            val end = changes.drop(i + 1).firstOrNull { mode !in it.second }?.first
            ModeSpan(mode, Span(start, end ?: now), end == null)
        }
    }.filter { it.span.end > it.span.start }
}

/** How long and when the phone was locked in [mode] during a day. */
class ModeTime(val mode: String, val times: List<ModeSpan>) { val total = times.sumOf { it.span.end - it.span.start } }

/** The modes used within [day], the longest first. Less than a minute doesn't count: that is a lock ended at once. */
fun modeTimes(all: List<ModeSpan>, day: Span) = all.mapNotNull { m -> m.span.cut(day)?.let { m.copy(span = it, on = m.on && it.end == m.span.end) } }
    .filter { it.span.end - it.span.start >= 60_000 }.groupBy { it.mode }.map { (mode, times) -> ModeTime(mode, times) }.sortedByDescending { it.total }

/** Time spent in one app during a day, and how much of it while locked. */
data class AppTime(val pkg: String, val total: Long, val locked: Long)

/** The apps used within [day], the most used first. Two side by side both count, so together they can be more than the screen time. */
fun appTimes(events: List<UseEvent>, locks: List<Span>, day: Span, now: Long) = events.map { it.pkg }.filter { it.isNotEmpty() }.distinct().map { pkg ->
    val inDay = screenSpans(events.filter { it.pkg == pkg || it.kind == UseEvent.Kind.SCREEN_OFF }, now).mapNotNull { it.cut(day) }
    AppTime(pkg, inDay.sumOf { it.end - it.start }, inDay.sumOf { locks.within(it) })
}.filter { it.total > 0 }.sortedByDescending { it.total }

/** The same for each hour of a day, by the clock on the wall. When the clocks go back, one hour comes twice. */
fun hourlyTimes(events: List<UseEvent>, locks: List<Span>, day: Span, now: Long, zone: ZoneId) =
    generateSequence(day.start) { it + 3_600_000 }.takeWhile { it < day.end }.toList().flatMap { start ->
        appTimes(events, locks, Span(start, minOf(start + 3_600_000, day.end)), now).map { Instant.ofEpochMilli(start).atZone(zone).hour to it }
    }

private fun Span.cut(window: Span) = Span(maxOf(start, window.start), minOf(end, window.end)).takeIf { it.end > it.start }

fun overlap(a: Span, b: Span) = (minOf(a.end, b.end) - maxOf(a.start, b.start)).coerceAtLeast(0)
fun List<Span>.within(window: Span) = sumOf { overlap(it, window) }

fun LocalDate.span(zone: ZoneId) = Span(atStartOfDay(zone).toInstant().toEpochMilli(), plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
fun Long.toDate(zone: ZoneId): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()
fun LocalDate.weekStart(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** Whole days only, because today would drag the average down. */
fun average(days: List<Day>, today: LocalDate, firstDay: LocalDate): Average {
    val whole = days.filter { it.date < today && it.date >= firstDay }
    val seen = whole.mapNotNull { it.screen }
    return Average(
        if (whole.isEmpty()) null else whole.sumOf { it.locked } / whole.size,
        if (seen.isEmpty()) null else seen.sum() / seen.size,
    )
}

/** Modes are only known from [modesFrom] on. */
class UsageReport(private val days: Map<LocalDate, Day>, val today: LocalDate, val firstDay: LocalDate, private val modes: List<ModeSpan>, val modesFrom: Long) {
    fun modes(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()) = modeTimes(modes, date.span(zone))

    fun day(date: LocalDate) = days[date] ?: Day(date, 0, null, null)
    fun week(monday: LocalDate) = (0L..6L).map { day(monday.plusDays(it)) }
    fun average(monday: LocalDate) = average(week(monday), today, firstDay)
}

/** Android forgets app use after a few days, so each finished day's totals, also for each app, are written down here, on this phone only. */
object Usage {
    const val HISTORY = "history.csv"
    /** See [modeChange]. */
    const val MODES = "modes.csv"
    /** See [lockEvent]. */
    const val EVENTS = "events.csv"
    /** What you did at each pause before an app: see [Breather.note]. */
    const val PAUSES = "pauses.csv"
    private const val DAYS = "screentime.csv"
    /**
     * "date,app,milliseconds,of which locked,hour", with a line for each hour in which the app was used. Up to 0.20 there
     * was no hour, and a line was for the whole day. Nothing shows it yet: it is there for a fuller Activity tab later.
     */
    private const val APPS = "apptime.csv"
    private const val LOOK_BACK = 9L
    private var collectedOn: LocalDate? = null

    fun allowed(context: Context) = context.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

    /** Called often by the background service; does real work once a day. */
    fun collectDaily(context: Context) {
        val today = LocalDate.now()
        if (collectedOn == today || !allowed(context)) return
        collectedOn = today
        thread { runCatching { load(context) } }
    }

    @Synchronized
    fun load(context: Context): UsageReport {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = now.toDate(zone)
        val state = Repo.state.value
        val locks = lines(context, HISTORY).mapNotNull { l ->
            l.split(',').let { p -> Span(p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null) }
        } + if (state.locked) listOf(Span(state.lockedAt, SteadyClock.now())) else emptyList()

        val saved = lines(context, DAYS).mapNotNull { l ->
            runCatching { l.split(',').let { p -> LocalDate.parse(p[0]) to (p[1].toLong() to p[2].toLong()) } }.getOrNull()
        }.toMap().toMutableMap()
        if (allowed(context)) {
            fun after(last: LocalDate?) = maxOf(today.minusDays(LOOK_BACK), last?.plusDays(1) ?: LocalDate.MIN)
            val fromDays = after(saved.keys.maxOrNull())
            val fromApps = after(lines(context, APPS).lastOrNull()?.let { runCatching { LocalDate.parse(it.substringBefore(',')) }.getOrNull() })
            val from = minOf(fromDays, fromApps)
            // Start a little early so that something open across midnight is seen being opened.
            val events = events(context, from.span(zone).start - 6 * 3_600_000, now)
            val spans = screenSpans(events, now)
            val known = events.firstOrNull()?.time ?: now
            generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.forEach { date ->
                val window = date.span(zone)
                if (known > window.start && date != today) return@forEach // Android no longer has the whole day
                if (date >= fromApps && date < today) File(context.filesDir, APPS).appendText(hourlyTimes(events, locks, window, now, zone).joinToString("") { (hour, it) -> "$date,${it.pkg},${it.total},${it.locked},$hour\n" })
                if (date < fromDays) return@forEach
                val inDay = spans.mapNotNull { it.cut(window) }
                val totals = inDay.sumOf { it.end - it.start } to inDay.sumOf { s -> locks.within(s) }
                saved[date] = totals
                if (date < today) File(context.filesDir, DAYS).appendText("$date,${totals.first},${totals.second}\n")
            }
        }
        val first = (locks.map { it.start.toDate(zone) } + saved.keys + today).min()
        val days = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= today }
            .associateWith { d -> Day(d, locks.within(d.span(zone)), saved[d]?.first, saved[d]?.second) }
        val modes = lines(context, MODES)
        return UsageReport(days, today, first, modeSpans(modes, SteadyClock.now()), modes.firstOrNull()?.substringBefore(',')?.toLongOrNull() ?: now)
    }

    /** How long each of [apps] was open today, for [Limits]. */
    fun today(context: Context, apps: List<String>): Map<String, Long> {
        if (apps.isEmpty() || !allowed(context)) return emptyMap()
        val now = System.currentTimeMillis()
        // Android moves its records along when the phone's clock is changed, so today moves along too.
        val off = now - SteadyClock.now()
        val day = SteadyClock.now().toDate(Repo.zone()).span(Repo.zone()).let { Span(it.start + off, it.end + off) }
        val events = events(context, day.start - 6 * 3_600_000, now)
        return apps.associateWith { pkg -> screenSpans(events.filter { it.pkg == pkg || it.kind == UseEvent.Kind.SCREEN_OFF }, now).sumOf { overlap(it, day) } }
    }

    fun read(context: Context, name: String) = runCatching { lines(context, name) }.getOrDefault(emptyList())

    private fun lines(context: Context, name: String) = File(context.filesDir, name).let { if (it.exists()) it.readLines() else emptyList() }

    private fun events(context: Context, from: Long, to: Long): List<UseEvent> {
        // The home screen and this app don't count as using your phone.
        val skip = Repo.homeScreens() + context.packageName
        val raw = context.getSystemService(UsageStatsManager::class.java).queryEvents(from, to) ?: return emptyList()
        val out = mutableListOf<UseEvent>()
        val e = UsageEvents.Event()
        while (raw.getNextEvent(e)) {
            val kind = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> if (e.packageName in skip) continue else UseEvent.Kind.OPEN
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> UseEvent.Kind.CLOSE
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> UseEvent.Kind.SCREEN_OFF
                else -> continue
            }
            out += UseEvent(e.timeStamp, kind, "${e.packageName}/${e.className}")
        }
        return out
    }
}
