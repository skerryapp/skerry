package dev.nfckey.applock

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val APP = BuildConfig.APP_NAME

/** Only apps from outside a big store are held back like this. */
private const val RESTRICTED = " If your phone says \"Restricted setting\", come back and open the app info: tap the three dots, choose \"Allow restricted settings\", then try again. Android holds this back for apps from outside a big store, so allow it only for apps you trust."
val BLOCKING = "This lets $APP notice when you open a blocked app, and cover it. Find $APP in the list, maybe under \"Installed apps\", and switch it on." + if (BuildConfig.PLAY) "" else RESTRICTED
const val FIRM = "Once you're locked, you're locked"
/** Losing the tag is what people fear most, so every page, the website and F-Droid say this the same way. */
const val WAY_OUT = "You have $EMERGENCY_PER_MONTH emergency unlocks each month, in $APP's Help tab. After that, you can still get out with a $WAIT_HOURS-hour wait. You're never locked out for good."
const val NO_KEY = "Can't get to your tag or code?"
const val LOST = "$NO_KEY $WAY_OUT"
const val AGAIN = "Your phone unlocks for $DEFAULT_UNLOCK minutes, then locks again by itself. You can also choose 30 minutes, or end the lock."
const val COMPARE = "The Activity tab compares your screen time with your locked time. That way you can see if you're reaching your goals, or if your $APP settings need adjusting."
const val UNINSTALL = "Android needs your OK once, so that $APP can't be uninstalled during a lock. Your phone's Settings stay closed then too, except for Wi-Fi. While you're unlocked, you can switch this off or uninstall $APP at any time."

/** In the version for Google Play: the choice to keep $APP from being uninstalled or switched off during a lock. */
const val PROTECTION = "Uninstall protection"
const val PROTECT = "We recommend turning this on. $APP then can't be uninstalled during a lock, and your phone's Settings stay closed, except for Wi-Fi. Without it, you could uninstall $APP or switch it off in the middle of a lock.\n\n" +
    "It's your choice. While your phone is unlocked, you can turn it on or off in More Settings at any time."

const val OFF_SWITCH = "Pick your off switch"

// The website and F-Droid say these the same way, so change them together.
const val NAME_IS = "A skerry is a small, rocky island, set apart by the sea, where seals rest and seabirds nest. $APP turns your phone into one: quiet, with only what you need, and a little distance from the noise."
const val CALLS = "Phone calls and your phone's alarm clock always work."
const val OTHER_CALLS = "Texts, WhatsApp calls and other alarm apps need to be in Always On."
const val CALM = "It can feel strange to lock your phone at first. But phone calls and your phone's alarm clock always work, and so do the apps you choose. Most of the rest can wait."
const val KEEP = "Lock away the scrolling. Keep what you need."
const val KEEP_WHY = "$CALLS So do the apps you mark as Always On, like your child's school, your bank or your messages."
const val AWAY = "The off switch is in another room."
const val AWAY_WHY = "Do Not Disturb, focus modes and most app blockers can be switched off in seconds, right on your phone. With $APP, you have to get up and walk to your NFC tag or printed QR code."
const val CODE_IS = "Free, all you need is a printer. It's a square pattern that your phone's camera reads. No printer? Try a library, a copy shop or a friend."
const val TAG_IS = "A small sticker that costs very little. Buy it from any shop you like. We don't sell them, and most NFC tags work."
const val TAG_WORKS = "A chip inside, called NFC, lets your phone sense it when you hold them together. It needs no battery."
const val TAG_SEARCH = "• \"NTAG213 sticker\" for a wall, a desk or a drawer\n" +
    "• \"NTAG215 key fob\" for a hook or a bag\n" +
    "• \"on-metal NFC tag\" for a fridge or anything metal"

/** The whole idea in three pictures, for people who have never seen anything like it. */
private val HOW = listOf(
    Triple(R.drawable.teach_place, "Put your tag or code out of reach", "Stick it on the fridge, or anywhere else you have to walk to. Your phone stays with you."),
    Triple(R.drawable.teach_lock, "Tap the tag or scan the code", "Your phone locks, and only the apps you chose still open."),
    Triple(R.drawable.teach_unlock, "Walk back to unlock", "Go back to your tag or code, and tap or scan again. $AGAIN"),
)

