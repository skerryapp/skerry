package dev.nfckey.applock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val LockedBar @Composable get() = colorResource(R.color.chart_locked)
private val ScreenBar @Composable get() = colorResource(R.color.chart_screen)
private val Grid @Composable get() = colorResource(R.color.chart_grid)
private const val HOUR = 3_600_000L
private const val WEEKS = 8L

private fun duration(ms: Long) = minutesLabel((ms / 60_000).toInt())
private fun LocalDate.format(pattern: String) = format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))

private class Bars(val label: String, val title: String, val locked: Long?, val screen: Long?, val note: String? = null)

@Composable
fun ActivityTab(a: MainActivity, state: State) {
    val report by produceState<UsageReport?>(null, a.refresh, state.locked) { value = withContext(Dispatchers.IO) { Usage.load(a) } }
    val allowed = remember(a.refresh) { Usage.allowed(a) }
    var byWeek by remember { mutableStateOf(false) }
    var weeksBack by remember { mutableLongStateOf(0) }
    val r = report ?: return

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp)) {
        Text("Activity", style = MaterialTheme.typography.headlineSmall)
        Text(todayLine(r.day(r.today)), style = MaterialTheme.typography.titleMedium)
        if (!allowed) Card(
            "See if ${BuildConfig.APP_NAME} is helping",
            if (state.locked) "This needs a switch in your phone's Settings, so unlock your phone first."
            else "Compare your screen time with your locked time, and see if your ${BuildConfig.APP_NAME} settings need adjusting. Find ${BuildConfig.APP_NAME} in the list and switch it on. Android keeps about a week of past use, so you'll see some history right away. ${BuildConfig.APP_NAME} also saves which apps you use, how long and at what hour.",
            "Turn on", a::openUsageAccess,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!byWeek, { byWeek = false }, { Text("Days") })
            FilterChip(byWeek, { byWeek = true }, { Text("Weeks") })
        }
        val thisWeek = r.today.weekStart()
        if (byWeek) {
            val bars = (WEEKS - 1 downTo 0).map { thisWeek.minusWeeks(it) }.map { w ->
                val avg = r.average(w)
                Bars(w.format("d\nMMM"), "Week of ${w.format("d MMM")}", avg.locked, avg.screen)
            }
            Text("Average per day, last $WEEKS weeks", color = Muted)
            var picked by remember { mutableIntStateOf(bars.lastIndex) }
            Chart(bars, picked) { picked = it }
        } else {
            val monday = thisWeek.minusWeeks(weeksBack)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { weeksBack++ }, enabled = monday > r.firstDay) { Text("Earlier") }
                Text("${monday.format("d MMM")} to ${monday.plusDays(6).format("d MMM")}", Modifier.weight(1f), textAlign = TextAlign.Center)
                TextButton(onClick = { weeksBack-- }, enabled = weeksBack > 0) { Text("Later") }
            }
            Summary(r.average(monday), r.average(monday.minusWeeks(1)))
            val days = r.week(monday)
            key(monday) {
                var picked by remember { mutableIntStateOf(days.indexOfFirst { it.date == r.today }.coerceAtLeast(0)) }
                Chart(days.map { d ->
                    val past = d.date <= r.today && d.date >= r.firstDay
                    Bars(
                        d.date.format("EEE").take(2), d.date.format("EEEE d MMMM") + if (d.date == r.today) ", so far" else "",
                        d.locked.takeIf { past }, d.screen,
                        d.screenLocked?.takeIf { d.locked > 0 }?.let { "While locked, you used allowed apps for ${duration(it)}." },
                    )
                }, picked) { picked = it }
                if (days[picked].date <= r.today) ModeTimes(r, days[picked].date)
            }
        }
        Text("Screen time is time with any app open, not counting your home screen or ${BuildConfig.APP_NAME}. Averages use finished days only.", color = Muted, style = MaterialTheme.typography.bodySmall)
        Text("Your activity is private and stays on this phone. It's only there to show you if ${BuildConfig.APP_NAME} is making a difference.", color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}

/** For everyone who doesn't read charts. */
fun todayLine(day: Day) = "Today: " + (if (day.locked < 60_000) "not locked yet" else "locked ${duration(day.locked)}") + day.screen?.let { ", on your phone ${duration(it)}" }.orEmpty() + "."

