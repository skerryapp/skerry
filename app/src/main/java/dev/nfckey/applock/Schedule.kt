package dev.nfckey.applock

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.random.Random

data class Block(val start: Long, val end: Long) {
    val length get() = end - start
}

/**
 * Locks between [from] and [to] (minutes after midnight) on [days]. An end at or before the start
 * means the next morning. With [total] above zero it instead locks for that many minutes a day, split
 * into surprise locks of different lengths inside those hours, none longer than [longest].
 */
data class Schedule(
    val id: String,
    val days: Set<DayOfWeek>,
    val from: Int,
    val to: Int,
    val total: Int = 0,
    val longest: Int = 45,
    val seed: Long = 0,
    val mode: String = FIRST_MODE,
    val offUntil: Long = 0,
    /** The only day it locks, for an outing planned ahead. Then [days] says nothing, and [State.reconcile] drops it once it's over. */
    val once: LocalDate? = null,
) {
    fun on(now: Long) = now >= offUntil
    val random get() = total > 0
    /** Every day around the clock. */
    val always get() = once == null && !random && from == to && days.size == 7
    val windowMinutes get() = if (to > from) to - from else to - from + 24 * 60
    private val fewest get() = (total + longest - 1) / longest
    val fits get() = !random || total + GAP * (fewest - 1) <= windowMinutes

    /**
     * Whether both lock the whole time during some of the same hours. Surprise locks never count: they may come at any
     * moment in their hours, and saying more would give them away.
     */
    fun overlaps(o: Schedule): Boolean {
        if (random || o.random || always != o.always) return false
        // An outing takes the place of any mode, so only another outing can be in its way.
        if (once != null || o.once != null) return once != null && o.once != null && ZoneOffset.UTC.let { z -> window(once, z).let { a -> o.window(o.once, z).let { b -> a.start < b.end && b.start < a.end } } }
        // Minutes since Monday began. Sunday night runs on into Monday.
        fun Schedule.starts() = days.map { (it.value - 1) * DAY + from }
        return starts().any { a -> o.starts().any { b -> (b - a).mod(7 * DAY) < windowMinutes || (a - b).mod(7 * DAY) < o.windowMinutes } }
    }

    /** Always gives the same answer for the same day, so restarting the phone can't reroll it. */
    fun blocksOn(date: LocalDate, zone: ZoneId): List<Block> {
        if (once != null) return listOfNotNull(window(date, zone).takeIf { date == once })
        if (date.dayOfWeek !in days || !fits) return emptyList()
        fun at(minute: Int) = at(date, minute, zone)
        if (!random) return listOf(window(date, zone))
        val rng = Random(seed xor (date.toEpochDay() * 1_000_003))
        fun spare(parts: List<Int>) = windowMinutes - total - GAP * (parts.size - 1)
        // Very full days may not have room for many short locks; then use as few as possible, all about the same.
        val parts = generateSequence { split(rng) }.take(20).find { spare(it) >= 0 } ?: List(fewest) { total / fewest + if (it < total % fewest) 1 else 0 }
        var used = from
        return List(parts.size) { rng.nextInt(spare(parts) + 1) }.sorted().mapIndexed { i, wait ->
            val start = used + wait
            used += parts[i] + GAP
            Block(at(start), at(start + parts[i]))
        }
    }

    private fun at(date: LocalDate, minute: Int, zone: ZoneId) = date.atStartOfDay().plusMinutes(minute.toLong()).atZone(zone).toInstant().toEpochMilli()
    fun window(date: LocalDate, zone: ZoneId) = Block(at(date, from, zone), at(date, from + windowMinutes, zone))

    /** Random lengths that add up to [total]. */
    private fun split(rng: Random): List<Int> {
        val parts = mutableListOf<Int>()
        var left = total
        while (left > 0) {
            val most = minOf(longest, left)
            var part = if (most <= SHORTEST) most else rng.nextInt(SHORTEST, most + 1)
            // Don't leave a scrap too short to be worth a lock.
            if (left - part in 1 until SHORTEST) part = if (left <= longest) left else left - SHORTEST
            parts += part
            left -= part
        }
        return parts.shuffled(rng)
    }

    fun blockAt(now: Long, zone: ZoneId, blocks: (LocalDate) -> List<Block> = { blocksOn(it, zone) }): Block? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return listOf(today.minusDays(1), today).flatMap(blocks).filter { now in it.start until it.end }.maxByOrNull { it.end }
    }

    /** Names one of its locks, so that it can be told from the next. */
    fun reasonId(b: Block) = "schedule:$id:${b.start}"

    /** The name of the lock due right now, if any. */
    fun current(now: Long, zone: ZoneId) = if (on(now)) blockAt(now, zone)?.let(::reasonId) else null

    fun over(now: Long, zone: ZoneId) = once != null && window(once, zone).end <= now

    fun title() = if (always) "All the time" else "${once?.let(::day) ?: daysLabel(days)}, ${clock(from)} to ${clock(to)}"
    fun subtitle() = if (random) "By surprise: ${minutesLabel(total)} a day, up to ${minutesLabel(minOf(longest, total))} each" else "The whole time"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("days", JSONArray(days.map { it.value }.sorted()))
        .put("from", from).put("to", to).put("total", total).put("longest", longest).put("seed", seed).put("mode", mode).put("offUntil", offUntil).put("once", once?.toString())

    companion object {
        const val SHORTEST = 10
        private const val DAY = 24 * 60

        /** Minutes between two locks, so that two never run together into one longer than [longest]. */
        const val GAP = 15

        fun fromJson(o: JSONObject) = Schedule(
            o.getString("id"), o.getJSONArray("days").let { d -> (0 until d.length()).map { DayOfWeek.of(d.getInt(it)) }.toSet() },
            o.getInt("from"), o.getInt("to"),
            // Up to 0.3 this was a number of locks and the length of each.
            o.optInt("total", o.optInt("times") * o.optInt("length")), o.optInt("longest", o.optInt("length", 45)),
            o.getLong("seed"), o.optString("mode", FIRST_MODE), o.optLong("offUntil"),
            o.optString("once").ifEmpty { null }?.let(LocalDate::parse),
        ).let { if (it.fits) it else it.copy(longest = it.total) } // Packed so full that its locks already ran together.
    }
}

