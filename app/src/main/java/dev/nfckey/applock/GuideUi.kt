package dev.nfckey.applock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val APP = BuildConfig.APP_NAME

const val BLOCKING = "This lets $APP notice when you open a blocked app, and cover it."
const val LOCK_BUTTON = "Swipe-down button"
const val STAY_ON = "Keep blocking if it stops"
const val EXTRAS = "Extras"
const val FIRM = "What keeps you locked"
const val STOP_ME = "Stop me from uninstalling $APP during a lock"
/** Losing the tag is what people fear most, so every page, the website and F-Droid say this the same way. */
const val WAY_OUT = "You have $EMERGENCY_PER_MONTH emergency unlocks each month, in $APP's Help tab. After that, you can still get out with a $WAIT_HOURS-hour wait. You're never locked out for good."
const val NO_KEY = "Can't get to your tag or code?"
const val LOST = "$NO_KEY $WAY_OUT"
const val AGAIN = "Your phone unlocks for $DEFAULT_UNLOCK minutes, then locks again by itself. You can also choose 30 minutes, or end the lock."
const val COMPARE = "The Activity tab compares your screen time with your locked time. That way you can see if you're reaching your goals, or if your $APP settings need adjusting."
const val UNINSTALL = "$APP then can't be uninstalled during a lock, and your phone's Settings stay closed, except for Wi-Fi. While you're unlocked, you can turn this off or uninstall $APP at any time. Android asks for your OK once."

/** In the version for Google Play: the choice to keep $APP from being uninstalled or switched off during a lock. */
const val PROTECTION = "Uninstall protection"
const val PROTECT = "We recommend turning this on. $APP then can't be uninstalled during a lock, and your phone's Settings stay closed, except for Wi-Fi. Without it, you could uninstall $APP or switch it off in the middle of a lock.\n\n" +
    "It's your choice. While your phone is unlocked, you can turn it on or off in the Settings tab at any time."

const val OFF_SWITCH = "How will you unlock?"
const val OFF_WHY = "With something you have to walk to."
const val PRINT = "Print a code"

// The website and F-Droid say these the same way, so change them together.
const val CALLS = "Phone calls, your phone's alarm clock and your camera always work."
const val OTHER_CALLS = "Texts, WhatsApp calls and other alarm apps only work in the modes where you allow them, or in Always On."
/** Where the apps ticked on a page end up. The setup and the pages themselves say the same. */
const val ON_ALWAYS = "For emergencies, day and night. On your home screen, they're tucked away under Always On."
const val ON_DAY = "Tick what you want on your home screen during the day."
const val ON_NIGHT = "Tick what you want on your home screen at night."
const val THE_REST = "Every other app is blocked, except Phone, Camera, Clock and your Always On apps."

const val ALWAYS_IS = "For what must work day and night, such as a smoke alarm or a security camera."
const val CODE_IS = "Free. You scan it with your phone."
const val TAG_IS = "A small sticker you touch with your phone."
/** The whole idea in three pictures, for people who have never seen anything like it. */
private val HOW = listOf(
    Triple(R.drawable.teach_place, "Put your tag or code out of reach", "Stick it on the fridge, or anywhere else you have to walk to. Your phone stays with you."),
    Triple(R.drawable.teach_lock, "Your phone gets simple", "At the times you pick, or when you tap Lock. Only the apps you chose still open."),
    Triple(R.drawable.teach_unlock, "Walk back to unlock", "Go to your tag or code, and tap or scan it. $AGAIN"),
)