/** Which modes locked the phone on [date], and when. Only what has been, so nothing here gives away a surprise lock to come. */
@Composable
private fun ModeTimes(r: UsageReport, date: LocalDate) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(16.dp), Arrangement.spacedBy(4.dp),
) {
    val zone = ZoneId.systemDefault()
    val since = r.modesFrom.toDate(zone)
    val modes = r.modes(date)
    var open by remember(date) { mutableStateOf<String?>(null) }
    Text("Time in each mode", Modifier.semantics { heading() }, fontWeight = FontWeight.SemiBold)
    if (modes.isNotEmpty()) Text("Tap a mode to see when.", color = Muted, style = MaterialTheme.typography.bodySmall)
    else if (date >= since) Text("No locks.", color = Muted)
    modes.forEach { m ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = if (open == m.mode) "Close" else "Show when") { open = m.mode.takeIf { open != it } }.heightIn(min = 48.dp).padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.mode, Modifier.weight(1f))
                Text(duration(m.total), color = Accent)
                Text(if (open == m.mode) "−" else "+", Modifier.width(28.dp), color = Muted, textAlign = TextAlign.End)
            }
            if (open == m.mode) m.times.forEach { t ->
                Row(Modifier.padding(top = 6.dp)) {
                    Text(timesLabel(t, date.span(zone)), Modifier.weight(1f), color = Muted, style = MaterialTheme.typography.bodyMedium)
                    Text(duration(t.span.end - t.span.start), Modifier.padding(end = 28.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (date < since || date == since && r.firstDay < since) Text("Counted from ${since.format("d MMMM")} at ${clock(r.modesFrom)}, when ${BuildConfig.APP_NAME} started keeping this.", color = Muted, style = MaterialTheme.typography.bodySmall)
}

/** "22:00 to midnight", or "Since 9:00" for the lock that is on now. */
fun timesLabel(t: ModeSpan, day: Span): String {
    fun at(time: Long) = if (time == day.start || time == day.end) "midnight" else clock(time)
    return if (t.on) "Since ${at(t.span.start)}, still on" else "${at(t.span.start)} to ${at(t.span.end)}"
}

@Composable
private fun Summary(now: Average, before: Average) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Tile("Locked, a day", now.locked, before.locked, Modifier.weight(1f))
    Tile("Screen time, a day", now.screen, before.screen, Modifier.weight(1f))
}

@Composable
private fun Tile(label: String, value: Long?, before: Long?, modifier: Modifier) = Column(
    modifier.clip(RoundedCornerShape(18.dp)).background(Panel).padding(16.dp),
) {
    Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium)
    Text(value?.let(::duration) ?: "No full day yet", style = if (value == null) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    if (value != null && before != null) {
        val change = value - before
        Text(
            if (abs(change) < 60_000) "Same as the week before" else "${duration(abs(change))} ${if (change < 0) "less" else "more"} than the week before",
            color = Muted, style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Two bars per column on one scale. Tapping a column spells out its values. */
@Composable
private fun Chart(bars: List<Bars>, picked: Int, onPick: (Int) -> Unit) {
    val top = bars.maxOf { maxOf(it.locked ?: 0, it.screen ?: 0) }
    val step = listOf(1, 2, 4, 6, 8).first { top <= it * 3 * HOUR || it == 8 } // three gridlines, up to 24 hours
    val scale = step * 3 * HOUR
    val height = 180.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Legend(LockedBar, "Locked"); Legend(ScreenBar, "Screen time") }
        Row {
            Box(Modifier.weight(1f)) {
                Column(Modifier.height(height), Arrangement.SpaceBetween) { repeat(4) { HorizontalDivider(color = Grid) } }
                Row(Modifier.fillMaxWidth()) {
                    bars.forEachIndexed { i, b ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (i == picked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f) else Color.Transparent)
                                .clickable { onPick(i) }.semantics { contentDescription = "${b.title}. ${describe(b)}" },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(Modifier.height(height), Arrangement.spacedBy(2.dp), Alignment.Bottom) { Bar(b.locked, scale, LockedBar); Bar(b.screen, scale, ScreenBar) }
                            Text(b.label, Modifier.padding(vertical = 6.dp), color = if (i == picked) MaterialTheme.colorScheme.onSurface else Muted, style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            Column(Modifier.height(height).padding(start = 6.dp), Arrangement.SpaceBetween) {
                (3 downTo 0).forEach { Text("${it * step} h", color = Muted, style = MaterialTheme.typography.labelSmall) }
            }
        }
        val b = bars[picked]
        Column {
            Text(b.title, fontWeight = FontWeight.SemiBold)
            Text(listOfNotNull(describe(b), b.note).joinToString(" "), color = Muted)
        }
    }
}

private fun describe(b: Bars) = when {
    b.locked == null && b.screen == null -> "Nothing recorded."
    else -> "Locked ${duration(b.locked ?: 0)}. Screen time ${b.screen?.let(::duration) ?: "not recorded"}."
}

@Composable
private fun Bar(value: Long?, scale: Long, color: Color) = Box(
    Modifier.width(11.dp).fillMaxHeight(((value ?: 0).toFloat() / scale).coerceIn(0f, 1f))
        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(color)
)

@Composable
private fun Legend(color: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    Text(label, Modifier.padding(start = 6.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
}
