package dev.nfckey.applock

import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

@Composable
fun Page(title: String, intro: String?, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp),
) {
    Text(title, style = MaterialTheme.typography.headlineSmall)
    if (intro != null) Text(intro, color = Muted)
    content()
}

/** For the pages of everything that locks by itself. */
@Composable
fun NeedsKey(a: MainActivity, state: State) {
    if (state.keys.isEmpty()) Card("Nothing locks until you add a tag or a printed code", "What you choose here is kept, and starts once you add one.", PRINT, a::makeCode, "Use a tag".takeIf { a.hasNfc }, a::startPairing)
}

const val AUTO_OFF = "Automatic locks are off. Turn them back on from the Lock tab."

/** Why the phone can't lock at these times, or null if it can. */
fun State.problem(s: Schedule): String? {
    val clash = clashes(s).firstOrNull()
    return when {
        s.once != null && s.from == s.to -> "Pick a later end."
        s.over(SteadyClock.now(), Repo.zone()) -> "That time is already over. Pick a later one."
        s.once != null && clash != null -> "You already have a plan then: ${clash.title()}. Change either one.".wholeTimes()
        s.days.isEmpty() -> "Pick at least one day."
        !s.fits -> "That doesn't fit in ${minutesLabel(s.windowMinutes)}. Lower the total or raise the longest lock."
        clash != null -> clashText(s, clash).wholeTimes()
        else -> null
    }
}

/** Says the nearest hours that fit, if moving one end is enough. */
private fun State.clashText(s: Schedule, other: Schedule): String {
    val name = if (other.mode == s.mode) "its other time" else mode(other.mode).spoken
    fun fits(new: Schedule) = new.windowMinutes < s.windowMinutes && new.from != new.to && clashes(new).isEmpty()
    return when {
        fits(s.copy(from = other.to)) -> "${capital(name)} is on until ${clock(other.to)}. Start at ${clock(other.to)} or later, or change $name first."
        fits(s.copy(to = other.from)) -> "${capital(name)} starts at ${clock(other.from)}. End by then, or change $name first."
        else -> "${capital(name)} is on then: ${other.title()}. Pick other hours, or change $name first."
    }
}

/** Daytime lies underneath, so a mode of your own just takes these hours. */
private fun State.stepsAside(s: Schedule): String? {
    if (s.random || s.once != null || mode(s.mode).isSimple) return null
    val day = schedules.filter { mode(it.mode).isSimple }.find { it.overlaps(s) } ?: return null
    val after = (s.to - day.from).mod(24 * 60) < day.windowMinutes
    return "${mode(day.mode).name} steps aside during these hours${if (after) ", and goes on afterwards" else ""}."
}

