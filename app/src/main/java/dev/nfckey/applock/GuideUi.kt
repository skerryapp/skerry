package dev.nfckey.applock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val APP = BuildConfig.APP_NAME

const val BLOCKING = "This lets $APP notice when you open a blocked app, and cover it. Find $APP in the list, maybe under \"Installed apps\", and switch it on. If your phone says \"Restricted setting\", come back and open " +
    "the app info: tap the three dots, choose \"Allow restricted settings\", then try again."
const val FIRM = "Once you're locked, you're locked"
const val EARLY = "There are only two ways to unlock early: your tag or QR code, or one of your $EMERGENCY_PER_MONTH emergency unlocks each month."
const val WHAT_TAG = "A real object that locks and unlocks your phone: an NFC tag, which is a small sticker, card or key fob with a chip inside. It doesn't come with the app, and is sold online for little money. Keep it somewhere you have to walk to."
const val COMPARE = "The Activity tab compares your screen time with your locked time. That way you can see if you're reaching your goals, or if your $APP settings need adjusting."
const val UNINSTALL = "Android needs your OK once, so that $APP can't be uninstalled during a lock. Your phone's Settings stay closed then too. While you're unlocked, you can switch this off or uninstall $APP at any time."

/** Starts with the tag, because people may not expect to need something that isn't on their phone. */
private val HOW = listOf(
    "Get an NFC tag" to "This is a real object, not something on your phone: a small sticker, card or key fob with a chip inside. It doesn't come with the app, and is sold online for little money.",
    "Put it out of reach" to "Somewhere you have to walk to, such as a closet or the front door. On metal, like a fridge, use a tag made for metal.",
    "Pick the apps to allow" to "Everything else is blocked during a lock.",
    "Tap to lock" to "Hold the back of your phone against the tag, and the other apps won't open.",
    "Tap again to unlock" to "Walk back to the tag when you need them.",
)

/** A screen of the guided setup, in this order. One that is [done] already is passed over. */
private enum class Step(
    val title: String, val why: String, val action: String, val done: (MainActivity, State) -> Boolean, val go: MainActivity.() -> Unit,
    val more: Pair<String, MainActivity.() -> Unit>? = null, val onSkip: () -> Unit = {},
) {
    TAG("Add your first tag", "$WHAT_TAG\n\nNothing ever locks your phone until you add one, so if you don't have one yet, skip this and set up the rest. You can also print a QR code and use that as your tag.", "Add your first tag", { _, s -> s.keys.isNotEmpty() }, MainActivity::startPairing, "Print a QR code" to MainActivity::makeCode),
    MODE("Pick your first mode", "A mode, such as Work or Sleep, says which apps are allowed during a lock, and when it locks by itself. You can have as many as you like.", "Pick a mode", { _, s -> !s.noMode }, { screen = Screen.SUGGEST }),
    APPS("Choose which apps to allow", "Tick the apps that still open during a lock. Your mode has none yet.", "Choose apps", { _, s -> s.noMode || s.modes.any { it.filled } }, { editMode(Repo.state.value.current.id) }),
    BLOCKER("Turn on app blocking", BLOCKING, "Open settings", { _, _ -> Repo.blockerOn() }, MainActivity::openAccessibility, "App info" to MainActivity::openAppInfo),
    ADMIN(FIRM, "$UNINSTALL\n\n$EARLY", "Turn on", { _, _ -> Repo.adminOn() }, MainActivity::openAdmin),
    // It's on already, so this one is about having answered it.
    HOME(ISLAND, "During a lock, your home screen becomes a peaceful island: just the time and the apps you allow.\n\nYou can switch it on or off in More Settings.", "", { _, _ -> Repo.islandAsked }, {}),
    CAR(
        "Do you drive?", "Your phone can lock by itself in the car, and open only maps and audio. Pick your car here. With Android Auto it works without this.", "Pick your car",
        { _, s -> s.drivingCars.isNotEmpty() }, { screen = Screen.DRIVING_CARS }, onSkip = { Repo.carAsked = true },
    ),
    QUIET(
        "Hide notifications", "Hides notifications from blocked apps during a lock, counts them, and brings them back afterwards. $APP doesn't keep what they say. Find $APP in the list and switch it on.", "Open settings",
        { _, _ -> Repo.quietOn() }, MainActivity::openNotifications,
    ),
    USAGE("See if $APP is helping", "$COMPARE\n\n$APP also saves which apps you use, how long and at what hour. All of this is private and stays on your phone. Find $APP in the list and switch it on.", "Open settings", { a, _ -> Usage.allowed(a) }, MainActivity::openUsageAccess),
    BACKUP("Turn on the backup blocker", "Android can switch off app blocking by itself, though it rarely does. The backup then keeps blocking until the lock ends, and warns you.", "Set it up", { a, _ -> Backup.ready(a) }, { screen = Screen.BACKUP }),
    TILE("Add the Quick Settings button", "Lock your phone from the panel you swipe down.", "Add it", { _, _ -> Repo.tileAdded }, MainActivity::addTile),
}