@Composable
fun HowItWorks() = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    HOW.forEach { (picture, what, more) ->
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Teach(picture, Modifier.width(136.dp))
            Column {
                Text(what, fontWeight = FontWeight.SemiBold)
                Text(more, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

const val WHEN = "When should your phone be simple?"
/** The pages of the guided setup, in this order. */
enum class Step(/** The five questions. The rest is only this app explaining, or Android asking. */ val number: Int? = null) { NEXT, ALWAYS(1), DAY(2), NIGHT(3), WHEN(4), UNLOCK(5), BLOCKER, ADMIN, LAST }

/** Whether [step] has nothing to ask. What was answered in this setup can be looked at again, but what Android was asked can't. */
private fun passed(step: Step, state: State) = when (step) {
    Step.NEXT, Step.LAST -> false
    Step.ALWAYS, Step.DAY, Step.NIGHT, Step.WHEN -> Repo.guideAgain && state.hasDayAndNight
    Step.UNLOCK -> Repo.guideAgain && state.keys.isNotEmpty()
    Step.BLOCKER -> Repo.blockerOn()
    Step.ADMIN -> Repo.protectionSettled()
}

/** The guided setup. It takes the place of the app until it's finished, so every page that leads back to the Lock tab leads back here. */
@Composable
fun Guide(a: MainActivity, state: State) {
    var step by remember { mutableStateOf(Step.entries.find { it.name == Repo.guidePage } ?: Step.NEXT) }
    var choosing by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    fun go(to: Step) { a.message = null; choosing = false; step = to; Repo.guidePage = to.name }
    fun next() = go(Step.entries.first { it > step && !passed(it, state) })
    fun leave() { a.message = null; Repo.guide(false); a.refresh() }
    fun back() {
        val before = Step.entries.lastOrNull { it < step && !passed(it, state) }
        if (before != null) go(before) else if (Repo.guideAgain) leave() else a.welcome = true
    }
    // Something was just switched on in Android's settings, or off again.
    LaunchedEffect(a.refresh, state.keys, step) {
        if (step == Step.LAST) { if (state.keys.isEmpty()) go(Step.UNLOCK) else if (!Repo.blockerOn()) go(Step.BLOCKER) }
        else if (step > Step.UNLOCK && passed(step, state)) next()
    }
    val code = remember(a.refresh, state.keys, step) { Repo.newCode }
    // A second way to unlock. Also after the camera or the tag page, while its code isn't scanned yet.
    var another by remember { mutableStateOf(state.keys.isNotEmpty() && Repo.newCode != null) }
    LaunchedEffect(state.keys.size) { if (another && Repo.newCode == null) another = false }
    val asking = step == Step.UNLOCK && (state.keys.isEmpty() || another)
    val scanning = asking && code != null && !choosing
    val onBack = { if (scanning) { a.message = null; choosing = true } else if (asking && another) { a.message = null; another = false } else back() }
    BackHandler(onBack = onBack)
    val day = state.modes.find { it.isSimple }
    val night = state.modes.find { it.isSleep }
    if (ask && night != null) {
        fun on() { ask = false; next() }
        // Back from Android's settings with a yes.
        LaunchedEffect(a.refresh) { if (Gray.allowed(a)) on() }
        Window("One OK from Android", "$NIGHT_ASK Then come back here.", { ask = false }) {
            Button({ Gray.openAccess(a) }, Modifier.fillMaxWidth()) { Text("Open settings") }
            OutlinedButton({ Repo.edit { it.editMode(night.id) { m -> m.copy(quiet = false, gray = false) } }; on() }, Modifier.fillMaxWidth()) { Text("Leave ${if (night.quiet) QUIET else GRAY.lowercase()} off") }
        }
    }
    when (step) {
        Step.NEXT -> SetupPage(step, "What happens next", null, onBack, "Next", { Repo.edit { it.withDayAndNight() }; next() }) {
            listOf(
                "Choose your apps" to "What always works, what you need by day, and what you need at night.",
                "Get your tag or code ready" to "A small sticker, or a code you print for free. Put it in another room.",
                "Your phone gets simple" to "Only the apps you chose still open.",
                "Walk back to unlock" to "Tap your tag or scan your code.",
            ).forEachIndexed { i, (what, more) ->
                Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Accent), Alignment.Center) { Text("${i + 1}", color = Ink, fontWeight = FontWeight.SemiBold) }
                    Column {
                        Text(what, fontWeight = FontWeight.SemiBold)
                        Text(more, color = Muted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Card("Can't get to it?", "You have $EMERGENCY_PER_MONTH emergency unlocks each month. You're never locked out for good.")
        }
        Step.ALWAYS -> ListPage(step, onBack, ::next) {
            AlwaysOn(state) { Question("What must always work?", "$ON_ALWAYS Phone calls, alarms and your camera already work.") }
        }
        Step.DAY -> ListPage(step, onBack, ::next) {
            if (day != null) ModeApps(state, day) { Question("What do you need during the day?", "$ON_DAY Phone and Camera are already there.") }
        }
        Step.NIGHT -> ListPage(step, onBack, { if (night?.asksAndroid == true && !Gray.allowed(a)) ask = true else next() }) {
            if (night != null) ModeApps(state, night) {
                Question("What do you need while you sleep?", "$ON_NIGHT Probably nothing, or maybe a podcast to fall asleep to.")
                Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { WhileOn(a, state, night, setup = true) }
            }
        }
        Step.WHEN -> When(state, step, onBack, ::next)
        Step.UNLOCK -> when {
            !asking -> SetupPage(
                step, if (state.keys.size > 1) "They all work" else if (state.keys.last().printed) "Your code works" else "Your tag works", if (state.keys.size > 1) "Put them in other rooms." else "Put it in another room.", onBack, "Next", ::next,
                "Add another way to unlock", { a.message = null; choosing = true; another = true },
            ) {
                state.keys.forEach { Card(it.name, if (it.printed) "Printed code" else "Tag") }
                Text("A second tag or code is a good spare. You can also add one later, in the Settings tab.", color = Muted)
            }
            scanning -> SetupCode(a, step, code!!, onBack)
            else -> Unlock(a, state, step, onBack) { choosing = false }
        }
        Step.BLOCKER -> SetupPage(step, "Turn on app blocking", "$BLOCKING Nothing is blocked without it.\n\nWe'll show you what to tap.", onBack, "Turn on", { a.message = null; a.openAccessibility() }) {
            a.message?.let { Text(it, color = Accent) }
        }
        Step.ADMIN -> SetupPage(step, STOP_ME, if (BuildConfig.PLAY) PROTECT else UNINSTALL, onBack, "Yes, turn it on", a::openAdmin, "No thanks", { Repo.protectionAsked = true; next() }) {}
        Step.LAST -> Last(a, state, step, onBack, ::leave)
    }
}

/** A page of the setup: a way back at the top, and the way on at the bottom. */
@Composable
fun SetupPage(step: Step, title: String, why: String?, onBack: () -> Unit, next: String, onNext: () -> Unit, other: String? = null, onOther: () -> Unit = {}, ready: Boolean = true, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().imePadding()) {
    SetupTop(step, onBack)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
        Question(title, why)
        content()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
        Button(onNext, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = ready) { Text(next.wholeTimes()) }
        if (other != null) OutlinedButton(onOther, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(other) }
    }
}

/** The same around a long list, so nobody has to open another page and come back. */
@Composable
private fun ListPage(step: Step, onBack: () -> Unit, onNext: () -> Unit, list: @Composable () -> Unit) = Column(Modifier.fillMaxSize()) {
    SetupTop(step, onBack)
    Box(Modifier.weight(1f)) { list() }
    Button(onNext, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).heightIn(min = 52.dp)) { Text("Next") }
}

@Composable
private fun SetupTop(step: Step, onBack: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BackArrow(onBack)
        step.number?.let { Text("Step $it of 5", color = Accent) }
    }
    step.number?.let { LinearProgressIndicator({ it / 5f }, Modifier.fillMaxWidth().padding(horizontal = 24.dp), color = Accent, trackColor = Panel, drawStopIndicator = {}) }
}

@Composable
private fun Question(title: String, why: String?) = Column(Modifier.padding(top = 16.dp)) {
    Title(title)
    if (why != null) Text(why.wholeTimes(), Modifier.padding(top = 8.dp), color = Muted)
}

/** The days and hours of Daytime and Sleep. Afterwards both are fully set up. */
@Composable
private fun When(state: State, step: Step, onBack: () -> Unit, onNext: () -> Unit) {
    // Times that are there already stay as they are, unless these change.
    fun hours(of: Suggestion, isIt: (Mode) -> Boolean) = state.modes.find(isIt)?.let { state.times(it) }?.find { !it.random && !it.always } ?: of.schedule("")
    val had = remember { hours(Suggestion.SIMPLE) { it.isSimple } to hours(Suggestion.SLEEP) { it.isSleep } }
    var day by remember { mutableStateOf(had.first) }
    var night by remember { mutableStateOf(had.second) }
    val before = state.hasDayAndNight
    val wasOn = remember { (!before || had.first in state.schedules) to (!before || had.second in state.schedules) }
    var byDay by remember { mutableStateOf(wasOn.first) }
    var atNight by remember { mutableStateOf(wasOn.second) }
    fun save() {
        if (!before || day to night != had || byDay to atNight != wasOn) Repo.setUp { it, now, zone -> it.dayAndNight(day.takeIf { byDay }, night.takeIf { atNight }, now, zone) }
        onNext()
    }
    val clash = state.modes.find { it.isSleep }?.takeIf { atNight }?.let { m -> state.clashes(night.copy(mode = m.id)).find { state.mode(it.mode).id != m.id } }
    val problem = when {
        !byDay && !atNight -> "Switch on at least one."
        byDay && day.days.isEmpty() || atNight && night.days.isEmpty() -> "Pick at least one day."
        byDay && day.from == day.to || atNight && night.from == night.to -> "Pick two different times."
        clash != null -> "${state.mode(clash.mode).spoken} already runs then: ${clash.title()}. Change it first, under Modes."
        else -> null
    }
    SetupPage(step, WHEN, "Start with something realistic. You can always change it, or add more simple times later.", onBack, "Next", ::save, ready = problem == null) {
        Hours("During the day", byDay, { byDay = it }, day) { day = it }
        Hours("At night", atNight, { atNight = it }, night) { night = it }
        problem?.let { Text(it.wholeTimes(), color = Accent) }
    }
}

@Composable
private fun Hours(title: String, on: Boolean, onSwitch: (Boolean) -> Unit, s: Schedule, onChange: (Schedule) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onSwitch), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Switch(on, null)
    }
    if (!on) return@Column
    Days(s.days) { onChange(s.copy(days = it)) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TimeBox("From", s.from, Modifier.weight(1f)) { onChange(s.copy(from = it)) }
        TimeBox("To", s.to, Modifier.weight(1f)) { onChange(s.copy(to = it)) }
    }
}