/** Nothing here counts until it's saved, so half-changed times never lock the phone. */
@Composable
fun EditSchedule(a: MainActivity, s: Schedule, state: State) {
    if (s.once != null) return EditOuting(a, s, s.once, state)
    val exists = state.schedules.any { it.id == s.id }
    val new = a.settingUp
    val mode = state.mode(s.mode)
    val next = if (mode.everything) "Done" else "Next"
    Page(
        if (new || exists) "When should ${mode.spoken} lock?" else "Add another time",
        if (new) "You can change this at any time." else if (exists) "Pick the days and hours." else "For ${mode.spoken}.",
    ) {
        if (new) SwitchRow("Lock by itself", if (a.byItself) "On the days and hours below. Switch this off to lock only by hand." else "Off, so ${mode.spoken} only locks when you lock by hand${if (state.usable.any { it.id != mode.id }) " and choose ${mode.spoken}" else ""}.", a.byItself) { a.byItself = it }
        val appsNext = "Next, you'll choose which apps to allow. Everything else is blocked.".takeIf { new && !mode.everything }
        if (new && !a.byItself) {
            appsNext?.let { Text(it, color = Muted) }
            return@Page Button(onClick = { if (mode.everything) a.saveMode() else a.closeEditor() }) { Text(next) }
        }
        // The first question for a new time. Later on it stays what it is.
        if (!new && !exists) {
            Choice("Schedule", "You choose the days and hours.", !s.random) { a.editing = s.copy(total = 0) }
            Choice("Surprise", "Short locks when you don't expect them.", s.random) { if (!s.random) a.editing = s.copy(total = 120, days = s.days.ifEmpty { DayOfWeek.entries.toSet() }) }
        }
        Days(s.days) { a.editing = s.copy(days = it) }
        TimeRow("From", s.from) { a.editing = s.copy(from = it) }
        TimeRow(if (s.to <= s.from) "To (next day)" else "To", s.to) { a.editing = s.copy(to = it) }
        if (s.random) {
            Stepper("Total time a day", minutesLabel(s.total), s.total > 15, s.total < 12 * 60) { a.editing = s.copy(total = s.total + 15 * it) }
            state.together(s)?.let { Text(it, color = Accent, style = MaterialTheme.typography.bodyMedium) }
            Stepper("Longest single lock", minutesLabel(s.longest), s.longest > 15, s.longest < 240) { a.editing = s.copy(longest = s.longest + 15 * it) }
            Text(
                "${BuildConfig.APP_NAME} splits the total into locks of different lengths, at least 15 minutes apart. You won't know when they're coming.",
                color = Muted, style = MaterialTheme.typography.bodyMedium,
            )
        }
        val problem = state.problem(s)
        val clash = state.clashes(s).firstOrNull()
        Notice(s, state, problem)
        if (s.random && state.coversAll(s)) Text("${mode.spoken} is on during all of these hours already, so a surprise changes nothing. Pick others, or shorten its hours first.", color = Accent)
        if (clash != null && problem != null && s.days.isNotEmpty()) OutlinedButton(onClick = { a.editInstead(clash) }) {
            Text(if (clash.mode == s.mode) "Change its other time" else "Change ${state.mode(clash.mode).spoken}")
        }
        if (problem == null) state.stepsAside(s)?.let { Text(it, color = Accent) }
        if (new && mode.own) Offer(if (s.random) "Rather know when it locks?" else "Want short locks when you don't expect them?", if (s.random) "Lock the whole time" else "Make it a surprise") {
            a.editing = s.copy(total = if (s.random) 0 else 120)
        }
        appsNext?.let { Text(it, color = Muted) }
        if (new) return@Page Button(enabled = problem == null, onClick = {
            a.keepTimes()
            if (mode.everything) a.saveMode() else a.closeEditor()
        }) { Text(next) }
        SaveOrDelete(a, s, if (exists) "Delete this time" else null)
    }
}

/** A choice few people need, so it's only a line of text. */
@Composable
private fun Offer(question: String, action: String, onClick: () -> Unit) = Text(
    buildAnnotatedString { append("$question "); withStyle(SpanStyle(Accent, fontWeight = FontWeight.SemiBold)) { append(action) } },
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp), color = Muted,
)

/** Whether the same mode locks at set times during the whole of these hours. */
private fun State.coversAll(s: Schedule) = s.days.isNotEmpty() && s.days.all { d ->
    times(mode(s.mode)).any { o -> !o.random && (o.always || d in o.days && (s.from - o.from).mod(24 * 60) + s.windowMinutes <= o.windowMinutes) }
}

/** Says what's wrong with these times, or that they are on already. */
@Composable
private fun Notice(s: Schedule, state: State, problem: String?) {
    val now = !state.autoOff && state.pause == null && state.keys.isNotEmpty() && !s.random && s.current(SteadyClock.now(), Repo.zone()).let { it != null && it !in state.dismissed }
    val notice = problem ?: if (now) "These hours are on now. Once you're done, you can lock right away or in ${minutesLabel(DEFAULT_UNLOCK)}." else null
    notice?.let { Text(it, color = Accent) }
}

