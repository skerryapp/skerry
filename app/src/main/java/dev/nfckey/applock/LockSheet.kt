package dev.nfckey.applock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

const val LOCK_NOW = "Lock now"

/** Minutes. Null is until you unlock. */
private val LENGTHS = listOf(15, 30, 60, 120)
private const val LONGEST = 24 * 60

fun lengthLabel(minutes: Int) = if (minutes % 60 == 0) (minutes / 60).let { if (it == 1) "1 hour" else "$it hours" } else minutesLabel(minutes)

/** The same stretch of the day, every day, to offer whoever locks by hand. Null if the mode has times already, or another one is in the way. */
fun State.habit(mode: Mode, minutes: Int, now: Long, zone: ZoneId): Schedule? {
    if (schedules.any { this.mode(it.mode).id == mode.id }) return null
    val from = Instant.ofEpochMilli(now).atZone(zone).run { hour * 60 + minute } / 5 * 5
    val s = Schedule(UUID.randomUUID().toString(), DayOfWeek.entries.toSet(), from, (from + (minutes + 4) / 5 * 5) % (24 * 60), mode = mode.id)
    return s.takeIf { minutes < LONGEST && clashes(it).isEmpty() }
}

/**
 * A lock by hand can run into the hours of a mode, and then it's not over when you'd think. Null if that doesn't happen.
 * Surprise times are left out, so that nothing gives them away.
 */
fun State.runsInto(mode: String, minutes: Int, now: Long, zone: ZoneId): String? {
    val end = now + minutes * 60_000L
    val (next, at) = nextFixed(now, zone)?.takeIf { it.second <= end } ?: return null
    var s = copy(schedules = schedules.filter { !it.random }).tryLock(true, now, zone, mode, end).first.reconcile(end, zone)
    var until: Long? = end
    // One mode can go straight on into the next.
    while (s.locked && until != null && until < now + 2 * LONGEST * 60_000L) {
        val ends = s.reasons.map { it.until }
        until = if (null in ends) null else ends.filterNotNull().max()
        if (until != null) s = s.reconcile(until, zone)
    }
    if (until == end) return null
    val stays = if (until == null || s.locked) "until you unlock it" else "until ${startsAt(now, until).removePrefix("at ").removePrefix("on ")}"
    return "${next.spoken} starts ${startsAt(now, at)}, so your phone stays locked $stays.".wholeTimes()
}

/** Which mode, and for how long. What you chose last time is filled in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockSheet(a: MainActivity, state: State) {
    val modes = state.usable
    var picked by remember { mutableStateOf(modes.firstOrNull()?.id) }
    val mode = modes.find { it.id == picked } ?: return
    var minutes by remember { mutableStateOf(Repo.lockFor) }
    var other by remember { mutableStateOf(false) }
    var offer by remember { mutableStateOf<Schedule?>(null) }
    val close = { a.pickMode = false }
    fun lock() { Repo.lockFor = minutes; a.report(Repo.lockNow(mode.id, minutes)) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = Ink) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            offer?.let { s ->
                Text("Same time every day?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text("Then your phone locks by itself, and you don't have to think of it.", color = Muted)
                Button({ Repo.lockFor = minutes; Repo.setUp { it, now, zone -> it.saveSchedule(s, now, zone) }; Repo.asked(); a.report(Repo.lockNow()) }, Modifier.fillMaxWidth()) { Text(s.title().wholeTimes()) }
                OutlinedButton(::lock, Modifier.fillMaxWidth()) { Text("Only today") }
                return@Column
            }
            Text(LOCK_NOW, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (modes.size > 1) {
                Text("Which mode?")
                Chips { modes.forEach { m -> FilterChip(m.id == mode.id, { picked = m.id }, { Text(m.name) }) } }
            }
            Text("For how long?")
            Chips {
                LENGTHS.forEach { FilterChip(minutes == it, { minutes = it }, { Text(lengthLabel(it)) }) }
                val own = minutes.takeIf { it != null && it !in LENGTHS }
                FilterChip(own != null, { other = true }, { Text(own?.let(::lengthLabel) ?: "Other") })
                FilterChip(minutes == null, { minutes = null }, { Text("Until I unlock") })
            }
            Text((if (mode.allowed.isEmpty()) "Only your Always On apps will open." else "${mode.name} and Always On apps will open.") + " Calls, alarms and your camera still work.", color = Muted, style = MaterialTheme.typography.bodyMedium)
            val into = minutes?.let { state.runsInto(mode.id, it, SteadyClock.now(), Repo.zone()) }
            if (into != null) Text(into, color = Accent)
            else state.nextTimed(SteadyClock.now(), Repo.zone())?.let { (next, at) ->
                if (minutes.let { it == null || SteadyClock.now() + it * 60_000L > at }) Text("${next.spoken} takes over ${startsAt(SteadyClock.now(), at)}.".wholeTimes(), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            Button({ minutes?.let { state.habit(mode, it, SteadyClock.now(), Repo.zone()) }.let { if (it == null) lock() else offer = it } }, Modifier.fillMaxWidth()) {
                Text(minutes?.let { "Lock for ${lengthLabel(it)}" } ?: "Lock until I unlock")
            }
        }
    }
    if (other) OtherLength((minutes ?: 180).let { (it + 29) / 30 * 30 }, { minutes = it; other = false }) { other = false }
}

@Composable
private fun Chips(content: @Composable FlowRowScope.() -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun OtherLength(from: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    var minutes by remember { mutableIntStateOf(from) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("For how long?") },
        text = {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                TextButton({ minutes -= 30 }, enabled = minutes > 30) { Text("−") }
                Text(lengthLabel(minutes), style = MaterialTheme.typography.titleLarge)
                TextButton({ minutes += 30 }, enabled = minutes < LONGEST) { Text("+") }
            }
        },
        confirmButton = { TextButton({ onPick(minutes) }) { Text("OK") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