/** A screen of the guided setup, in this order. One that is [done] already is passed over. */
private enum class Step(
    val title: String, val why: String, val action: String, val done: (MainActivity, State) -> Boolean, val go: MainActivity.() -> Unit,
    val more: Pair<String, MainActivity.() -> Unit>? = null, val onSkip: () -> Unit = {},
) {
    ALWAYS("Which apps must always work?", "$CALM\n\nSo first, pick the apps you always need, like your child's school, your bank or your messages. These Always On apps open during every lock. $OTHER_CALLS\n\nFor each mode you set up, such as Work or Sleep, you can allow more apps.", "Choose apps", { _, s -> s.alwaysOn.isNotEmpty() }, { screen = Screen.ALWAYS_ON }),
    TAG(OFF_SWITCH, "It locks your phone, and it's the way to unlock it again. Both kinds work the same. Nothing locks until you've added one.", "", { _, s -> s.keys.isNotEmpty() }, {}),
    MODE("Pick your first mode", "A mode, such as Work or Sleep, says which apps are allowed during a lock. It can also lock your phone by itself, if you set it up that way. You can have as many as you like.", "Pick a mode", { _, s -> !s.noMode }, { screen = Screen.SUGGEST }),
    APPS("Choose which apps to allow", "Tick the apps that still open during a lock. Your mode has none yet.", "Choose apps", { _, s -> s.noMode || s.modes.any { it.filled } }, { editMode(Repo.state.value.current.id) }),
    BLOCKER("Turn on app blocking", BLOCKING, "Open settings", { _, _ -> Repo.blockerOn() }, MainActivity::openAccessibility, ("App info" to MainActivity::openAppInfo).takeIf { !BuildConfig.PLAY }),
    ADMIN(
        if (BuildConfig.PLAY) PROTECTION else FIRM, if (BuildConfig.PLAY) PROTECT else "$UNINSTALL\n\n$LOST", "Turn on",
        { _, _ -> Repo.protectionSettled() }, MainActivity::openAdmin, onSkip = { Repo.protectionAsked = true },
    ),
    // It's on already, so this one is about having answered it.
    HOME(ISLAND, "During a lock, your home screen becomes a peaceful island: just the time and the apps you allow.\n\nYou can switch it on or off in More Settings.", "", { _, _ -> Repo.islandAsked }, {}),
    CAR(
        "Do you drive?", "Your phone can lock by itself in the car, and open only maps and audio. It's off unless you turn it on.\n\nPick your car on the next page. With Android Auto it works without that.", "Turn on Driving",
        // Android Auto needs no car picked, so having seen that page is enough.
        { _, s -> s.drivingOn(SteadyClock.now()) && (Repo.carAsked || s.drivingCars.isNotEmpty()) },
        { Repo.edit { it.copy(drivingOffUntil = 0) }; Repo.carAsked = false; screen = Screen.DRIVING_CARS },
        onSkip = { Repo.carAsked = true; Repo.edit { it.copy(drivingOffUntil = FOREVER) } },
    ),
    AUDIO(
        "Do you use speakers or headphones?", "Your phone can lock by itself while they're connected, and open only music, podcasts and the like. That way you can listen without scrolling. It's off unless you pick a device.", "Pick a device",
        { _, s -> s.devices(s.listening).isNotEmpty() }, { screen = Screen.LISTENING },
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
            // After the first question, as people want to know what they keep before how it works.
            how && step != Step.ALWAYS -> {
                Title("How it works")
                HOW.forEach { (picture, what, more) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Teach(picture, Modifier.width(136.dp))
                        Column {
                            Text(what, fontWeight = FontWeight.SemiBold)
                            Text(more, color = Muted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(18.dp), Arrangement.spacedBy(8.dp)) {
                    Text(NO_KEY, fontWeight = FontWeight.SemiBold)
                    Text(WAY_OUT, color = Muted, style = MaterialTheme.typography.bodyMedium)
                }
                // With nothing left to do, there is no next page.
                Button(onClick = { Repo.guideRead = true; if (step == null) leave() else how = false }) { Text(if (step == null) "Done" else "Next") }
            }
            step == null -> {
                val ready = Repo.blockerOn() && state.keys.isNotEmpty() && state.modes.any { it.filled }
                Title(if (ready) "You're all set" else "That's it for now")
                Text(if (ready && state.onlyDevices) "Your phone locks while your device is connected. To lock by hand too, add another mode." else if (ready) "${state.waysTo("lock your phone")} The icon is on the next screen." else "The next screen shows what's still missing before your phone can lock.", color = Muted)
                if (ready && !state.onlyDevices) Text(firstLock(state.keys), color = Muted)
                Text("You can go through these steps again from More Settings.", color = Muted)
                Button(onClick = ::leave) { Text("Done") }
            }
            else -> {
                LinearProgressIndicator({ step.ordinal.toFloat() / Step.entries.size }, Modifier.fillMaxWidth(), color = Accent, trackColor = Panel, drawStopIndicator = {})
                val noTags = step == Step.TAG && !a.hasNfc
                Title(if (noTags) "Print your off switch" else step.title)
                Text(if (noTags) "$NO_NFC Print one to lock your phone, and to unlock it again. Nothing locks before that." else step.why, color = Muted)
                a.message?.let { Text(it, color = Accent) }
                if (step == Step.HOME) {
                    fun set(on: Boolean) { Repo.edit { it.copy(islandHome = on) }; Repo.islandAsked = true; pass(step) }
                    IslandPreview()
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { set(true) }) { Text(if (state.islandHome) "Keep it on" else "Turn it on") }
                        TextButton(onClick = { set(false) }) { Text(if (state.islandHome) "Turn it off" else "Leave it off") }
                    }
                } else if (step == Step.TAG) {
                    UnfinishedCode(a)
                    OffSwitches(a)
                    TextButton(onClick = { pass(step) }) { Text("Skip for now") }
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { a.message = null; step.go(a) }) { Text(step.action) }
                    step.more?.let { (label, go) -> OutlinedButton(onClick = { go(a) }) { Text(label) } }
                    TextButton(onClick = { step.onSkip(); pass(step) }) { Text(if (step == Step.ADMIN && BuildConfig.PLAY) "No thanks" else if (step == Step.ALWAYS) "None for now" else "Skip") }
                }
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = ::leave) { Text("Leave the setup for later") }
            }
        }
    }
}

