package dev.nfckey.applock

import java.util.Locale
import java.time.temporal.ChronoUnit
import java.time.format.TextStyle
import java.time.ZoneId
import java.time.Instant
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// The colors themselves are in res/values/colors.xml, and values-night for dark.
val Ink @Composable get() = colorResource(R.color.ink)
val Panel @Composable get() = colorResource(R.color.panel)
val Raised @Composable get() = colorResource(R.color.raised)
val Accent @Composable get() = colorResource(R.color.accent)
private val Paper @Composable get() = colorResource(R.color.paper)
val Muted @Composable get() = colorResource(R.color.muted)

@Composable
fun LockTheme(content: @Composable () -> Unit) = MaterialTheme(
    (if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()).copy(
        primary = Accent, onPrimary = Ink, background = Ink, onBackground = Paper,
        surface = Ink, onSurface = Paper, onSurfaceVariant = Muted, surfaceContainer = Panel, surfaceContainerHigh = Panel,
        surfaceContainerHighest = Raised, primaryContainer = Raised, onPrimaryContainer = Accent,
        secondaryContainer = Accent, onSecondaryContainer = Ink, tertiaryContainer = Raised, onTertiaryContainer = Accent,
    )
) { Surface(Modifier.fillMaxSize(), color = Ink, content = content) }

@Composable
fun Dial(locked: Boolean, modifier: Modifier = Modifier, size: Dp = 126.dp) {
    val ring by animateColorAsState(if (locked) Accent else Panel, label = "ring")
    Box(
        Modifier.size(size).clip(CircleShape).then(modifier).background(colorResource(R.color.icon_sky).copy(alpha = if (locked) 1f else 0.7f)).border(4.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.ic_launcher_fg), if (locked) "Locked" else "Unlocked",
            // The launcher icon fills only the middle two thirds of its drawing.
            Modifier.requiredSize(size * 1.5f), alpha = if (locked) 1f else 0.7f,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockUi(a: MainActivity) {
    val state by Repo.state.collectAsState()
    if (a.welcome) return Welcome { Repo.welcomed = true; Repo.guide(true); a.welcome = false }
    if (a.consent) { BackHandler(onBack = a::disagree); return ConsentPage(a) }
    val setup = state.modes.any { it.id == a.editingMode && it.draft } && !state.noMode
    BackHandler(a.screen != Screen.HOME) {
        a.message = null
        a.screen = when (a.screen) {
            Screen.PAIR -> if (Repo.guide) Screen.HOME else Screen.KEYS
            Screen.FIND_TAG -> a.tagFrom
            // Before anything was chosen, going back is enough to call it off.
            Screen.EDIT_SCHEDULE -> return@BackHandler if (a.settingUp) { val own = state.mode(a.editingMode).own; a.dropMode(); a.screen = if (own) Screen.NAME else Screen.SUGGEST } else a.leaveTimes()
            Screen.APPS -> if (setup) return@BackHandler Unit.also { a.askSave = true } else Screen.MODES
            Screen.DRIVING_CARS -> if (Repo.carAsked) Screen.DRIVING else Screen.HOME.also { Repo.carAsked = true }
            Screen.NAME -> Screen.SUGGEST
            Screen.SUGGEST -> if (!state.noMode) Screen.MODES else Screen.HOME
            Screen.GUIDE, Screen.QUESTIONS, Screen.PERMISSIONS, Screen.CONTACT, Screen.ABOUT, Screen.LICENSES, Screen.PRIVACY, Screen.EMERGENCY -> Screen.HELP
            Screen.MOVE, Screen.APP_LIST -> Screen.MORE
            Screen.KEYS -> if (!state.noMode) Screen.MORE else Screen.HOME // During setup the next step is on the Lock tab.
            Screen.BACKUP, Screen.LABS -> Screen.MORE
            Screen.PAUSE_APPS, Screen.LIMITS -> Screen.LABS
            Screen.QR -> a.codeFrom
            Screen.SCAN -> a.scanFrom
            else -> Screen.HOME
        }
    }
    // Nothing can be changed while locked, so a lock that starts by itself leads back here.
    LaunchedEffect(state.locked) {
        if (state.locked) {
            a.justUnlocked = false
            if (a.screen !in READING && !(a.screen == Screen.SCAN && a.scanFrom == Screen.HOME)) a.screen = Screen.HOME
        }
    }
    // After an unlock the Lock tab has something to say, so the guide steps aside until then.
    val choosing = a.justUnlocked && state.pause != null && a.screen == Screen.HOME
    val guide = Repo.guide && !state.locked && !choosing
    if (state.locked) a.pickMode = false
    // Right after an unlock there is one question, and nothing else on the screen.
    if (choosing) return Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center) {
        RelockChoice(state) { a.justUnlocked = false }
    }
    if (a.pickMode) PickMode(a, state)
    else if (a.askSave && a.screen == Screen.APPS && !state.locked) FinishMode(a, state.mode(a.editingMode))
    else if (a.askTimes && a.screen == Screen.EDIT_SCHEDULE && !state.locked) a.editing?.let { AskTimes(a, it, state) }
    else if (a.askSpare && !state.locked) SpareTag(a)
    else if (!guide && a.screen in setOf(Screen.HOME, Screen.MODES, Screen.KEYS, Screen.MOVE, Screen.APP_LIST)) {
        if (Repo.newsRead || state.locked) StartNow(a, state) else WhatsChanged()
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (a.screen !in setOf(Screen.HOME, Screen.ACTIVITY, Screen.HELP)) BackArrow(a.onBackPressedDispatcher::onBackPressed)
        Box(Modifier.weight(1f)) {
            if (guide && a.screen == Screen.HOME) Guide(a, state)
            else when (a.screen) {
                Screen.HOME -> Home(a, state)
                Screen.ACTIVITY -> ActivityTab(a, state)
                Screen.HELP -> HelpTab(a, state)
                Screen.MODES -> Modes(a, state)
                Screen.APPS -> Apps(a, state.mode(a.editingMode), state)
                Screen.KEYS -> Keys(a, state)
                Screen.PAIR -> Pair(a, state)
                Screen.FIND_TAG -> FindTag(a)
                Screen.EDIT_SCHEDULE -> a.editing?.let { EditSchedule(a, it, state) }
                Screen.LISTENING -> Apps(a, state.listening, state)
                Screen.BACKUP -> BackupScreen(a)
                Screen.LICENSES -> LicensesScreen(a)
                Screen.PRIVACY -> PrivacyPage()
                Screen.CONTACT -> ContactPage(a, state)
                Screen.ABOUT -> AboutPage()
                Screen.EMERGENCY -> EmergencyPage(a, state)
                Screen.PERMISSIONS -> PermissionsScreen()
                Screen.GUIDE -> GuidePage()
                Screen.QUESTIONS -> QuestionsPage()
                Screen.ALWAYS_ON -> AlwaysOn(state)
                Screen.SUGGEST -> Suggestions(a, state)
                Screen.NAME -> NameMode(a, state)
                Screen.MORE -> MoreSettings(a, state)
                Screen.MOVE -> MoveScreen(a)
                Screen.LABS -> LabsScreen(a, state)
                Screen.PAUSE_APPS -> PauseApps(state)
                Screen.LIMITS -> LimitsPage(a, state)
                Screen.QR -> QrPage(a, state)
                Screen.SCAN -> Scan(a)
                Screen.APP_LIST -> AppListScreen(a)
                Screen.DRIVING -> Apps(a, state.driving, state)
                Screen.DRIVING_CARS -> DrivingCars(a, state)
            }
        }
        val tabs = listOf(Screen.HOME to "Lock", Screen.ACTIVITY to "Activity", Screen.HELP to "Help")
        val tab = tabs.indexOfFirst { it.first == a.screen }
        if (setup && a.screen == Screen.APPS) DoneBar(a, state.mode(a.editingMode))
        else if (guide) { if (a.screen !in setOf(Screen.HOME, Screen.PAIR, Screen.NAME, Screen.EDIT_SCHEDULE)) BackToGuide(a) }
        else if (tab >= 0) {
            PrimaryTabRow(tab, containerColor = Ink, contentColor = Accent) {
                tabs.forEach { (screen, name) -> Tab(a.screen == screen, { a.screen = screen }, text = { Text(name) }, unselectedContentColor = Muted) }
            }
        }
    }
}

/** Does the same as the phone's own Back. */
@Composable
fun BackArrow(onBack: () -> Unit, modifier: Modifier = Modifier) = IconButton(onClick = onBack, modifier.padding(start = 8.dp)) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Accent) }