/** The guided setup. It takes the place of the Lock tab until it's finished or left, so every page that leads back there leads back here. */
@Composable
fun Guide(a: MainActivity, state: State) {
    var how by remember { mutableStateOf(!Repo.guideRead) }
    var skipped by remember { mutableStateOf(Repo.guideSkipped) }
    // Read again on return to the app, when something may have been switched on.
    val step = remember(a.refresh, state, skipped) { Step.entries.find { it.name !in skipped && !it.done(a, state) } }
    fun pass(step: Step) { a.message = null; skipped = skipped + step.name; Repo.guideSkipped = skipped }
    fun leave() { a.message = null; Repo.guide(false); a.refresh() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), Arrangement.spacedBy(16.dp)) {
        when {
            how -> {
                Title("How it works")
                HOW.forEachIndexed { i, (what, more) ->
                    Row {
                        Text("${i + 1}", Modifier.width(32.dp).alignByBaseline(), color = Accent, style = MaterialTheme.typography.headlineSmall)
                        Column(Modifier.weight(1f).alignByBaseline()) {
                            Text(what, fontWeight = FontWeight.SemiBold)
                            more?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(18.dp), Arrangement.spacedBy(8.dp)) {
                    Text(FIRM, fontWeight = FontWeight.SemiBold)
                    Text(EARLY, color = Muted)
                }
                // With nothing left to do, there is no next page.
                Button(onClick = { Repo.guideRead = true; if (step == null) leave() else how = false }) { Text(if (step == null) "Done" else "Next") }
            }
            step == null -> {
                val ready = Repo.blockerOn() && state.keys.isNotEmpty() && state.modes.any { it.filled }
                Title(if (ready) "You're all set" else "That's it for now")
                Text(if (ready && state.onlyDevices) "Your phone locks while your device is connected. To lock by hand too, add another mode." else if (ready) "${state.waysTo("lock your phone")} The icon is on the next screen." else "The next screen shows what's still missing before your phone can lock.", color = Muted)
                Text("You can go through these steps again from More Settings.", color = Muted)
                Button(onClick = ::leave) { Text("Done") }
            }
            else -> {
                LinearProgressIndicator({ step.ordinal.toFloat() / Step.entries.size }, Modifier.fillMaxWidth(), color = Accent, trackColor = Panel, drawStopIndicator = {})
                Title(step.title)
                Text(step.why, color = Muted)
                a.message?.let { Text(it, color = Accent) }
                if (step == Step.HOME) {
                    fun set(on: Boolean) { Repo.edit { it.copy(islandHome = on) }; Repo.islandAsked = true; pass(step) }
                    IslandPreview()
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { set(true) }) { Text(if (state.islandHome) "Keep it on" else "Turn it on") }
                        TextButton(onClick = { set(false) }) { Text(if (state.islandHome) "Turn it off" else "Leave it off") }
                    }
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { a.message = null; step.go(a) }) { Text(step.action) }
                    step.more?.let { (label, go) -> OutlinedButton(onClick = { go(a) }) { Text(label) } }
                    TextButton(onClick = { step.onSkip(); pass(step) }) { Text("Skip") }
                }
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = ::leave) { Text("Leave the setup for later") }
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)

/** At the bottom of any other page opened from the guided setup. */
@Composable
fun BackToGuide(a: MainActivity) = Box(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 20.dp, vertical = 8.dp), Alignment.CenterEnd) {
    Button(onClick = { a.message = null; a.screen = Screen.HOME }) { Text("Continue setup") }
}