/** Locking with the icon works anywhere, so the first lock could otherwise start far from the way out of it. */
fun firstLock(keys: List<Key>): String {
    val key = if (keys.all { it.printed }) "printed code" else if (keys.none { it.printed }) "tag" else "tag or printed code"
    return "The icon locks your phone wherever you are, but to unlock it you need your $key. Keep it close by for your first try." +
        if (keys.any { it.printed }) " To scan your code: ${SCAN_HOW.replaceFirstChar(Char::lowercase)}" else ""
}

const val NO_NFC = "This phone has no NFC, so it can't read tags. A printed QR code works just as well."

/** The two ways to lock and unlock, side by side in weight: neither is second best. */
@Composable
fun OffSwitches(a: MainActivity) {
    OffSwitch("Print a QR code", CODE_IS, R.drawable.teach_code) { Button(onClick = a::makeCode) { Text("Print a QR code") } }
    if (a.hasNfc) OffSwitch("Use an NFC tag", TAG_IS, R.drawable.teach_tag) {
        Button(onClick = a::startPairing) { Text("I have a tag") }
        TextButton(onClick = a::findTag, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(NO_TAG) }
    }
}

@Composable
private fun OffSwitch(title: String, body: String, picture: Int, buttons: @Composable FlowRowScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(18.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Teach(picture, Modifier.width(112.dp))
            Column {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(body, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), content = buttons)
    }

/** The words next to it say the same. */
@Composable
fun Teach(picture: Int, modifier: Modifier) = Image(painterResource(picture), null, modifier.aspectRatio(4f / 3f).clip(RoundedCornerShape(14.dp)).border(1.dp, Raised, RoundedCornerShape(14.dp)))

const val NO_TAG = "Don't have one yet?"

@Composable
fun FindTag(a: MainActivity) = Page("Getting a tag", null) {
    Teach(R.drawable.teach_tag, Modifier.fillMaxWidth())
    Text("NFC tags come as stickers, key fobs and cards. $TAG_WORKS")
    Text("They cost very little. Buy one from any shop you like. We don't sell them, and most NFC tags work.")
    Heading("What to search for")
    Text(TAG_SEARCH)
    Card("Don't want to wait?", "Print a QR code instead. It's free, all you need is a printer, and it works the same.", "Print a QR code", a::makeCode)
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)

/** At the bottom of any other page opened from the guided setup. */
@Composable
fun BackToGuide(a: MainActivity) = Box(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 20.dp, vertical = 8.dp), Alignment.CenterEnd) {
    Button(onClick = { a.message = null; a.screen = Screen.HOME }) { Text("Continue setup") }
}