@Composable
private fun Home(a: MainActivity, state: State) {
    val blockerOn = remember(a.refresh) { Repo.blockerOn() }
    var settled by remember(a.refresh) { mutableStateOf(Repo.protectionSettled()) }
    val advanced = remember(a.refresh) { advancedProtection(a) }
    val (byHand, handUntil) = state.byHand(SteadyClock.now(), Repo.zone())
    val setUp = blockerOn && state.keys.isNotEmpty()
    val ready = setUp && byHand.any { it.filled }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val off = if (ready) state.offLabel(SteadyClock.now(), Repo.zone()) else null
        val pauses = state.pausesLabel(SteadyClock.now(), Repo.zone())
        // A little smaller when there is more to say, so that everything still fits without scrolling.
        Dial(state.locked, if (state.locked || !ready) Modifier else Modifier.combinedClickable(
            onLongClickLabel = "Lock", onLongClick = { a.report(Repo.lockNow()) }, onClick = { a.message = "Keep holding to lock your phone." },
        ), if (off == null && pauses == null) 126.dp else 96.dp)
        Text(if (state.locked) "Locked" else "Unlocked", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        // Before the ways to lock, as it says what they start.
        off?.let { Text(it.wholeTimes(), color = Accent, textAlign = TextAlign.Center) }
        val about = when {
            state.locked -> "Your phone has been locked for ${elapsed(state.lockedAt)}."
            state.pause != null -> relockLabel(state.through(state.paused(SteadyClock.now(), Repo.zone())), state.pause.until) + " " + state.waysTo("lock now")
            off != null -> state.waysTo("start it now")
            ready -> state.waysTo("lock${if (handUntil != null || byHand.size == 1) " in\n${byHand.joinToString(" and ") { it.spoken }}" else ""}${handUntil?.let { " until ${clock(it)}" }.orEmpty()}")
            state.keys.isEmpty() -> "Nothing locks until you add a tag or a printed code."
            state.noMode -> "Almost ready."
            blockerOn && state.onlyDevices -> "Locks by itself while your device is connected."
            blockerOn -> "${state.current.spoken} has no apps chosen yet."
            else -> "One more step before it can lock."
        }
        // Tapping the sentence scans, as the QR code is one of the ways in it.
        val scans = SCAN_WAY.takeIf { ready && !state.locked && it in about }
        Text(
            buildAnnotatedString {
                append(about)
                scans?.let { about.indexOf(it).let { at -> addStyle(SpanStyle(Accent, textDecoration = TextDecoration.Underline), at, at + SCAN_WAY.length) } }
            }, if (scans == null) Modifier else Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = SCAN, onClick = a::scan).heightIn(min = 48.dp), color = Muted, textAlign = TextAlign.Center,
        )
        if (state.locked) {
            Text(state.lockLine.wholeTimes(), color = Accent, textAlign = TextAlign.Center)
            Text(state.stillWorks, color = Muted, textAlign = TextAlign.Center)
        } else if (blockerOn) {
            val now by produceState(SteadyClock.now(), a.refresh) { while (true) { value = SteadyClock.now(); delay(10_000) } }
            pauses?.let { Text(it.wholeTimes(), color = Muted, textAlign = TextAlign.Center) }
            nextLabel(state, now, Repo.zone())?.let { Text(it.wholeTimes(), color = Accent, textAlign = TextAlign.Center) }
        }
        val clock by produceState(SteadyClock.note(), a.refresh) { while (true) { value = SteadyClock.note(); delay(10_000) } }
        clock?.let { Text(it, color = Accent, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
        state.lockCauses.forEach { Text(it, color = Muted) }
        if (state.waitUntil != 0L) Text("Lost tag: ${waitLabel(state.waitUntil)}", color = Accent, textAlign = TextAlign.Center)
        a.message?.let { Text(it, color = Accent, textAlign = TextAlign.Center) }
        if (state.locked && state.keys.any { it.printed }) TextButton(onClick = a::scan) { Text(SCAN) }

        if (!state.locked) MissedCard()
        InviteCard(a, state)
        if (advanced) Card(
            "Advanced Protection is on", "From Android 17, this Android setting stops apps like ${BuildConfig.APP_NAME} from blocking. To keep using ${BuildConfig.APP_NAME}, look for Advanced Protection in your phone's security settings.",
            if (state.locked) null else "Open security settings", a::openSecurity,
        )
        if (state.autoOff) Card(
            "Automatic locks are off", "Your modes' times, driving and devices won't lock your phone until you turn them back on. If you lost your tag, add a new one first.",
            "Add a tag", { a.message = null; a.screen = Screen.KEYS }, "Turn automatic locks back on", { Repo.setUp { s, now, zone -> s.automaticOn(now, zone) } },
        )
        if (!a.nfcOn && state.keys.any { !it.printed }) Card("NFC is off", "Your phone can't sense your tag until it's on.", "Turn on NFC", a::openNfc)
        val backupOn = remember(a.refresh) { Backup.ready(a) }
        if (!blockerOn && state.locked && backupOn) {
            Card("App blocking has stopped", "The backup is blocking your apps for now. Unlock with your tag, then come back here to switch the main one on again.")
        } else if (!blockerOn) {
            Card(
                if (state.locked) "Blocking has stopped working" else "Turn on app blocking",
                BLOCKING,
                "Open settings", a::openAccessibility, "App info".takeIf { !BuildConfig.PLAY }, a::openAppInfo,
            )
        }

        // Switched on, but Android hasn't connected it. Give it a moment before saying so.
        val stalled by produceState(false, blockerOn, a.refresh) {
            while (blockerOn) { delay(Backup.SETTLE); value = !BlockerService.running }
            value = false
        }
        if (stalled) {
            val fix = "Android has app blocking switched on, but it isn't running."
            if (state.locked) Card("App blocking has stopped", fix + (if (backupOn) " The backup is blocking your apps for now." else "") + " Restarting your phone usually fixes it.")
            else Card("App blocking has stopped", "$fix Switch ${BuildConfig.APP_NAME} off and on again, or restart your phone.", "Open accessibility settings", a::openAccessibility)
        }

        if (blockerOn && state.keys.isEmpty()) Card(
            OFF_SWITCH, if (a.hasNfc) "It locks your phone, and it's the way to unlock it again: a code you print for free, or a small tag that costs very little." else NO_NFC,
            "Print a QR code", a::makeCode, "Use a tag".takeIf { a.hasNfc }, a::startPairing,
        )
        if (blockerOn && state.keys.isNotEmpty() && state.noMode) Card(
            "Pick your first mode", "A mode, such as Work or Sleep, says which apps are allowed.", "Pick a mode", { a.screen = Screen.SUGGEST },
        ) else if (blockerOn && state.keys.isNotEmpty() && !state.locked && state.modes.none { it.filled }) Card(
            "Choose which apps to allow", "Tick the apps for ${state.current.spoken}. Every other app is blocked during a lock.", "Pick apps", { a.editMode(state.current.id) },
        )

        if (setUp && !ready && !state.locked && state.onlyDevices) Card(
            "Want to lock by hand too?", "${listed(state.modes.filter { it.filled }.map { it.spoken })} only ${if (state.modes.count { it.filled } == 1) "locks" else "lock"} with a device. Add another mode to lock with your tag at any time.", "Add a mode", { a.screen = Screen.SUGGEST },
        )

        if ((ready || state.onlyDevices && setUp) && !state.locked && settled && !Repo.carAsked && state.drivingOn(SteadyClock.now()) && state.drivingCars.isEmpty()) Card(
            "Which of these is your car?", "Your phone locks by itself in the car, and opens only maps and audio. With Android Auto you can skip this.",
            "Pick your car", { a.screen = Screen.DRIVING_CARS }, "Skip", { Repo.carAsked = true; a.refresh() },
        )

        if ((ready || state.onlyDevices && setUp) && !settled && !state.locked) {
            if (BuildConfig.PLAY) Card(PROTECTION, PROTECT, "Turn on", a::openAdmin, "No thanks", { Repo.protectionAsked = true; settled = true })
            else Card("Keep ${BuildConfig.APP_NAME} from being uninstalled", UNINSTALL, "Turn on", a::openAdmin)
        }

        // No way around the lock, so it can be changed at any time.
        if (state.locked) {
            Row2(JOIN_WIFI, "", "Opens your phone's Wi-Fi page", onClick = a::openWifi)
            AppearanceRow()
        }
        if (!state.locked) {
            Row2("Modes", if (state.noMode) "Add" else "${state.modes.size}", "Which apps to allow, and when") { a.message = null; a.screen = Screen.MODES }
            Row2("Driving", drivingLabel(state), "Locks by itself in the car") { a.message = null; a.screen = Screen.DRIVING }
            Row2(LISTEN, listeningLabel(state), "Lock while they're connected") { a.message = null; a.screen = Screen.LISTENING }
            Row2("Always On", countLabel(state.alwaysOn.size), "These apps are never blocked") { a.message = null; a.screen = Screen.ALWAYS_ON }
            Row2("More Settings", "", "Tags, island home screen and more") { a.message = null; a.screen = Screen.MORE }
        }
    }
}

const val JOIN_WIFI = "Join a Wi-Fi network"

/** Such as "unlocks in 11 h 59 min, at 3:20 AM". */
@Composable
fun waitLabel(until: Long): String {
    val now by produceState(SteadyClock.now(), until) { while (true) { value = SteadyClock.now(); delay(10_000) } }
    return "unlocks in ${minutesLabel(((until - now + 59_999) / 60_000).toInt().coerceAtLeast(1))}, at ${clock(until)}"
}

@Composable
private fun elapsed(since: Long): String {
    val now by produceState(SteadyClock.now(), since) {
        while (true) { value = SteadyClock.now(); delay(10_000) }
    }
    return longLabel(((now - since) / 60_000).coerceAtLeast(0))
}

/** "1 hour 20 minutes", in words because it is part of a sentence. */
fun longLabel(minutes: Long): String {
    fun count(n: Long, unit: String) = if (n == 0L) null else "$n $unit${if (n == 1L) "" else "s"}"
    return listOfNotNull(count(minutes / 60, "hour"), count(minutes % 60, "minute")).joinToString(" ").ifEmpty { "less than a minute" }
}

@Composable
fun Card(title: String, body: String, action: String? = null, onAction: () -> Unit = {}, action2: String? = null, onAction2: () -> Unit = {}) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(18.dp), Arrangement.spacedBy(8.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(body, color = Muted, style = MaterialTheme.typography.bodyMedium)
        if (action != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onAction) { Text(action) }
            if (action2 != null) OutlinedButton(onClick = onAction2) { Text(action2) }
        }
    }