/** The same for a plan: one day, one start and one end. */
@Composable
private fun EditOuting(a: MainActivity, s: Schedule, date: LocalDate, state: State) = Page(
    if (a.invited) "You're invited" else PLAN,
    if (a.invited) "Phones away, together. Your phone locks by itself this one time. Nothing is planned until you press \"Save\"." else "${state.mode(s.mode).spoken} locks by itself this one time. When it's over, the plan is gone.",
) {
    val exists = state.schedules.any { it.id == s.id }
    val problem = state.problem(s)
    if (state.autoOff) Text(AUTO_OFF, color = Accent)
    NeedsKey(a, state)
    DayRow(date) { a.editing = s.copy(once = it, days = setOf(it.dayOfWeek)) }
    TimeRow("From", s.from) { a.editing = s.copy(from = it) }
    TimeRow(if (s.to <= s.from) "To (next day)" else "To", s.to) { a.editing = s.copy(to = it) }
    Notice(s, state, problem)
    if (state.usable.size > 1) {
        Text("Which mode?", Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold)
        // The one that is ticked at first comes first.
        state.usable.sortedBy { it.id != state.planMode()?.id }.forEach { m -> Choice(m.name, m.summary(), m.id == s.mode) { a.editing = s.copy(mode = m.id) } }
    }
    Text("If another mode is on by then, ${state.mode(s.mode).spoken} takes its place, and the other one goes on afterwards.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    SaveOrDelete(a, s, if (exists) "Cancel this plan" else null)
    if (!a.invited) {
        OutlinedButton(onClick = a::sendInvite) { Text(INVITES) }
        Text("Saves this plan and lets you send a link with the day and time, and nothing else. ${BuildConfig.APP_NAME} can't tell who joins, so ask them to answer you.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SaveOrDelete(a: MainActivity, s: Schedule, delete: String?) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Button(onClick = a::saveTimes) { Text("Save") }
    if (delete != null) TextButton(onClick = {
        Repo.edit { it.copy(schedules = it.schedules.filter { o -> o.id != s.id }) }
        a.closeEditor()
    }) { Text(delete) }
}

/** On the Lock tab, until it's answered or its time is over. A lock has no say in it, but nothing can be planned during one. */
@Composable
fun InviteCard(a: MainActivity, state: State) {
    val s = Invite.read(Repo.invite, SteadyClock.now(), Repo.zone()) ?: return
    val about = "${s.title()}. Phones away, together."
    if (state.locked) Card("You're invited", "$about You can answer once your phone is unlocked.".wholeTimes())
    else if (state.usable.isEmpty()) Card("You're invited", "$about First add a mode under Modes, to say which apps to allow.".wholeTimes(), "No thanks", { Repo.invited(null) })
    else Card("You're invited", about.wholeTimes(), "Take a look", a::openInvite, "No thanks", { Repo.invited(null) })
}

/** Deleting times by swiping, with a way back. See [SwipeToDelete]. */
class Swiped {
    var open by mutableStateOf<String?>(null)
    /** The last one deleted, and all times from before that. */
    var gone by mutableStateOf<Pair<Schedule, List<Schedule>>?>(null)
}

@Composable
fun SwipeTime(a: MainActivity, state: State, swiped: Swiped, s: Schedule, hint: String?) = key(s.id) {
    SwipeToDelete(swiped.open == s.id, { swiped.open = if (it) s.id else null }, {
        swiped.open = null
        swiped.gone = s to state.schedules
        Repo.edit { it.copy(schedules = it.schedules - s) }
    }) { modifier -> Row2(s.title(), "Edit", hint, modifier) { if (swiped.open == null) a.editSchedule(s) else swiped.open = null } }
}

/** Offered until something else changes. In the middle of its hours it doesn't lock at once: see [State.saveSchedule]. */
@Composable
fun UndoTime(state: State, swiped: Swiped) {
    val (s, before) = swiped.gone ?: return
    if (state.schedules != before - s) return
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${s.title()} deleted".wholeTimes(), Modifier.weight(1f), color = Muted)
        TextButton(onClick = {
            swiped.gone = null
            Repo.setUp { it, now, zone -> it.saveSchedule(s, now, zone).run { copy(schedules = schedules.sortedBy { o -> before.indexOfFirst { b -> b.id == o.id } }) } }
        }) { Text("Undo") }
    }
}

/** A name that is there already. It asks to be saved once you change it, also when you go back. */
@Composable
fun NameField(label: String, saved: String, modifier: Modifier = Modifier, fix: (String) -> String = { it }, onSave: (String) -> Unit) {
    var name by remember(saved) { mutableStateOf(saved) }
    var ask by remember { mutableStateOf(false) }
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val new = name.trim()
    val changed = new.isNotEmpty() && new != saved
    val save = { if (changed) onSave(new) }
    BackHandler(changed) { ask = true }
    fun leave() { ask = false; back?.onBackPressed() }
    // Going on has to wait until this no longer holds the back button.
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(leaving, changed) { if (leaving && !changed) { leaving = false; leave() } }
    if (ask) Window("Save your changes?", null, { ask = false }) {
        Button(onClick = { leaving = true; save() }, Modifier.fillMaxWidth()) { Text("Save") }
        OutlinedButton(onClick = { leaving = true; name = saved }, Modifier.fillMaxWidth()) { Text("Don't save") }
    }
    OutlinedTextField(
        name, { name = fix(it.take(24)) }, modifier, label = { Text(label) }, singleLine = true,
        trailingIcon = if (changed) { { TextButton(onClick = save) { Text("Save") } } } else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save(); defaultKeyboardAction(ImeAction.Done) }),
    )
}

