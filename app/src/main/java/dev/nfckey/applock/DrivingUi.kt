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

/** How many cars, or whether it's on at all: without a car picked, Android Auto still starts it. */
fun drivingLabel(state: State) = when {
    !state.drivingOn(SteadyClock.now()) -> "Off"
    state.drivingCars.isEmpty() -> "On"
    else -> "${state.drivingCars.size}"
}

/** The names in the list are what the cars call themselves over Bluetooth, not cars you've named. */
private const val CAR_BLUETOOTH = "Your car's Bluetooth"

/** The top of the driving page. The list of apps follows it. */
@Composable
fun DrivingTop(a: MainActivity, state: State) = Column(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
    val on = state.drivingOn(SteadyClock.now())
    var switchingOff by remember { mutableStateOf(false) }
    fun change(until: Long) = Repo.edit { it.copy(drivingOffUntil = until) }
    if (switchingOff) PauseDialog("Driving", ::change, "Keep it off", { change(FOREVER) }) { switchingOff = false }
    Text("Driving", style = MaterialTheme.typography.headlineSmall)
    NeedsKey(a, state, mode = false)
    SwitchRow(
        "Lock in the car",
        when {
            on -> "Your phone locks when your car's Bluetooth or Android Auto connects, and unlocks when it disconnects."
            state.drivingOffUntil == FOREVER -> "Off until you switch it on."
            else -> pausedLabel(state.drivingOffUntil, Repo.zone()) + "."
        }, on,
    ) { if (it) change(0) else switchingOff = true }
    Row2(CAR_BLUETOOTH, if (state.drivingCars.isEmpty()) "Add" else "${state.drivingCars.size}", state.drivingCars.joinToString { it.name }.ifEmpty { "Pick from your Bluetooth devices" }) { a.message = null; Repo.carAsked = true; a.screen = Screen.DRIVING_CARS }
    // Only from before driving was built in.
    state.schedules.filter { it.mode == DRIVING }.forEach { s -> Row2("Also locks ${s.title()}", "Edit", "Even when you're not in the car") { a.editSchedule(s) } }
}

@Composable
fun DrivingCars(a: MainActivity, state: State) = Page(CAR_BLUETOOTH, "Tick your car in the list, or more than one if you drive several. Your phone locks while it's connected.") {
    val paired = remember(a.refresh) { Cars.paired(a) }
    a.message?.let { Text(it, color = Accent) }
    if (!bluetoothAllowed(a)) return@Page
    // Keep showing a chosen car even if Bluetooth is off or it is no longer paired.
    val all = (paired + state.drivingCars).distinctBy { it.address }
    if (all.isEmpty()) Text("Nothing found. Turn on Bluetooth and pair your car in the phone's settings, then come back.")
    else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel)) {
        all.forEach { car ->
            val on = state.drivingCars.any { it.address == car.address }
            Row(
                Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { Repo.edit { it.driveWith(car, !on) } }.padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(car.name, Modifier.weight(1f))
                Checkbox(on, null)
            }
        }
    }
    Button(onClick = { a.message = null; Repo.carAsked = true; a.screen = Screen.DRIVING }) { Text("Done") }
}