@Composable
fun Row2(label: String, value: String, hint: String? = null, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = if (hint == null) 18.dp else 11.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(label)
        if (hint != null) Text(hint, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(Modifier.width(12.dp))
    Text(value, Modifier.widthIn(max = if (hint == null) 160.dp else 110.dp), color = Accent, textAlign = TextAlign.End, maxLines = if (hint == null) 1 else 2, overflow = TextOverflow.Ellipsis)
}

@Composable
fun SwitchRow(title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(18.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title)
        Text(body, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
    Switch(on, null)
}

/** What most people set once. */
@Composable
private fun MoreSettings(a: MainActivity, state: State) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp),
) {
    Text("More Settings", style = MaterialTheme.typography.headlineSmall)
    a.message?.let { Text(it, color = Accent) }
    Heading("Tags and look")
    Row2("Tags", if (state.keys.isEmpty()) "Add" else "${state.keys.size}", "And QR codes, to lock and unlock this phone.") { a.message = null; a.screen = Screen.KEYS }
    Row2("Quick Settings button", if (remember(a.refresh) { Repo.tileAdded }) "On" else "Add", "Lock from the panel you swipe down.") { a.addTile() }
    AppearanceRow()
    Heading("While you're locked")
    SwitchRow(
        ISLAND, "Turn your home screen into a peaceful island. While you're locked, it shows only the time and the apps you allow.", state.islandHome,
    ) { on -> Repo.islandAsked = true; Repo.edit { it.copy(islandHome = on) } }
    if (BuildConfig.PLAY) {
        var on by remember(a.refresh) { mutableStateOf(Repo.adminOn()) }
        // Turning it on is up to Android, which asks first.
        SwitchRow(PROTECTION, "During a lock, ${BuildConfig.APP_NAME} can't be uninstalled, and your phone's Settings stay closed, except for Wi-Fi.", on) { if (it) a.openAdmin() else if (Repo.unprotect()) on = false }
    }
    var askQuiet by remember { mutableStateOf(false) }
    Row2("Hide notifications", if (remember(a.refresh) { Repo.quietOn() }) "On" else "Off", "From blocked apps, while you're locked.") { if (Repo.quietOn()) a.openNotifications() else askQuiet = true }
    if (askQuiet) AlertDialog(
        onDismissRequest = { askQuiet = false },
        title = { Text("Hide notifications") },
        text = { Text("${BuildConfig.APP_NAME} needs notification access to hide notifications from blocked apps during a lock and bring them back afterwards. It doesn't keep what they say. Find ${BuildConfig.APP_NAME} in the list and switch it on.") },
        confirmButton = { TextButton(onClick = { askQuiet = false; a.openNotifications() }) { Text("Open settings") } },
        dismissButton = { TextButton(onClick = { askQuiet = false }) { Text("Cancel") } },
    )
    Row2("Backup blocker", if (remember(a.refresh) { Backup.ready(a) }) "On" else "Off", "Keeps blocking if Android switches the main one off.") { a.message = null; a.screen = Screen.BACKUP }
    Heading("Setup and files")
    Row2("Setup, step by step", "", "Goes through whatever isn't switched on yet.") { a.message = null; Repo.guide(true); a.screen = Screen.HOME }
    Row2("Move to a new phone", "", "Copy your setup with a file.") { a.message = null; a.screen = Screen.MOVE }
    Row2("Save app list", "", "A file that shows how your apps are sorted and suggested.") { a.message = null; a.screen = Screen.APP_LIST }
    Heading("Optional extras")
    Row2("Labs", "", "New things to try, all off at first.") { a.message = null; a.screen = Screen.LABS }
}