/** Only an idea for now: see [LabsScreen]. Plans and invites from earlier versions still work. */
const val PLAN = "Phones down with a friend"

/** On the Modes page, for whoever still has one: a single time on one day. */
@Composable
fun Plans(a: MainActivity, state: State) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    val swiped = remember { Swiped() }
    state.schedules.filter { it.once != null }.sortedWith(compareBy({ it.once }, { it.from })).forEach { s -> SwipeTime(a, state, swiped, s, "${state.mode(s.mode).spoken}. Swipe to delete.") }
    UndoTime(state, swiped)
}

/** For leaving a page with something unsaved. Times that can't work are neither kept nor dropped without a word. */
@Composable
fun AskTimes(a: MainActivity, s: Schedule, state: State) = if (state.problem(s) != null) BadTimes(a, s, state)
    else Window(if (state.schedules.any { it.id == s.id }) "Save your changes?" else if (s.once != null) "Save this plan?" else "Save this time?", s.title().wholeTimes(), { a.askTimes = false }) {
        Button(onClick = a::saveTimes, Modifier.fillMaxWidth()) { Text("Save") }
        OutlinedButton(onClick = a::closeEditor, Modifier.fillMaxWidth()) { Text("Don't save") }
    }

@Composable
private fun BadTimes(a: MainActivity, s: Schedule, state: State) = Window("These times can't work", state.problem(s), { a.askTimes = false }) {
    Button(onClick = { a.askTimes = false }, Modifier.fillMaxWidth()) { Text("Change them") }
    OutlinedButton(onClick = a::closeEditor, Modifier.fillMaxWidth()) { Text(if (state.schedules.any { it.id == s.id }) "Keep the old times" else if (s.once != null) "Don't plan it" else "Don't add this time") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayRow(date: LocalDate, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row2("Day", day(date)) { open = true }
    if (!open) return
    val today = remember { Instant.ofEpochMilli(SteadyClock.now()).atZone(Repo.zone()).toLocalDate() }
    val dayMs = 24 * 3_600_000L
    // The calendar counts in days of UTC.
    val picker = rememberDatePickerState(date.toEpochDay() * dayMs, yearRange = today.year..today.year + 1, selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / dayMs in today.toEpochDay()..today.toEpochDay() + 365
    })
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = { TextButton(enabled = picker.selectedDateMillis != null, onClick = { open = false; picker.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(it / dayMs)) } }) { Text("OK") } },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
    ) { DatePicker(picker, title = null, headline = null, showModeToggle = false) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeRow(label: String, minute: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row2(label, clock(minute)) { open = true }
    if (open) PickTime(minute, { open = false }, onPick)
}

/** The same, small enough for two next to each other. */
@Composable
fun TimeBox(label: String, minute: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Panel).clickable { open = true }.padding(horizontal = 18.dp, vertical = 11.dp)) {
        Text(label, color = Muted, style = MaterialTheme.typography.bodyMedium)
        Text(clock(minute), color = Accent)
    }
    if (open) PickTime(minute, { open = false }, onPick)
}

