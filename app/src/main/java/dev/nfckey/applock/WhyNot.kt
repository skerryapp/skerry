package dev.nfckey.applock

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

/** For the list of modes: "Ended early. Locks again on Monday at 09:00." */
fun State.waitingLabel(mode: Mode, now: Long, zone: ZoneId) = waiting(mode, now, zone)?.let { s ->
    val early = endedEarly(s, now, zone)
    (if (early) "Ended early." else "Set up during its hours.") + nextFixed(now, zone, mode)?.let { (_, at) -> " Locks ${if (early) "again " else ""}${startsAt(now, at)}." }.orEmpty()
}

const val SCAN_WAY = "scan your QR code"

/** The button on the Lock tab while locked, and what the printed page says about it. */
const val SCAN = "Scan your QR code"
const val SCAN_HOW = "Open ${BuildConfig.APP_NAME} and tap \"$SCAN\"."