@Composable
fun Heading(text: String) = Text(text, Modifier.padding(top = 8.dp).semantics { heading() }, fontWeight = FontWeight.SemiBold)

/** Shown after a key tap: what was locking the phone, and what each choice does to it. Ignoring it is fine, as the first choice already applies. */
@Composable
fun RelockChoice(state: State, onDone: () -> Unit) {
    val pause = state.pause ?: return
    val now = pause.until - DEFAULT_UNLOCK * 60_000L
    val zone = Repo.zone()
    val held = remember(pause) { state.paused(now, zone) }
    // A time by which the lock is over anyway is the same as ending it.
    val times = listOf(DEFAULT_UNLOCK, 30).map { it to now + it * 60_000L }.filter { (_, at) -> state.through(held).any { it.until == null || it.until > at } }
    fun choose(minutes: Int?) { Repo.chooseUnlock(minutes); onDone() }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Dial(locked = false)
        Text(if (times.isEmpty()) "Unlocked" else "Choose how long to unlock", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (times.isNotEmpty()) Text("If you don't choose, it's ${minutesLabel(DEFAULT_UNLOCK)}.", color = Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        times.forEach { (m, at) -> Choice(minutesLabel(m), "Locks again at ${clock(at)}.") { choose(m) } }
        Choice(endLabel(state, held), laterLabel(state, now, zone, held.any { it.mode == DRIVING && it.id != "manual" })) { choose(null) }
    }
}

/** Names what ending it ends. "Early" only when it would have ended by itself. */
fun endLabel(state: State, held: List<Reason>): String {
    val names = held.map { state.mode(it.mode).spoken }.distinct()
    return "End ${names.joinToString(" and ").ifEmpty { "this lock" }}${if (held.isNotEmpty() && held.all { it.until != null }) " early" else ""}"
}

@Composable
private fun Choice(title: String, effect: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, Muted, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
) {
    Text(title, color = Accent, fontWeight = FontWeight.SemiBold)
    Text(effect, color = Muted, style = MaterialTheme.typography.bodyMedium)
}

/** The next lock at a set time. Surprise ones are never hinted at. During a timed unlock, the line above says when it locks again. */
fun nextLabel(state: State, now: Long, zone: ZoneId) = if (state.active) null else state.nextFixed(now, zone)?.let { (mode, start) -> "Next scheduled lock:\n${modeName(mode.name)} ${startsAt(now, start)}" }

/** What a timed unlock ending at [at] leads to. */
fun relockLabel(held: List<Reason>, at: Long): String {
    val left = held.filter { it.until == null || it.until > at }
    val end = if (left.any { it.until == null }) null else left.mapNotNull { it.until }.maxOrNull()
    return when {
        left.isEmpty() -> "This lock will be over by then."
        end == null -> "Locks at ${clock(at)}."
        else -> "Locks at ${clock(at)}, until ${clock(end)}."
    }
}

/** What can still lock the phone once this lock is ended, or null if nothing will. */
fun listed(words: List<String>) = if (words.size < 2) words.joinToString() else words.dropLast(1).joinToString(", ") + " and " + words.last()

fun laterLabel(state: State, now: Long, zone: ZoneId, driving: Boolean = false): String {
    val next = state.nextFixed(now, zone)?.let { (mode, start) ->
        val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), Instant.ofEpochMilli(start).atZone(zone).toLocalDate())
        val day = when (days) { 0L -> "today"; 1L -> "tomorrow"; in 2L..6L -> Instant.ofEpochMilli(start).atZone(zone).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH); else -> day(start, zone) }
        "Next: ${mode.spoken}, $day at ${clock(start)}."
    }
    // Only what is set up and switched on. After ending Driving, the car has just been dealt with.
    val surprise = state.surprises(now).map { it.spoken }.sorted()
    val devices = listOfNotNull(
        "headphones".takeIf { state.deviceModes(now).any { it.id == LISTENING } }, "connected devices".takeIf { state.deviceModes(now).any { it.id != LISTENING } },
        "car's Bluetooth".takeIf { !driving && !state.autoOff && state.drivingOn(now) && state.drivingCars.isNotEmpty() },
    )
    val still = when {
        surprise.isEmpty() && devices.isEmpty() -> null
        surprise.isEmpty() -> "Your ${listed(devices)} can still lock it."
        devices.isEmpty() -> "${listed(surprise)} can still lock it by surprise."
        else -> "${listed(surprise)} can still lock it by surprise, and so can your ${listed(devices)}."
    }
    return listOfNotNull("Unlocked for the rest of this drive.".takeIf { driving }, next, still).joinToString(" ").ifEmpty {
        if (!state.autoOff && (state.schedules + state.otherCars).isNotEmpty()) "What you paused goes on by itself later." else "Stays unlocked until you lock it."
    }
}

