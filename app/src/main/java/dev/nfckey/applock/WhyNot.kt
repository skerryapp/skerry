package dev.nfckey.applock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.ZoneId

// Why a mode isn't locking the phone, although it's time for it. Surprise locks are never given away.

/** For the Lock tab: "Work mode is off until 17:00, because you ended it early." Null if nothing is being skipped. */
fun State.offLabel(now: Long, zone: ZoneId) = ready(now, zone).takeIf { it.isNotEmpty() }?.joinToString(" ") { s ->
    "${mode(s.mode).spoken} is off until ${clock(blockAt(s, now, zone)!!.end, zone)}, because you ${if (endedEarly(s, now, zone)) "ended it early" else "set it up during its hours"}."
}

/** For the Lock tab too, also outside a mode's hours: "Work mode is paused until Mon 28 Dec, 09:00." */
fun State.pausesLabel(now: Long, zone: ZoneId) = if (active || autoOff || keys.isEmpty()) null else modes.filter { it.filled }
    .mapNotNull { m -> pausedUntil(m, now)?.let { m.spoken to it } }.groupBy({ it.second }, { it.first }).toSortedMap().takeIf { it.isNotEmpty() }
    ?.map { (until, names) -> "${listed(names)} ${if (names.size == 1) "is" else "are"} paused until ${day(until, zone)}, ${clock(until, zone)}." }?.joinToString(" ")

/** For the mode itself: "Ended early. Locks again on Monday at 09:00." */
fun State.waitingLabel(mode: Mode, now: Long, zone: ZoneId) = waiting(mode, now, zone)?.let { s ->
    val early = endedEarly(s, now, zone)
    (if (early) "Ended early." else "Set up during its hours.") + nextFixed(now, zone, mode)?.let { (_, at) -> " Locks ${if (early) "again " else ""}${startsAt(now, at)}." }.orEmpty()
}

/** On the mode's page, with a way to start it after all. */
@Composable
fun WaitingRow(a: MainActivity, mode: Mode, state: State) {
    val now = SteadyClock.now()
    val label = state.waitingLabel(mode, now, Repo.zone()) ?: return
    val s = state.waiting(mode, now, Repo.zone()) ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label.wholeTimes(), Modifier.weight(1f).padding(end = 12.dp), color = Accent)
        if (remember(a.refresh) { Repo.blockerOn() }) Button(onClick = { Repo.asked(); a.message = null; Repo.update { it.start(listOf(s), SteadyClock.now(), Repo.zone()) } }) {
            Text(if (state.endedEarly(s, now, Repo.zone())) "Start again" else "Start now")
        }
    }
}

const val SCAN_WAY = "scan your QR code"

/** The button on the Lock tab while locked, and what the printed page says about it. */
const val SCAN = "Scan your QR code"
const val SCAN_HOW = "Open ${BuildConfig.APP_NAME} and tap \"$SCAN\"."

/** Names only the ways there are, all in one place: "Three ways to lock: tap your tag, hold the icon, or scan your QR code." */
fun State.waysTo(lock: String) = when {
    keys.none { it.printed } -> "Tap your tag or hold the icon to $lock."
    keys.all { it.printed } -> "Hold the icon or $SCAN_WAY to $lock."
    else -> "Three ways to ${lock.replace('\n', ' ')}: tap your tag, hold the icon, or $SCAN_WAY."
}