private enum class Off { CODE, TAG, NONE }

@Composable
private fun Unlock(a: MainActivity, state: State, step: Step, onBack: () -> Unit, onCode: () -> Unit) {
    var pick by rememberSaveable { mutableStateOf(if (a.hasNfc) null else Off.CODE) }
    var place by rememberSaveable { mutableStateOf(if (Repo.newCode != null) Repo.codeName else "") }
    val used = state.keys.map { it.name }.toSet()
    var what by remember { mutableStateOf(false) }
    SetupPage(step, if (used.isEmpty()) OFF_SWITCH else "Add another way to unlock", if (used.isNotEmpty()) "A tag or a code. Either one unlocks your phone." else if (a.hasNfc) OFF_WHY else "$OFF_WHY $NO_NFC", onBack, "Next", {
        a.message = null
        if (pick == Off.CODE) { a.newCode(place.trim()); onCode() } else { a.place = place.trim(); a.startPairing() }
    }, ready = place.isNotBlank() && place.trim() !in used && (pick == Off.CODE || pick == Off.TAG)) {
        a.message?.let { Text(it, color = Accent) }
        Choice(PRINT, CODE_IS, pick == Off.CODE) { pick = Off.CODE }
        if (a.hasNfc) {
            Choice("I have a tag", "Hold your phone against it.", pick == Off.TAG) { pick = Off.TAG }
            Choice("I don't have a tag yet", "See what it is and where to get one.", pick == Off.NONE) { pick = Off.NONE; what = true }
        }
        if (pick != Off.NONE) {
            Heading("Where will you keep it?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (KEPT - used).forEach { FilterChip(place == it, { place = it }, { Text(it) }) } }
            OutlinedTextField(place, { place = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Or type your own") }, singleLine = true)
        }
    }
    if (what) TagSheet("Print a code for now", { what = false; pick = Off.CODE }) { what = false }
}

/** What happens now, and what is still off. */
@Composable
private fun Last(a: MainActivity, state: State, step: Step, onBack: () -> Unit, onLeave: () -> Unit) {
    val zone = Repo.zone()
    val now = SteadyClock.now()
    val ready = state.ready(now, zone).firstOrNull()
    val mode = ready?.let { state.mode(it.mode) }
    val until = state.readyUntil(now, zone)
    val after = until?.let { state.nextFixed(now, zone) }?.first?.takeIf { it.id != mode?.id }
    val say = when {
        mode == null -> nextLabel(state, now, zone) ?: "Lock whenever you like."
        else -> (if (mode.isSimple) "It's daytime, so your phone gets simple now" else if (mode.isSleep) "It's time to sleep, so your phone goes quiet now" else "It's time for ${mode.spoken}") +
            (until?.let { ", until ${clock(it, zone)}." } ?: ".") + after?.let { " Then ${it.name} starts." }.orEmpty()
    }
    fun start(soon: Boolean) {
        onLeave(); Repo.asked()
        Repo.update { if (soon) it.startSoon(SteadyClock.now(), zone) else it.startReady(SteadyClock.now(), zone) }
    }
    SetupPage(step, "You're all set", say, onBack, if (mode == null) "Done" else "Start now", { if (mode == null) onLeave() else start(false) }, "In $DEFAULT_UNLOCK minutes".takeIf { mode != null }, { start(true) }) {
        a.message?.let { Text(it, color = Accent) }
        val backup = remember(a.refresh) { Backup.ready(a) }
        val quiet = remember(a.refresh) { Repo.quietOn() }
        if (!backup || !quiet) Heading("Still to turn on")
        if (!backup) StayOnRow(a, MUST)
        if (!quiet) NotificationsRow(a, MUST)
        Heading("Worth turning on")
        ConnectRows(a, state)
        // On a Samsung phone, only this app and its home screen go dark until then.
        var samsung by remember { mutableStateOf(false) }
        val dark = state.modes.find { it.dark }
        if (dark != null && remember(a.refresh) { Samsung.works && !Samsung.has(Samsung.Effect.DARK) }) Row2("Dark in all your apps", "One step left", "One step in Samsung's settings.", mark = WORTH) { samsung = true }
        if (samsung && dark != null) SamsungStep(a, dark, Samsung.Effect.DARK) { samsung = false }
        Heading("If you like")
        LockButtonRow(a)
        Text("Want a challenge? $APP can also lock at surprise times. Add them anytime under Modes.", Modifier.padding(top = 8.dp), color = Muted)
    }
}

/** The two ways to lock that need something to connect. An orange mark shows while one is off. */
@Composable
fun ConnectRows(a: MainActivity, state: State, drivingOnly: Boolean = false) {
    val (car, sound) = drivingLabel(state) to listeningLabel(state)
    Row2("Driving", car, if (!drivingOnly) "Your phone locks by itself in the car, and opens only maps and music." else "Locks by itself in the car.", mark = WORTH.takeIf { car != "On" }) { a.message = null; a.screen = Screen.DRIVING }
    Row2(LISTEN, sound, "Locks while they're connected.", mark = WORTH.takeIf { sound != "On" && !drivingOnly }) { a.message = null; a.screen = Screen.LISTENING }
}

@Composable
fun IslandRow(state: State) = SwitchRow(
    ISLAND, "While locked, only the time and your apps.", state.islandHome,
) { on -> Repo.edit { it.copy(islandHome = on) } }

@Composable
fun NotificationsRow(a: MainActivity, mark: Color? = null) {
    var ask by remember { mutableStateOf(false) }
    Row2("Hide notifications", if (remember(a.refresh) { Repo.quietOn() }) "On" else "Off", "From blocked apps, while you're locked.", mark = mark) { if (Repo.quietOn()) a.openNotifications() else ask = true }
    if (ask) AskAccess("Hide notifications", "$APP needs notification access to hide notifications from blocked apps during a lock and bring them back afterwards. It doesn't keep what they say. Find $APP in the list and switch it on.", a::openNotifications) { ask = false }
}

@Composable
fun StayOnRow(a: MainActivity, mark: Color? = null) = Row2(STAY_ON, if (remember(a.refresh) { Backup.ready(a) }) "On" else "Off", "A backup, if Android stops $APP.", mark = mark) { a.message = null; a.screen = Screen.BACKUP }

@Composable
fun LockButtonRow(a: MainActivity) {
    var steps by remember { mutableStateOf(false) }
    val on = remember(a.refresh) { Repo.tileAdded }
    Row2(LOCK_BUTTON, if (on) "On" else "Add", "Tap it to lock, or to scan your code.") { if (on) steps = true else a.addTile() }
    if (steps) AlertDialog(
        onDismissRequest = { steps = false },
        title = { Text("Change the button") },
        text = { Text("Only Android can do this:\n\n1. Swipe down twice, and tap the pencil.\n2. To remove $APP's button, tap the minus on it, or drag it out.\n3. To make it bigger or smaller, tap it and drag its edge. Not every phone can.") },
        confirmButton = { TextButton(onClick = { steps = false }) { Text("Got it") } },
    )
}

@Composable
private fun AskAccess(title: String, why: String, onOpen: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(title) },
    text = { Text(why) },
    confirmButton = { TextButton(onClick = { onClose(); onOpen() }) { Text("Open settings") } },
    dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
)

const val NO_NFC = "This phone can't read tags, but a printed code works just as well."

/** The words next to it say the same. */
@Composable
fun Teach(picture: Int, modifier: Modifier) = Image(painterResource(picture), null, modifier.aspectRatio(4f / 3f).clip(RoundedCornerShape(14.dp)).border(1.dp, Raised, RoundedCornerShape(14.dp)))

const val TAG_WHAT = "A small sticker, about the size of a coin. Hold the back of your phone against it, and $APP notices. It needs no battery."
const val TAG_BUY = "Shops call it an NFC tag. Look online for \"NTAG215 stickers\". They're cheap, and one is enough."

@Composable
fun WhatIsATag(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("What is a tag?") }
    if (open) TagSheet("Got it", { open = false }) { open = false }
}

/** The only place in the setup that names what tags are called in shops. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagSheet(action: String, onAction: () -> Unit, onClose: () -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
        Text("What is a tag?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Teach(R.drawable.teach_tag, Modifier.width(180.dp))
        Text(TAG_WHAT)
        Text("Your phone can already read one. There's nothing else to buy.")
        Text(TAG_BUY)
        Text("No tag yet? Print a code now, and add a tag any time.", color = Muted)
        Button(onAction, Modifier.fillMaxWidth()) { Text(action) }
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)

/** At the bottom of any other page opened from the guided setup. */
@Composable
fun BackToGuide(a: MainActivity) = Box(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 20.dp, vertical = 8.dp), Alignment.CenterEnd) {
    Button(onClick = { a.message = null; a.screen = Screen.HOME }) { Text("Continue setup") }
}