@Composable
private fun Apps(a: MainActivity, mode: Mode, state: State) {
    key(mode.id) { AppList(a, mode, state) }
}

/** Above a mode's list of apps. They come on top of the Always On apps, if there are any. */
fun allowedLine(mode: Mode, state: State): String {
    val extra = if (state.alwaysOn.isEmpty()) "" else "extra "
    val where = if (mode.id == LISTENING) "with headphones and speakers" else "in ${mode.spoken}"
    return when (val n = mode.allowed.size) {
        0 -> if (mode.draft) "Nothing is ticked yet." else "No ${extra}apps are allowed $where."
        1 -> "1 ${extra}app is allowed $where."
        else -> "$n ${extra}apps are allowed $where."
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppList(a: MainActivity, mode: Mode, state: State) {
    var query by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(mode.name) }
    val swiped = remember { Swiped() }
    var deleting by remember { mutableStateOf(false) }
    // Hideaway has no list, unless apps were ticked in it before.
    var list by remember { mutableStateOf(!mode.everything) }
    if (deleting) DeleteMode(mode, state, { deleting = false }) { deleting = false; a.screen = Screen.MODES; Repo.edit { it.deleteMode(mode.id) } }
    // The allowed apps come first, in the order they had when this screen opened.
    val apps = rememberApps(state.alwaysOn, if (mode.isOutside) a.refresh else 0) { it.pkg !in mode.allowed }
    fun edit(change: (Mode) -> Mode) = Repo.edit { it.editMode(mode.id, change) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            if (mode.id == DRIVING) DrivingTop(a, state)
            else if (mode.id == LISTENING) ListeningTop(a, state)
            else {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    // While it's being set up, "Done" keeps the name with everything else.
                    if (mode.draft) OutlinedTextField(
                        name, { name = capital(it.take(24)); if (name.isNotBlank()) edit { m -> m.copy(name = name.trim()) } },
                        Modifier.weight(1f), label = { Text("Mode name") }, singleLine = true,
                    ) else NameField("Mode name", mode.name, Modifier.weight(1f), ::capital) { edit { m -> m.copy(name = it) } }
                    if (!mode.draft) IconButton(onClick = { deleting = true }, Modifier.padding(top = 8.dp)) { Icon(painterResource(R.drawable.ic_trash), "Delete this mode", tint = Accent) }
                }
                ModeTimes(a, mode, state, swiped)
                if (!mode.draft && (mode.isOutside || state.outings(mode).isNotEmpty())) Outings(a, mode, state, swiped)
                UndoTime(state, swiped)
            }
            if (!list) return@item Everything(a, state)
            if (mode.suggestion == Suggestion.HIDEAWAY.name && !mode.everything) Column(Modifier.padding(top = 12.dp)) {
                Card("Some apps are allowed", "${mode.summary()}, because they were ticked here before.", "Allow no apps", { edit { it.pick(emptySet()) }; list = false })
            }
            Text("Tick the apps to allow", Modifier.padding(top = 20.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold)
            Text((if (state.alwaysOn.isEmpty()) "While locked, every other app is blocked, and so is any app you install later." else "Your Always On apps open too. Every other app is blocked, and so is any you install later.") + " $CALLS", color = Muted)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Search") }, singleLine = true)
            Text(
                allowedLine(mode, state), color = if (mode.allowed.isEmpty()) Accent else Muted,
            )
        }
        if (mode.isOutside && query.isBlank() && apps.isNotEmpty() && apps.none { it.trail } && !state.locked) item { GetOutside() }
        if (list) appRows(
            apps, query, ticked = { it.pkg in mode.allowed }, first = { mode.suggests(it) },
            onUntickAll = { group -> edit { it.pick(it.allowed - group.map { e -> e.pkg }.toSet()) } },
        ) { e -> edit { it.pick(if (e.pkg in it.allowed) it.allowed - e.pkg else it.allowed + e.pkg) } }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

fun either(names: List<String>) = if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString() + " or " + names.last()

/** When this mode locks the phone. */
@Composable
private fun ModeTimes(a: MainActivity, mode: Mode, state: State, swiped: Swiped) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    val now = SteadyClock.now()
    val times = state.times(mode)
    val devices = state.devices(mode)
    val offs = times.map { it.offUntil } + devices.map { it.offUntil }
    // Paused as a whole, or else only a part of it, which then says so itself.
    val paused = state.pausedUntil(mode, now)
    var pausing by remember { mutableStateOf(false) }
    fun pause(until: Long) = Repo.setUp { it, time, zone -> it.pauseMode(mode, until, time, zone) }
    if (pausing) PauseDialog(mode.spoken, ::pause) { pausing = false }
    Text("When it locks", Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold)
    if (paused != null) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${pausedLabel(paused, Repo.zone())}.${if (state.deviceOnly(mode)) "" else " You can still lock by hand."}".wholeTimes(), Modifier.weight(1f).padding(end = 12.dp), color = Accent)
        Button(onClick = { pause(0) }) { Text("Resume") }
    }
    WaitingRow(a, mode, state)
    times.forEach { s -> SwipeTime(a, state, swiped, s, if (s.on(now) || paused != null) s.subtitle() else pausedLabel(s.offUntil, Repo.zone())) }
    // From up to 0.17, when any mode could have devices.
    var switchingOff by remember { mutableStateOf<Car?>(null) }
    fun change(car: Car, until: Long?) = Repo.edit { s -> s.copy(cars = s.cars.mapNotNull { if (it.address != car.address) it else until?.let { u -> it.copy(offUntil = u) } }) }
    switchingOff?.let { car -> PauseDialog(car.name, { change(car, it) }, "Stop using it", { change(car, null) }) { switchingOff = null } }
    devices.forEach { car -> SwitchRow("With ${car.name}", if (car.on(now)) "Locks while it's connected." else pausedLabel(car.offUntil, Repo.zone()) + ".", car.on(now)) { if (it) change(car, 0) else switchingOff = car } }
    if (times.isNotEmpty() && devices.isNotEmpty()) Text("It locks at those times too, even when nothing is connected.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    if (times.isEmpty() && devices.isNotEmpty()) Text("Only then: when you lock by hand, ${mode.spoken} isn't one of your choices.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    if (devices.isNotEmpty() && !mode.everything) Text("When it connects during another mode, the apps you tick here open too, except in Hideaway.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    if (offs.isNotEmpty()) return@Column Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        TextButton(onClick = { a.editSchedule(state.anotherTime(mode.id)) }) { Text(if (times.isEmpty()) "Add a time" else "Add another time") }
        if (paused == null && !mode.draft) TextButton(onClick = { pausing = true }) { Text("Pause ${mode.spoken}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    if (state.outings(mode).isNotEmpty()) return@Column Row2("Times that repeat", "Add") { a.editSchedule(state.startSchedule(mode.id)) }
    val offered = remember(mode.id) { state.startSchedule(mode.id) }
    val set = { a.suggestSchedule(offered) }
    Card("Only when you lock by hand", "It can also lock by itself, such as ${offered.title().replaceFirstChar(Char::lowercase)}${if (offered.random) ", by surprise" else ""}.".wholeTimes(), "Add a time", set)
}

@Composable
private fun Keys(a: MainActivity, state: State) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp),
) {
    Text("Tags", style = MaterialTheme.typography.headlineSmall)
    Text(if (state.keys.isEmpty()) "Your off switch: a tag or a printed code locks and unlocks this phone. Nothing locks until you add one." else "Any of these locks and unlocks this phone. Tags are only read, never changed.", color = Muted)
    a.message?.let { Text(it, color = Accent) }
    state.keys.forEach { key ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(18.dp)) {
            key(key.id) { NameField("Name", key.name, Modifier.fillMaxWidth()) { new -> Repo.edit { s -> s.copy(keys = s.keys.map { if (it.id == key.id) it.copy(name = new) else it }) } } }
            Spacer(Modifier.height(8.dp))
            Text(if (key.printed && key.id !in Repo.codes) "${key.details}. This one can't be printed again, so if you lose the paper, make a new one." else key.details, color = Muted, style = MaterialTheme.typography.bodySmall)
            Row {
                if (!key.printed) TextButton(onClick = { a.copy(key.details) }) { Text("Copy details") }
                else if (key.id in Repo.codes) TextButton(onClick = { a.openCode(key.id) }) { Text("Show code") }
                TextButton(onClick = { Repo.edit { s -> s.copy(keys = s.keys.filter { it.id != key.id }) }; Repo.dropCodes() }) { Text("Remove") }
            }
        }
    }
    UnfinishedCode(a)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (a.hasNfc) Button(onClick = a::startPairing) { Text(if (state.keys.isEmpty()) "Add your first tag" else "Add another tag") }
        OutlinedButton(onClick = a::makeCode) { Text("Print a QR code") }
    }
}