/**
 * Surprise locks take turns: two never lock at the same time, as that would spend the time of both at once. Where one
 * would run into another, the schedule that was there first keeps its place, and the other lock moves to any free moment
 * in its own hours, in parts if it must. A day without enough room gets less. Like [Schedule.blocksOn], it always gives
 * the same answer for the same day. A paused schedule keeps its place, so that pausing one never moves another.
 */
class Turns(private val schedules: List<Schedule>, private val zone: ZoneId) {
    private val known = HashMap<Pair<Int, LocalDate>, List<Block>>()

    @Synchronized
    fun blocksOn(s: Schedule, date: LocalDate) = plan(schedules.indexOfFirst { it.id == s.id }, date)

    private fun plan(i: Int, date: LocalDate): List<Block> = known.getOrPut(i to date) {
        val s = schedules[i]
        val own = s.blocksOn(date, zone)
        // Hours can run on past midnight, so the days around it count too.
        val taken = if (own.isEmpty()) emptyList() else (0 until i).flatMap { j -> (-1L..1L).flatMap { plan(j, date.plusDays(it)) } }
        val (moving, placed) = own.partition { b -> taken.any { b.start < it.end + GAP && it.start < b.end + GAP } }
        if (moving.isEmpty()) return@getOrPut own
        val rng = Random(s.seed xor (date.toEpochDay() * 7_368_787))
        fun place(moving: List<Block>, placed: List<Block>) = moving.fold(placed) { done, b -> done + fit(b.length, s.window(date, zone), taken + done, rng) }
        // Now and then the free moments left are all too short. Then try others, and if need be move all of its locks.
        val tries = generateSequence { place(moving, placed) }.take(20) + generateSequence { place(own.shuffled(rng), emptyList()) }.take(20)
        val whole = own.sumOf { it.length }
        var best = emptyList<Block>()
        for (t in tries) {
            if (t.sumOf { it.length } > best.sumOf { it.length }) best = t
            if (best.sumOf { it.length } == whole) break
        }
        best.sortedBy { it.start }
    }

    /** One lock of this [length] at a random free moment of [hours], or as much of it as there is room for. */
    private fun fit(length: Long, hours: Block, taken: List<Block>, rng: Random): List<Block> {
        val parts = mutableListOf<Block>()
        var left = length
        while (left > 0) {
            val free = free(hours, taken + parts)
            val roomy = free.filter { it.length >= left }
            if (roomy.isNotEmpty()) {
                var minute = rng.nextLong(roomy.sumOf { (it.length - left) / MINUTE + 1 })
                val gap = roomy.first { g -> ((g.length - left) / MINUTE + 1).let { n -> (minute < n).also { if (!it) minute -= n } } }
                parts += (gap.start + minute * MINUTE).let { Block(it, it + left) }
                break
            }
            val gap = free.maxByOrNull { it.length }?.takeIf { it.length >= SHORTEST } ?: break
            // Don't leave a scrap too short to be worth a lock.
            val part = if (left - gap.length < SHORTEST && left >= 2 * SHORTEST) left - SHORTEST else gap.length
            parts += Block(gap.start, gap.start + part)
            left -= part
            if (left < SHORTEST) break
        }
        return parts
    }

