package dev.nfckey.applock

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun Modes(a: MainActivity, state: State) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp),
) {
    var open by remember { mutableStateOf<String?>(null) }
    // The settings before and after a mode was deleted here. Undo is offered until something else changes.
    var deleted by remember { mutableStateOf<Pair<State, State>?>(null) }
    var held by remember { mutableStateOf<Mode?>(null) }
    held?.let { OnHold(it, state) { held = null } }
    Text("Modes", style = MaterialTheme.typography.headlineSmall)
    Text("Each one locks your phone at its own times." + if (state.modes.size > 1 || state.modes.any { !it.isSimple }) " Swipe one to delete it." else "", color = Muted)
    NeedsKey(a, state)
    if (state.autoOff) Text(AUTO_OFF, color = Accent)
    if (!state.noMode) state.modes.forEach { m ->
        key(m.id) {
            if (state.onlySimple(m)) ModeRow(m.name, m.line, state.about(m), "") { a.editMode(m.id) }
            else SwipeToDelete(open == m.id, { open = if (it) m.id else null }, {
                open = null
                if (state.onHold(m, SteadyClock.now(), Repo.zone())) { held = m; return@SwipeToDelete }
                deleted = state to state.deleteMode(m.id).orSimple()
                Repo.edit { it.deleteMode(m.id) }
            }) { modifier -> ModeRow(m.name, m.line, state.about(m), "", modifier) { if (open == null) a.editMode(m.id) else open = null } }
        }
    }
    deleted?.let { (before, after) ->
        if (state.modes != after.modes || state.schedules != after.schedules || state.cars != after.cars) return@let
        val gone = before.modes.find { it !in after.modes }?.spoken ?: return@let
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$gone deleted" + if (before.schedules.size + before.cars.size > after.schedules.size + after.cars.size) ", and what locked with it" else "", Modifier.weight(1f), color = Muted)
            TextButton(onClick = { deleted = null; Repo.edit { it.copy(modes = before.modes, selected = before.selected, schedules = before.schedules, cars = before.cars) } }) { Text("Undo") }
        }
    }
    Plans(a, state)
    MoreModes(a, state)
    // Safer driving matters most, so only that one asks for attention.
    ConnectRows(a, state, drivingOnly = true)
}

/** When a mode locks, in a few short lines. */
private fun State.about(mode: Mode): String {
    val now = SteadyClock.now()
    val waiting = waitingLabel(mode, now, Repo.zone())
    val times = times(mode).map { s -> s.title() + if (!s.on(now)) " (paused)" else if (s.random) ", by surprise" else "" } + outings(mode).map { it.title() }
    val devices = cars.filter { mode(it.mode).id == mode.id }.map { if (it.on(now)) it.name else "${it.name} (paused)" }
    return (listOfNotNull(waiting) + times + listOfNotNull(devices.takeIf { it.isNotEmpty() }?.let { "With ${either(it)}" }) ).ifEmpty { listOf("Only when you lock by hand") }.joinToString("\n")
}

/** Swiping the row either way uncovers a button at its right edge. The swipe alone deletes nothing. */
@Composable
fun SwipeToDelete(open: Boolean, onOpen: (Boolean) -> Unit, onDelete: () -> Unit, row: @Composable (Modifier) -> Unit) {
    val width = with(LocalDensity.current) { 104.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val rest = if (open) -width else 0f
    val target = if (!dragging) rest else if (open) (rest + drag).coerceIn(-width, 0f) else -abs(drag).coerceAtMost(width)
    val x by animateFloatAsState(target, if (dragging) snap() else spring(), label = "swipe")
    val opened by rememberUpdatedState(open)
    val change by rememberUpdatedState(onOpen)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).pointerInput(width) {
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f; dragging = true },
                onDragCancel = { dragging = false },
                onDragEnd = {
                    dragging = false
                    if (opened) { if (drag > width / 3) change(false) } else if (abs(drag) > width / 3) change(true)
                },
            ) { _, by -> drag += by }
        },
    ) {
        if (x < 0f) Box(Modifier.matchParentSize(), Alignment.CenterEnd) {
            Box(Modifier.width(104.dp).fillMaxHeight().background(MaterialTheme.colorScheme.errorContainer), Alignment.Center) {
                TextButton(onClick = onDelete, Modifier.fillMaxSize()) { Text("Delete", color = MaterialTheme.colorScheme.onErrorContainer) }
            }
        }
        // Screen readers offer the same without a swipe.
        row(Modifier.offset { IntOffset(x.roundToInt(), 0) }.semantics { customActions = listOf(CustomAccessibilityAction("Delete") { onDelete(); true }) })
    }
}

@Composable
private fun OnHold(mode: Mode, state: State, onClose: () -> Unit) = Window(
    "${mode.spoken} is on hold", "It locks again${state.pause?.let { " at ${clock(it.until)}" }.orEmpty().wholeTimes()}. You can delete it once its lock is over.", onClose,
) { Button(onClick = onClose, Modifier.fillMaxWidth()) { Text("OK") } }

/** Asks first, because the trash can is easy to touch by accident. */
@Composable
fun DeleteMode(mode: Mode, state: State, onClose: () -> Unit, onDelete: () -> Unit) {
    if (state.onHold(mode, SteadyClock.now(), Repo.zone())) return OnHold(mode, state, onClose)
    val left = state.deleteMode(mode.id)
    val times = state.schedules.size - left.schedules.size
    val devices = state.cars.size - left.cars.size
    val gone = listOfNotNull(
        when (times) { 0 -> null; else -> "its times" },
        when (devices) { 0 -> null; 1 -> "the device it locks with"; else -> "the $devices devices it locks with" },
    )
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Delete ${mode.spoken}?") },
        text = { Text(if (gone.isEmpty()) "This can't be undone." else "This also deletes ${gone.joinToString(" and ")}. It can't be undone.") },
        confirmButton = { TextButton(onClick = onDelete) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Keep") } },
    )
}

/** What Hideaway shows in place of the app list. */
@Composable
fun Everything(a: MainActivity, state: State) = Column(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
    Text("Only your Always On apps open", style = MaterialTheme.typography.titleLarge)
    Text("For a little while, it's just you. You're never cut off: phone calls, your phone's alarm clock and your camera work too.")
    Text("All other apps are blocked, also ones you install later, so there's nothing to choose here.", color = Muted)
}