@Composable
private fun Pair(a: MainActivity, state: State) {
    a.newKey?.let { return NameTag(a, it, state) }
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Dial(a.firstScan != null)
        Spacer(Modifier.height(32.dp))
        Text(if (a.firstScan == null) "Hold your phone against the tag" else "Got it. Lift off, then tap once more", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        if (a.hasNfc) Text(a.message ?: "The sensor is on the back of the phone, usually in the upper half.", color = Muted, textAlign = TextAlign.Center)
        else Card("Print a QR code instead", NO_NFC, "Print a QR code", a::makeCode)
        if (a.hasNfc && a.firstScan == null) TextButton(a::findTag, Modifier.padding(top = 16.dp)) { Text(NO_TAG) }
        if (!a.nfcOn) {
            Spacer(Modifier.height(24.dp))
            Card("NFC is off", "Your phone can't sense your tag until it's on.", "Turn on NFC", a::openNfc)
        }
    }
}

/** Where people keep a tag or a printed code. */
val KEPT = listOf("Fridge", "Closet", "Front door", "Desk", "Keychain")

/** Comes before the tag is added, because something may be due that locks the phone as soon as it is. */
@Composable
private fun NameTag(a: MainActivity, key: Key, state: State) = Column(
    Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(28.dp), Arrangement.spacedBy(16.dp),
) {
    var name by remember(key.id) { mutableStateOf("") }
    val due = remember(key.id) { state.waitingFor(key, SteadyClock.now(), Repo.zone()).joinToString(", ") { it.label } }
    Text("Name this tag", style = MaterialTheme.typography.headlineSmall)
    Text("Where will you keep it? You can change the name later.", color = Muted)
    OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Name") }, placeholder = { Text(key.name) }, singleLine = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (KEPT - state.keys.map { it.name }.toSet()).forEach { FilterChip(name == it, { name = it }, { Text(it) }) }
    }
    if (due.isNotEmpty()) Card("Your phone will lock right away", "Something you set up is due now: $due. Once you add this tag, your phone locks. Tap the tag to unlock it early.")
    Row {
        Button(onClick = { a.addKey(key.copy(name = name.trim().ifEmpty { key.name })) }) { Text(if (due.isEmpty()) "Add this tag" else "Add this tag and lock") }
        TextButton(onClick = { a.newKey = null; a.screen = Screen.HOME }, Modifier.padding(start = 8.dp)) { Text("Not now") }
    }
}