    /** What is left of [hours], keeping some distance from every lock in [taken]. */
    private fun free(hours: Block, taken: List<Block>): List<Block> {
        val gaps = mutableListOf<Block>()
        var from = hours.start
        for (b in taken.sortedBy { it.start }) {
            minOf(b.start - GAP, hours.end).let { if (it > from) gaps += Block(from, it) }
            from = maxOf(from, b.end + GAP)
        }
        if (hours.end > from) gaps += Block(from, hours.end)
        return gaps
    }

    companion object {
        private const val MINUTE = 60_000L
        private const val GAP = Schedule.GAP * MINUTE
        private const val SHORTEST = Schedule.SHORTEST * MINUTE

        /** Kept, because the plan is asked for all the time and seldom changes. */
        @Volatile private var last: Triple<List<Schedule>, ZoneId, Turns>? = null

        fun of(all: List<Schedule>, zone: ZoneId): Turns {
            val schedules = all.filter { it.random }
            last?.let { (s, z, turns) -> if (s == schedules && z == zone) return turns }
            return Turns(schedules, zone).also { last = Triple(schedules, zone, it) }
        }
    }
}

/** Follows the phone's own 12- or 24-hour setting. */
var use24Hour = true

fun clock(minute: Int): String = LocalTime.of(minute / 60 % 24, minute % 60)
    .format(DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "h:mm a", Locale.ENGLISH))
fun clock(at: Long, zone: ZoneId = ZoneId.systemDefault()): String = Instant.ofEpochMilli(at).atZone(zone).let { clock(it.hour * 60 + it.minute) }

private fun date(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

/** "Monday at 9:00 AM", or with its date when the same day of the week comes sooner. */
fun dayAndTime(now: Long, at: Long) =
    "${date(at).let { if (it < date(now).plusDays(7)) it.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH) else it.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)) }} at ${clock(at)}"

/** When something starts, seen from [now]: "at 8:00 PM", "tomorrow at 9:00 AM" or "on Monday at 9:00 AM". */
fun startsAt(now: Long, at: Long) = when (date(at)) {
    date(now) -> "at ${clock(at)}"
    date(now).plusDays(1) -> "tomorrow at ${clock(at)}"
    else -> "on ${dayAndTime(now, at)}"
}

/** Keeps "5:00 PM" on one line. */
fun String.wholeTimes() = replace(Regex(" ([AP]M)"), "\u00A0$1")

fun day(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
fun day(at: Long, zone: ZoneId) = day(Instant.ofEpochMilli(at).atZone(zone).toLocalDate())
fun pausedLabel(until: Long, zone: ZoneId) = "Paused until ${day(until, zone)}, ${clock(until, zone)}"

fun minutesLabel(m: Int) = when {
    m < 60 -> "$m min"
    m % 60 == 0 -> "${m / 60} h"
    else -> "${m / 60} h ${m % 60} min"
}

/** Each surprise mode has its own total, so on a day that several share they add up. Null if [s] shares no day with another. */
fun State.together(s: Schedule): String? {
    val others = schedules.filter { it.random && it.id != s.id && it.days.any(s.days::contains) }.ifEmpty { return null }
    val days = others.flatMap { it.days }.filter { it in s.days }.toSet()
    val most = days.maxOf { d -> s.total + others.filter { d in it.days }.sumOf { it.total } }
    val names = others.map { if (it.mode == s.mode) "Another time of ${mode(it.mode).spoken}" else mode(it.mode).spoken }.distinct()
    val on = if (days.size == 7) "every day" else "on ${listed(days.sorted().map { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) })}"
    return "${listed(names)} also ${if (names.size == 1) "locks" else "lock"} by surprise $on. Together that's up to ${minutesLabel(most)} a day."
}

fun daysLabel(days: Set<DayOfWeek>): String {
    val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    return when (days) {
        DayOfWeek.entries.toSet() -> "Every day"
        DayOfWeek.entries.toSet() - weekend -> "Weekdays"
        weekend -> "Weekends"
        else -> days.singleOrNull()?.let { "Every ${it.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}" }
            ?: days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
    }
}
