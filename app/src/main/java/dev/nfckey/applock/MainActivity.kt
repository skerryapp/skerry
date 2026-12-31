package dev.nfckey.applock

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.TileService
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.util.UUID
import kotlin.random.Random
import kotlin.concurrent.thread

enum class Screen { HOME, ACTIVITY, HELP, MODES, APPS, KEYS, PAIR, EDIT_SCHEDULE, LISTENING, BACKUP, PERMISSIONS, LICENSES, PRIVACY, ALWAYS_ON, NAME, SETTINGS, MOVE, DRIVING, DRIVING_CARS, GUIDE, QUESTIONS, CONTACT, ABOUT, EMERGENCY, LABS, PAUSE_APPS, LIMITS, SWITCH_ON, REPORT, QR, SCAN, }

/** The pages that stay open while locked: they only tell you something, or show only what can be changed then. */
val READING = setOf(Screen.ACTIVITY, Screen.SETTINGS, Screen.HELP, Screen.GUIDE, Screen.QUESTIONS, Screen.PERMISSIONS, Screen.CONTACT, Screen.ABOUT, Screen.LICENSES, Screen.PRIVACY, Screen.EMERGENCY, Screen.REPORT)

class MainActivity : NfcActivity() {
    var screen by mutableStateOf(Screen.HOME)
    var welcome by mutableStateOf(!Repo.welcomed)
    /** Read twice, and waiting for a name. */
    var newKey by mutableStateOf<Key?>(null)
    /** Read twice, and empty, so it could open this app right away: asks whether to write that on it. */
    var emptyKey by mutableStateOf<Key?>(null)
        private set
    /** You said yes, so it's waiting for the tag. */
    var writing by mutableStateOf(false)
        private set
    /** It's on the tag. */
    var written by mutableStateOf<ScannedTag?>(null)
        private set
    /** What is typed on the page that names a mode of your own. Kept for going back to it. */
    var ownName by mutableStateOf("")
    var askSpare by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var firstScan by mutableStateOf<ScannedTag?>(null)
        private set
    /** Bumped on return to the app so permission checks are read again. */
    var refresh by mutableIntStateOf(0)
        private set
    fun refresh() { refresh++ }
    /** Set right after a key unlocks the phone, to offer a timed unlock. */
    var justUnlocked by mutableStateOf(false)
    /** Asks which mode to lock with: see [Tap.PICK_MODE]. */
    var pickMode by mutableStateOf(false)
    /** Asks what to do with a new mode before it is finished or left. */
    var askSave by mutableStateOf(false)
    /** Asks what to do with times that can't work, on leaving their page. */
    var askTimes by mutableStateOf(false)
    var editingMode by mutableStateOf(FIRST_MODE)
    var editing by mutableStateOf<Schedule?>(null)
    /** Where the schedule editor was opened from, and so where it goes back to. */
    var editingFrom = Screen.MODES
    /** The schedule being edited comes with a mode that was just added. */
    var settingUp = false
        private set
    /** Off for a new mode that is only for locking by hand. */
    var byItself by mutableStateOf(true)
    private val askBluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refresh++
        if (granted) Cars.refresh(this) else message = "${BuildConfig.APP_NAME} needs the Nearby devices permission to notice your Bluetooth devices."
    }
    var cameraDenied by mutableStateOf(false)
        private set
    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> cameraDenied = !granted; refresh++ }
    /** The page that opened the camera: [Screen.QR] to add the code just printed, or the Lock tab to use one. */
    var scanFrom = Screen.HOME
        private set
    /** Set by the camera while it's on. */
    var closeCamera: (() -> Unit)? = null
    private val askWhereToSaveCode = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { to ->
        val code = codeOnPage()
        if (to != null && code != null && !Repo.state.value.locked) message = if (QrCode.save(this, code, to)) "Your code is saved. Delete that picture once you've printed it." else "That didn't work. Try another place."
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    private val pairTaps = Debounce(700)
    /** A setup file waiting for a yes. */
    var setup by mutableStateOf<String?>(null)
    private val askWhereToSave = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { to ->
        if (to != null) message = if (SetupFile.save(this, to)) "Your setup file is ready." else "That didn't work. Try another place."
    }
    private val askWhatToLoad = registerForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
        if (from == null) return@registerForActivityResult
        setup = SetupFile.read(this, from)
        message = if (setup == null) "That isn't a ${BuildConfig.APP_NAME} setup file." else null
    }

    private val askWhereToList = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { to ->
        if (to == null) return@registerForActivityResult
        message = "Saving…"
        thread {
            val saved = AppListFile.save(applicationContext, to)
            runOnUiThread { message = if (saved) "Your app list is ready." else "That didn't work. Try another place." }
        }
    }

    private val askWhereToReport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { to ->
        if (to != null) message = if (Report.save(this, to, reportNames)) "Saved. You can attach it to an email to $CONTACT.".also { Repo.reportOut = true } else "That didn't work. Try another place."
    }
    /** Whether the report names your apps. */
    var reportNames by mutableStateOf(false)
    fun saveReport() = askWhereToReport.launch(Report.FILE)
    fun saveAppList() = askWhereToList.launch(AppListFile.NAME)
    fun saveSetup() = askWhereToSave.launch(SetupFile.NAME)
    fun loadSetup() = askWhatToLoad.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
    fun openSecurity() = startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("screen", screen.name)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A change of colors, also by itself when Sleep begins or ends, restarts this screen: come back to the same page.
        savedInstanceState?.getString("screen")?.let { saved -> READING.find { it.name == saved } }?.let { screen = it }
        setContent { LockTheme { LockUi(this) } }
        lifecycleScope.launch { closePrintOnLock() }
        if (savedInstanceState == null && !askedForMore(intent) && !openedByTile(intent) && !openedByInvite(intent) && !askedToPick(intent)) readFrom(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!askedForMore(intent) && !openedByTile(intent) && !openedByInvite(intent) && !askedToPick(intent)) readFrom(intent)
    }

    override fun onResume() {
        super.onResume()
        printing = false
        sending = false
        Repo.tick()
        // You may have just allowed it in Settings, or saved it in Samsung's app.
        Repo.lookForRoutines()
        Night.set(this, Repo.state.value)
        Dark.set(this, Repo.state.value)
        // Android always lets an app that you have open start the backup.
        Backup.checkSoon(this)
        refresh++
    }

    override fun onStop() {
        super.onStop()
        // The camera is only on while you're looking at it.
        closeCamera?.invoke()
        if (screen == Screen.SCAN) screen = scanFrom
        // Coming back later is no longer about locking or unlocking.
        pickMode = false
        justUnlocked = false
    }

    /** The app with a [Limit] that a scanned code gives more time. */
    private var moreFor: String? = null

    private fun askedForMore(intent: Intent): Boolean {
        if (intent.hasExtra(SCAN_NOW)) {
            setIntent(Intent(Intent.ACTION_MAIN))
            if (Repo.state.value.locked && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) { screen = Screen.HOME; scan() }
            return true
        }
        val app = intent.getStringExtra(MORE) ?: return false
        setIntent(Intent(Intent.ACTION_MAIN))
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return true
        screen = Screen.HOME
        scan()
        moreFor = app
        return true
    }

    private fun askedToPick(intent: Intent): Boolean {
        if (!intent.hasExtra(PICK)) return false
        setIntent(Intent(Intent.ACTION_MAIN))
        // Something may have locked the phone since.
        if (Repo.state.value.locked) return true
        homeToLock()
        report(Repo.lockNow())
        return true
    }

    companion object {
        private const val PICK = "pick"
        private const val SCAN_NOW = "scan"
        /** Opens the camera during a lock, for the printed code. */
        fun scanNow(from: android.content.Context): Intent = open(from, false).putExtra(SCAN_NOW, true)
        private const val MORE = "more"
        /** Opens the camera, to give [app] more time with a printed code. */
        fun scanFor(from: android.content.Context, app: String): Intent = open(from, false).putExtra(MORE, app)
        fun open(from: android.content.Context, pick: Boolean): Intent =
            Intent(from, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (pick) putExtra(PICK, true) }
    }

    fun startPairing() {
        newKey = null
        firstScan = null
        message = null
        stopWriting()
        emptyKey = null
        screen = Screen.PAIR
    }

    fun writeTag() {
        message = null
        writing = true
        writeOnLast()
    }

    fun stopWriting() {
        writing = false
        written = null
    }

    /** Only on that page. A lock that starts meanwhile leads away from it, and then the tag has to unlock again. */
    public override val writeOn get() = emptyKey?.id?.takeIf { writing && screen == Screen.PAIR && !Repo.state.value.locked }

    public override fun onWritten(tag: ScannedTag?) {
        if (written != null) return
        buzz(tag != null)
        if (tag == null) { message = "That didn't work. Take the same tag away, then hold it there again."; return }
        markSeen(tag)
        message = null
        written = tag
    }

    /** On to its name, or in the setup, where that was asked before, all done. */
    fun keepTag(key: Key) {
        val details = written?.details ?: key.details
        stopWriting()
        message = null
        emptyKey = null
        place.takeIf { Repo.guide }.let { if (it == null) newKey = key.copy(details = details) else addKey(key.copy(name = it, details = details)) }
    }

    override fun onTag(tag: ScannedTag) {
        if (screen == Screen.PAIR) return pair(tag)
        val result = toggle(tag) ?: return
        homeToLock()
        report(result)
    }

    fun report(result: Tap) {
        justUnlocked = result == Tap.UNLOCKED
        if (result == Tap.LOCKED) buzz(true)
        pickMode = result == Tap.PICK_MODE
        message = when (result) {
            Tap.LOCKED, Tap.UNLOCKED, Tap.PICK_MODE -> null
            Tap.UNKNOWN_KEY -> "That tag isn't one of yours."
            Tap.NO_KEY -> "Add a tag or a printed code first. Your phone never locks without one."
            Tap.NO_APPS -> Repo.state.value.let {
                if (it.noMode) "Pick a mode first. It says which apps are allowed." else if (it.onlyDevices) "To lock by hand, add another mode first." else "Choose which apps to allow first."
            }
            Tap.BLOCKER_OFF -> "Turn on app blocking first."
        }
    }

    fun allowCamera() = askCamera.launch(Manifest.permission.CAMERA)
    /** Android's print screen is open, with the code on it. */
    private var printing = false
    /** Android's share screen is open, with the code on it. */
    private var sending = false

    fun printCode(text: String) {
        message = null
        printing = true
        QrCode.print(this, text)
    }

    /** A lock that starts meanwhile closes the print screen, which goes away with the page it came from, and the share screen. */
    private suspend fun closePrintOnLock(): Nothing = Repo.state.collect {
        if (it.locked && printing) {
            printing = false
            screen = Screen.HOME
            recreate()
        }
        if (it.locked && sending) {
            sending = false
            screen = Screen.HOME
            QrCode.forget(this)
            // Coming back to the front closes whatever was on top. Not from an app you went on to: that one is blocked or allowed like any other.
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }

    /** For a computer screen instead of paper. */
    fun sendCode(text: String) {
        message = null
        sending = true
        runCatching { startActivity(Intent.createChooser(QrCode.share(this, text), "Send it to your computer")) }.onFailure { message = "That didn't work. Try \"Save as a picture\" instead." }
    }

    fun saveCode() = askWhereToSaveCode.launch(QrCode.FILE)

    /** Where the code's page goes back to. */
    var codeFrom = Screen.KEYS
        private set

    /** The [Key] whose code is on the page, or null for the one that isn't finished yet. */
    var codeId by mutableStateOf<String?>(null)
        private set

    fun codeOnPage() = codeId.let { if (it == null) Repo.newCode else Repo.codes[it] }

    fun makeCode() {
        message = null
        codeId = null
        codeFrom = if (screen == Screen.HOME || Repo.guide) Screen.HOME else Screen.KEYS
        screen = Screen.QR
    }

    /** Never during a lock: whoever sees the code can unlock the phone with it. */
    fun openCode(id: String? = null) {
        if (Repo.state.value.locked) return
        message = null
        codeId = id
        codeFrom = Screen.KEYS
        screen = Screen.QR
    }

    /** Where the tag that's about to be added will be kept, if that was asked before. */
    var place: String? = null

    /** The code of the setup. One that was made before but never scanned is used, as it may be on paper already. */
    fun newCode(place: String) {
        codeId = null
        Repo.codeName = place
        if (Repo.newCode == null) Repo.newCode = QrCode.make()
        refresh++
    }

    fun finishLater() {
        message = "${Repo.codeName} is saved. It works once you've scanned it."
        screen = Screen.KEYS
    }

    fun codeKey(text: String) = Key(QrCode.keyId(text), Repo.codeName, QrCode.DETAILS)

    /** The camera looks for the code that was just made, and not for one to unlock with. */
    var scanNew = false
        private set

    fun scan() = scan(screen == Screen.QR)
    fun scan(new: Boolean) {
        scanNew = new
        moreFor = null
        scanFrom = if (screen == Screen.QR) Screen.QR else Screen.HOME
        message = null
        cameraDenied = false
        screen = Screen.SCAN
    }

    /** What the camera read. A code from elsewhere changes nothing, and the camera keeps looking. */
    fun onCode(text: String) {
        if (screen != Screen.SCAN) return
        val id = QrCode.keyId(text)
        if (scanNew) {
            if (text != Repo.newCode) { message = "That isn't the code you just made."; return }
            if (Repo.state.value.locked) return
            buzz(true)
            message = null
            addKey(codeKey(text))
        } else if (text == Repo.newCode) message = "That code isn't finished yet, so it doesn't lock or unlock anything."
        else if (Repo.state.value.keys.none { it.id == id }) message = "That code isn't one of yours."
        else if (moreFor != null) moreFor?.let { app ->
            screen = Screen.HOME
            message = null
            buzz(Repo.moreTime(id, app))
            Repo.opening(app)?.let(::startActivity)
        } else { message = null; screen = Screen.HOME; onTag(ScannedTag(id, QrCode.DETAILS)) }
    }

    /** Asks for the tag twice, to prove it looks the same each time before trusting it to unlock. */
    private fun pair(tag: ScannedTag) {
        if (Repo.state.value.locked || newKey != null || emptyKey != null) return
        if (pairTaps.isRepeat("any", SystemClock.elapsedRealtime())) return
        markSeen(tag)
        val first = firstScan
        when {
            tag.keyId == null -> fail("This tag gives a new identity on every tap, so it can't lock your phone.")
            Repo.state.value.keys.any { it.id == tag.keyId } -> fail("This tag is already one of yours.")
            first == null -> { firstScan = tag; message = null; buzz(true) }
            first.keyId != tag.keyId -> fail("The two taps didn't match. Try again with one tag.")
            else -> {
                val key = Key(tag.keyId, nextName(Repo.state.value), tag.details)
                firstScan = null
                buzz(true)
                if (first.blank && tag.blank) emptyKey = key else keepTag(key)
            }
        }
    }

    fun addKey(key: Key) {
        newKey = null
        emptyKey = null
        if (key.printed) { Repo.keepCode(key.id); QrCode.forget(this) }
        else if (Repo.guide) Repo.newCode = null // It was a tag after all.
        place = null
        // In the setup one is enough to think of.
        askSpare = Repo.state.value.keys.isEmpty() && !Repo.guide
        Repo.setUp { s, now, zone -> s.addKey(key, now, zone) }
        screen = if (Repo.guide) Screen.HOME else Screen.KEYS
        message = if (Repo.state.value.locked || Repo.guide) null else if (key.printed) "${key.name} added. It locks and unlocks your phone." else "${key.name} added."
    }

    private fun nextName(s: State) = generateSequence(1) { it + 1 }.map { "Tag $it" }.first { n -> s.keys.none { it.name == n } }

    private fun fail(text: String) {
        firstScan = null
        message = text
        buzz(false)
    }

    /** Times left unsaved to change others that were in the way. */
    private val unsaved = mutableListOf<Triple<Schedule, Screen, Boolean>>()

    fun suggestSchedule(s: Schedule) {
        unsaved.clear()
        askTimes = false
        invited = false
        editing = s
        settingUp = false
        editingFrom = Screen.APPS
        screen = Screen.EDIT_SCHEDULE
    }

    fun editSchedule(s: Schedule) {
        val from = if (screen == Screen.APPS || screen == Screen.DRIVING || screen == Screen.LISTENING || screen == Screen.HOME) screen else Screen.MODES
        suggestSchedule(s)
        editingFrom = from
    }

    /** The plan being looked at came from someone else's [Invite]. */
    var invited by mutableStateOf(false)
        private set

    /** Opening the app from the list of recent apps brings the same link again, so that doesn't count. */
    private fun openedByInvite(intent: Intent): Boolean {
        val code = Invite.from(intent) ?: return false
        setIntent(Intent(Intent.ACTION_MAIN))
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return true
        message = null
        if (Invite.read(code, SteadyClock.now(), Repo.zone()) == null) message = "That invite is over, or its link isn't complete."
        else Repo.invited(code)
        // Whatever is half done comes first. The invite waits on the Lock tab.
        if (screen == Screen.PAIR || screen == Screen.EDIT_SCHEDULE && unsavedTimes || Repo.state.value.modes.any { it.draft && it.id == editingMode && !Repo.state.value.noMode }) return true
        screen = Screen.HOME
        if (message == null) openInvite()
        return true
    }

    fun openInvite() {
        val state = Repo.state.value
        val mode = state.planMode() ?: return
        val s = Invite.read(Repo.invite, SteadyClock.now(), Repo.zone(), mode.id) ?: return
        if (state.locked || welcome) return
        suggestSchedule(s)
        editingFrom = Screen.HOME
        invited = true
    }

    /** Opens Android's own list of apps to send it with. */
    fun sendInvite() {
        if (!keepTimes()) { askTimes = true; return }
        val s = editing ?: return
        closeEditor()
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Invite.text(s, Repo.zone())), null))
    }

    /** Changes [other] first, then comes back to the one being edited. */
    fun editInstead(other: Schedule) {
        unsaved += Triple(editing ?: return, editingFrom, settingUp)
        settingUp = false
        editing = other
    }

    /** Going back never saves or drops anything without a word. A new time counts as a change, even if it's still as offered. */
    val unsavedTimes get() = editing?.let { it !in Repo.state.value.schedules } == true
    fun leaveTimes() {
        if (unsavedTimes) askTimes = true else closeEditor()
    }

    /** Times that can't work bring up the same question, which then says why. */
    fun saveTimes() {
        if (keepTimes()) closeEditor() else askTimes = true
    }

    /** False if they can't work. Old times left as they were are always fine. */
    fun keepTimes(): Boolean {
        val s = editing ?: return true
        val state = Repo.state.value
        if (s in state.schedules) return true
        if (state.problem(s) != null) return false
        Repo.setUp { it, now, zone -> it.changeTimes(s, now, zone) }
        return true
    }

    /** A tap on the tag or the Quick Settings button locks at once, also in the middle of changing times. */
    private fun homeToLock() {
        if (screen == Screen.EDIT_SCHEDULE && !settingUp && unsavedTimes) message = "You hadn't saved your last change, so it wasn't kept."
        screen = Screen.HOME
    }

    /** A button outside the app leaves the page too, but only once nothing is left to save. */
    private fun goHome() {
        if (screen == Screen.EDIT_SCHEDULE && !settingUp && unsavedTimes && !Repo.state.value.locked) askTimes = true else screen = Screen.HOME
    }

    fun closeEditor() {
        askTimes = false
        if (invited) Repo.invited(null)
        invited = false
        val (s, from, new) = unsaved.removeLastOrNull() ?: return Unit.also { screen = editingFrom }
        editing = s
        editingFrom = from
        settingUp = new
    }

    fun editMode(id: String) {
        editingMode = id
        screen = Screen.APPS
    }

    fun addMode(suggestion: Suggestion?, name: String = "") {
        val id = if (Repo.state.value.noMode) FIRST_MODE else UUID.randomUUID().toString()
        Repo.edit { it.addMode(suggestion, id, name) }
        editMode(id)
        // Its page asks when, so there is nothing to go through first.
        if (suggestion == Suggestion.SIMPLE) return Repo.edit { s -> s.editMode(id) { it.copy(draft = false) } }
        suggestSchedule(suggestion?.schedule(id) ?: Repo.state.value.anotherTime(id))
        settingUp = true
        byItself = true
    }

    /** Adds the mode for good. With nothing ticked, [askSave] comes first. */
    fun saveMode() {
        askSave = false
        Repo.setUp { it, now, zone -> it.saveMode(editingMode, now, zone) }
        screen = if (Repo.guide) Screen.HOME else Screen.MODES
    }

    fun dropMode() {
        askSave = false
        Repo.edit { it.dropDraft(editingMode) }
        screen = if (Repo.guide) Screen.HOME else Screen.MODES
    }

    /** Holding the Quick Settings button opens the app. */
    private fun openedByTile(intent: Intent): Boolean {
        if (intent.action != TileService.ACTION_QS_TILE_PREFERENCES) return false
        setIntent(Intent(Intent.ACTION_MAIN))
        message = null
        goHome()
        return true
    }

    fun addTile() {
        if (!LockTile.add(this) { refresh++ }) message = "Swipe down twice, tap the pencil, and drag ${BuildConfig.APP_NAME} into the panel."
    }

    fun openUsageAccess() = startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    fun allowBluetooth() = askBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)

    fun allowNotifications() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else Unit

    fun openOverlay() = startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))

    fun openAdmin() = startActivity(
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this, LockAdmin::class.java))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_description))
    )

    /** [ConsentPage] is open. */
    var consent by mutableStateOf(false)
        private set

    /** Every way to app blocking goes through here, so nobody gets there without having agreed. */
    fun openAccessibility() { if (Repo.agreed) { triedSwitch = false; screen = Screen.SWITCH_ON } else consent = true }
    /** Whether Android's settings were opened from [SwitchOn]. Whoever comes back to it may need more help. */
    var triedSwitch by mutableStateOf(false)
        private set
    fun showAccessibility() { triedSwitch = true; startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    fun agree() {
        Repo.agreed = true
        consent = false
        message = null
        if (Repo.enabled()) refresh++ else openAccessibility()
    }
    fun disagree() {
        consent = false
        BlockerService.turnOff()
        message = "App blocking is off, so nothing is blocked. You can turn it on whenever you like."
    }
    /** Samsung's own screen, with the routine filled in: see [Samsung]. */
    fun openRoutine(mode: String, effect: Samsung.Effect) {
        Repo.awaitRoutine(mode, effect)
        if (!Samsung.offer(this, effect)) message = "That didn't work on this phone."
    }
    fun openNotifications() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    /** Also during a lock: see [Cover.isSettings]. */
    fun openWifi() = startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
    fun openNfc() = startActivity(Intent(Settings.Panel.ACTION_NFC))
    fun openAppInfo() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    /** Opens the phone's email app; without one, copies the address instead. Nothing is sent from here. */
    fun email(address: String) {
        val subject = Uri.encode("About ${BuildConfig.APP_NAME}")
        val body = Uri.encode("\n\n${BuildConfig.APP_NAME} ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")
        try { startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$address?subject=$subject&body=$body"))) }
        catch (_: ActivityNotFoundException) { copy(address) }
    }

    /** In the browser, or copied if there is none or it's blocked. */
    fun openCodePage(link: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } catch (_: ActivityNotFoundException) { copy(link) }
    }

    fun copy(text: String) =
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(BuildConfig.APP_NAME, text))
}