/** Setting up a schedule in the middle of its hours doesn't lock at once, so ask when. Waits until the lock can work. */
@Composable
private fun StartNow(a: MainActivity, state: State) {
    if (!Repo.askStart || !remember(a.refresh) { Repo.blockerOn() }) return
    val zone = Repo.zone()
    val (modes, until) = state.byHand(SteadyClock.now(), zone)
    if (until == null || state.active) return
    fun soon() { Repo.asked(); Repo.update { it.startSoon(SteadyClock.now(), zone) } }
    Window("Lock now?", "It's time for ${modes.joinToString(" and ") { it.spoken }}, until ${clock(until, zone)}.".wholeTimes(), ::soon) {
        Button(onClick = { Repo.asked(); a.message = null; Repo.update { it.startReady(SteadyClock.now(), zone) } }, Modifier.fillMaxWidth()) { Text("Lock now") }
        TextButton(onClick = ::soon, Modifier.fillMaxWidth()) { Text("In $DEFAULT_UNLOCK minutes") }
    }
}

/** For locking by hand when no schedule says which apps to block. Closing it leaves the phone unlocked. */
/** How long a lock by hand would last. It only borrows a mode's apps, not its times. */
fun handLabel(state: State, now: Long, zone: ZoneId) = "Your phone will stay locked until you ${if (state.keys.none { it.printed }) "tap your tag" else if (state.keys.all { it.printed }) "scan your QR code" else "tap your tag or scan your QR code"}" +
    state.nextFixed(now, zone)?.let { (mode, start) -> ", or until ${mode.spoken} starts ${startsAt(now, start)}" }.orEmpty() + ". Until then, which mode's apps do you want to allow?"

