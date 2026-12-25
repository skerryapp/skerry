package dev.nfckey.applock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

const val LISTEN = "Speakers and Headphones"

fun listeningLabel(state: State): String {
    val devices = state.devices(state.listening)
    return when {
        devices.isEmpty() -> "Add"
        devices.none { it.on(SteadyClock.now()) } -> "Off"
        else -> "${devices.count { it.on(SteadyClock.now()) }}"
    }
}

/** The top of the page for headphones and speakers. The list of apps follows it. */
@Composable
fun ListeningTop(a: MainActivity, state: State) = Column(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
    val now = SteadyClock.now()
    val devices = state.devices(state.listening)
    Text(LISTEN, style = MaterialTheme.typography.headlineSmall)
    Text("Your phone locks while one of these is connected, and opens only the apps ticked below. During another mode, those apps open too, except in Hideaway.", color = Muted)
    NeedsKey(a, state, mode = false)
    if (state.autoOff) Text(AUTO_OFF, color = Accent)
    a.message?.let { Text(it, color = Accent) }
    if (bluetoothAllowed(a)) Devices(a, state, now)
    if (devices.isNotEmpty()) {
        var pausing by remember { mutableStateOf(false) }
        fun pause(until: Long) = Repo.setUp { it, time, zone -> it.pauseMode(it.listening, until, time, zone) }
        if (pausing) PauseDialog(LISTEN, ::pause) { pausing = false }
        val on = devices.any { it.on(now) }
        SwitchRow("Lock while connected", if (on) "To stop for good, untick the device above." else pausedLabel(devices.minOf { it.offUntil }, Repo.zone()) + ".", on) { if (it) pause(0) else pausing = true }
    }
    // Only from when Headphones was a mode that could have times.
    state.times(state.listening).forEach { s -> Row2("Also locks ${s.title()}", "Edit", "Even when nothing is connected") { a.editSchedule(s) } }
}

@Composable
private fun Devices(a: MainActivity, state: State, now: Long) {
    var everything by remember { mutableStateOf(false) }
    val paired = remember(a.refresh) { Cars.paired(a) }
    val playing = remember(a.refresh) { Cars.playing(a) }
    // One just unticked stays in sight, and so does a chosen one that is no longer paired or that Bluetooth is off for.
    val chosen = remember { state.devices(state.listening) }
    val all = (paired + chosen + state.devices(state.listening)).distinctBy { it.address }.filter { d -> state.drivingCars.none { it.address == d.address } }
    val (shown, rest) = all.partition { d -> everything || d.address in playing || chosen.any { it.address == d.address } || state.devices(state.listening).any { it.address == d.address } }
    if (shown.isEmpty()) Text("No headphones or speakers found. Turn on Bluetooth and pair them in the phone's settings, then come back.")
    else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel)) {
        shown.forEach { device ->
            val known = state.cars.find { it.address == device.address }
            val on = known?.mode == LISTENING
            Row(
                Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { Repo.edit { it.listenWith(device, !on) } }.padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(device.name)
                    val note = if (known != null && !on) "Locks with ${state.mode(known.mode).spoken} now" else known?.takeIf { !it.on(now) }?.let { pausedLabel(it.offUntil, Repo.zone()) }
                    note?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
                }
                Checkbox(on, null)
            }
        }
    }
    if (shown.isNotEmpty() && state.devices(state.listening).isEmpty()) Text("If one is connected now, your phone locks as soon as you tick it.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    // Not everything says that it plays sound.
    if (rest.isNotEmpty()) TextButton(onClick = { everything = true }) { Text("Not in the list? Show all devices") }
}