/** The days of the week as round buttons. */
@Composable
fun Days(days: Set<DayOfWeek>, onChange: (Set<DayOfWeek>) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    DayOfWeek.entries.forEach { d ->
        val on = d in days
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(if (on) Accent else Panel).toggleable(on) { onChange(if (on) days - d else days + d) }, Alignment.Center,
        ) { Text(d.name.take(2).lowercase().replaceFirstChar { it.uppercase() }, color = if (on) Ink else Muted) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickTime(minute: Int, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val picker = rememberTimePickerState(minute / 60, minute % 60, use24Hour)
    AlertDialog(
        onDismissRequest = onClose,
        text = { TimePicker(picker) },
        confirmButton = { TextButton(onClick = { onClose(); onPick(picker.hour * 60 + picker.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = { onClose() }) { Text("Cancel") } },
    )
}

@Composable
fun Choice(title: String, body: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).clickable(onClick = onClick).padding(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(on, onClick)
    Column(Modifier.padding(start = 8.dp)) {
        Text(title)
        Text(body, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Stepper(label: String, value: String, less: Boolean, more: Boolean, onStep: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f))
    TextButton(onClick = { onStep(-1) }, enabled = less) { Text("−") }
    Text(value, color = Accent)
    TextButton(onClick = { onStep(1) }, enabled = more) { Text("+") }
}

/** Asks for the permission if needed. */
@Composable
fun bluetoothAllowed(a: MainActivity): Boolean {
    val allowed = remember(a.refresh) { Cars.allowed(a) }
    if (!allowed) Card("Let ${BuildConfig.APP_NAME} see Bluetooth", "So your phone can lock when your car or headphones connect. Android calls this permission \"Nearby devices\".", "Allow", a::allowBluetooth, "Open ${BuildConfig.APP_NAME}'s app info", a::openAppInfo)
    return allowed
}

/** A pause always ends, so that a week away doesn't turn into never locking again. */
@Composable
fun PauseDialog(name: String, onPause: (Long) -> Unit, stop: String? = null, onStop: () -> Unit = {}, onClose: () -> Unit) {
    var days by remember { mutableIntStateOf(1) }
    val now = remember { SteadyClock.now() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Pause $name until when?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Until then it won't lock your phone by itself. After that it goes on as before.", Modifier.padding(bottom = 8.dp), color = Muted)
                (1..MAX_DAYS_OFF).forEach { d ->
                    Row(Modifier.fillMaxWidth().selectable(days == d, role = Role.RadioButton) { days = d }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(days == d, null)
                        Text(day(offFor(d, now, Repo.zone()), Repo.zone()), Modifier.weight(1f).padding(start = 12.dp))
                        Text(if (d == 1) "1 day" else "$d days", color = Muted)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPause(offFor(days, now, Repo.zone())); onClose() }) { Text("Pause") } },
        dismissButton = {
            if (stop != null) TextButton(onClick = { onStop(); onClose() }) { Text(stop) }
            TextButton(onClick = onClose) { Text("Cancel") }
        },
    )
}