@Composable
private fun PickMode(a: MainActivity, state: State) = Window("You're not in a scheduled mode right now", handLabel(state, SteadyClock.now(), Repo.zone()).wholeTimes(), { a.pickMode = false }) {
    state.usable.forEachIndexed { i, m ->
        val lock = { a.report(Repo.lockNow(m.id)) }
        val label = "${m.name}: ${when (m.allowed.size) { 0 -> "only Always On"; 1 -> "1 app"; else -> "${m.allowed.size} apps" }}"
        if (i == 0) Button(lock, Modifier.fillMaxWidth()) { Text(label) } else OutlinedButton(lock, Modifier.fillMaxWidth()) { Text(label) }
    }
    TextButton(onClick = { a.pickMode = false }, Modifier.fillMaxWidth()) { Text("Not now") }
}

/** A new mode is finished or thrown away, never left half-made. */
@Composable
private fun FinishMode(a: MainActivity, mode: Mode) {
    val close = { a.askSave = false }
    val empty = mode.allowed.isEmpty() && !mode.everything
    Window(if (empty) "Allow no apps?" else "Add ${mode.spoken}?", if (empty) "Nothing is ticked in ${mode.spoken}, so only phone calls, your phone's alarm clock and your Always On apps would work." else null, close) {
        if (empty) {
            Button(onClick = close, Modifier.fillMaxWidth()) { Text("Choose apps") }
            OutlinedButton(onClick = a::saveMode, Modifier.fillMaxWidth()) { Text("Allow no apps") }
        } else {
            Button(onClick = a::saveMode, Modifier.fillMaxWidth()) { Text("Add ${mode.spoken}") }
            OutlinedButton(onClick = close, Modifier.fillMaxWidth()) { Text("Keep editing") }
        }
        TextButton(onClick = a::dropMode, Modifier.fillMaxWidth()) { Text("Don't add this mode") }
    }
}

/** Stays below the list of apps, however long that is. */
@Composable
private fun DoneBar(a: MainActivity, mode: Mode) = Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    TextButton(onClick = a::dropMode) { Text("Don't add this mode") }
    Button(onClick = { if (mode.allowed.isEmpty() && !mode.everything) a.askSave = true else a.saveMode() }) { Text("Done") }
}

@Composable
private fun WhatsChanged() = Window("What's changed", null, Repo::readNews) {
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
        remember { Repo.news() }.forEach { Row { Text("•", Modifier.width(18.dp), color = Accent); Text(it) } }
    }
    Button(onClick = Repo::readNews, Modifier.fillMaxWidth()) { Text("Got it") }
}

/** A small window with one short sentence, and buttons below each other. */
@Composable
fun Window(title: String, text: String?, onClose: () -> Unit, buttons: @Composable ColumnScope.() -> Unit) = Dialog(onClose) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Ink).verticalScroll(rememberScrollState()).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        text?.let { Text(it, Modifier.padding(top = 8.dp), color = Muted, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(20.dp))
        buttons()
    }
}

/** Losing the only tag is the worst that can happen, and few people read about it in time. */
@Composable
private fun SpareTag(a: MainActivity) = AlertDialog(
    onDismissRequest = {}, // The tag is still close by, so don't lose this to a stray touch.
    title = { Text(if (a.hasNfc) "Add a spare tag?" else "Make a spare code?") },
    text = { Text("${if (a.hasNfc) "Any tag you add" else "Any code you add"} unlocks your phone, so a spare helps if you lose one. Keep it somewhere safe.\n\nLost them all? $WAY_OUT") },
    confirmButton = { TextButton(onClick = { a.askSpare = false; if (a.hasNfc) a.startPairing() else a.makeCode() }) { Text(if (a.hasNfc) "Add a spare" else "Make a spare") } },
    dismissButton = { TextButton(onClick = { a.askSpare = false }) { Text("Not now") } },
)

/** Shown once, the first time the app is opened. Starts with the worry most people have: losing the apps they need. */
@Composable
private fun Welcome(onDone: () -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally,
) {
    Dial(true, size = 84.dp)
    Spacer(Modifier.height(16.dp))
    Text("Welcome to ${BuildConfig.APP_NAME}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(NAME_IS, color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    listOf(KEEP to KEEP_WHY, AWAY to AWAY_WHY).forEach { (title, why) ->
        Spacer(Modifier.height(24.dp))
        Text(title, Modifier.semantics { heading() }, color = Accent, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(why, color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(Modifier.height(32.dp))
    Button(onClick = onDone) { Text("Get started") }
}
