package dev.nfckey.applock

import android.app.Application
import android.app.UiModeManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.speech.RecognizerIntent
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

class LockApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        Backup.schedule(this)
    }
}

/** The single source of truth, shared by the screens and the background services. */
object Repo {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val flow = MutableStateFlow(State())
    val state: StateFlow<State> = flow

    fun init(context: Context) {
        app = context.applicationContext
        prefs = app.getSharedPreferences("app", Context.MODE_PRIVATE)
        SteadyClock.init(app, prefs)
        Missed.init(prefs)
        Hidden.init(prefs)
        invite = prefs.getString("invite", null)
        guide = prefs.getBoolean("guide", false)
        askStart = prefs.getBoolean("askStart", false)
        // Only a fresh install gets the welcome screen, not an update.
        if (!prefs.contains("welcomed")) welcomed = prefs.contains("state")
        // Up to 0.24 nobody was asked. Whoever has blocking on in an older version keeps it.
        if (!prefs.contains("agreed")) agreed = welcomed && prefs.getInt("news", 0) < ASKS_SINCE && enabled()
        if (!prefs.contains("news")) prefs.edit { putInt("news", if (welcomed) 0 else BuildConfig.VERSION_CODE) }
        newsRead = prefs.getInt("news", 0) >= BuildConfig.VERSION_CODE
        flow.value = prefs.getString("state", null)?.let { saved ->
            // Whatever an update changed is saved at once: later on, more apps may be installed.
            State.fromJson(saved).openLists(::apps).also { s -> s.toJson().let { if (it != saved) prefs.edit(commit = true) { putString("state", it) } } }
        } ?: State(drivingOffUntil = FOREVER, alwaysOn = setOfNotNull(texting())) // Nothing locks by itself until it's turned on. Up to 0.26 driving was on from the start, and there it stays as it was.
        // Up to 0.27 the modes weren't written down, so this is where counting them starts.
        File(app.filesDir, Usage.MODES).let { file ->
            val line = modeLine(flow.value, SteadyClock.now())
            if (!file.exists() || file.readLines().lastOrNull()?.substringAfter(',') != line.substringAfter(',')) file.appendText("$line\n")
        }
        fillBuiltIn()
        tick()
        showLook()
        dropCodes()
        QrCode.forget(app)
        Gray.tidy(app)
        Gray.set(app, flow.value.grayNow)
        claimTags()
    }

    /** The app this phone texts with, which also gets login codes. On a new phone it's in Always On from the start. */
    fun texting(): String? = Telephony.Sms.getDefaultSmsPackage(app)

    /** Ticks what can navigate or play under Driving, and what can play under Headphones, once. */
    fun fillBuiltIn() {
        if (!flow.value.drivingFilled) find(AppKinds::forDriving).let { found ->
            update { s -> s.copy(drivingFilled = true, driving = s.driving.copy(allowed = s.driving.allowed + (found - s.alwaysOn))) }
        }
        if (!flow.value.listeningFilled) find(AppKinds::audio).let { found ->
            update { s -> s.copy(listeningFilled = true, listening = s.listening.copy(allowed = s.listening.allowed + (found - s.alwaysOn))) }
        }
    }

    /** The apps on this phone of some kind. */
    private fun find(kind: AppKinds.(ApplicationInfo) -> Boolean): Set<String> {
        val kinds = AppKinds(app)
        return app.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }.filter { kinds.kind(it) }.map { it.packageName }.toSet() - neverBlock()
    }

    /** Whether you said yes to [ConsentPage]. Until then app blocking counts as off, also if it was switched on in Android's settings. */
    var agreed: Boolean
        get() = prefs.getBoolean("agreed", false)
        set(value) = prefs.edit { putBoolean("agreed", value) }
    private const val ASKS_SINCE = 28

    /** Whether the welcome screen has been read. */
    var welcomed: Boolean
        get() = prefs.getBoolean("welcomed", false)
        set(value) = prefs.edit { putBoolean("welcomed", value) }

    /** Whether [NEWS] has been shown. There is none for a new install. */
    var newsRead by mutableStateOf(true)
        private set
    fun news() = newsSince(prefs.getInt("news", 0))
    fun readNews() {
        newsRead = true
        prefs.edit { putInt("news", BuildConfig.VERSION_CODE) }
    }

    var look: Look
        get() = runCatching { Look.valueOf(prefs.getString("look", null)!!) }.getOrDefault(Look.SYSTEM)
        set(value) {
            prefs.edit { putString("look", value.name) }
            showLook()
        }

    /** The colors in use: the ones you chose, but always dark during Sleep. */
    private var shown: Look? = null
    private fun showLook() {
        val now = if (flow.value.asleep(SteadyClock.now(), zone()) != null) Look.DARK else look
        if (now == shown) return
        shown = now
        app.getSystemService(UiModeManager::class.java).setApplicationNightMode(now.mode)
    }

    /** Whether the guided setup is showing in place of the Lock tab. */
    var guide by mutableStateOf(false)
        private set
    fun guide(on: Boolean) {
        guide = on
        prefs.edit { putBoolean("guide", on); if (on) remove("guideRead").remove("guideSkipped") }
    }
    var guideRead: Boolean
        get() = prefs.getBoolean("guideRead", false)
        set(value) = prefs.edit { putBoolean("guideRead", value) }
    var guideSkipped: Set<String>
        get() = prefs.getStringSet("guideSkipped", null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet("guideSkipped", value) }

    /** Whether to ask when to start: a schedule was set up in the middle of its hours. Kept, because setting up may leave the app. */
    var askStart by mutableStateOf(false)
        private set
    fun asked() = ask(false)
    private fun ask(yes: Boolean) {
        askStart = yes
        prefs.edit { putBoolean("askStart", yes) }
    }

    /** An [edit] that may leave a schedule waiting for its start. */
    fun setUp(change: (State, Long, ZoneId) -> State) {
        val now = SteadyClock.now()
        val before = flow.value.held(now, zone())
        edit { change(it, now, zone()) }
        if ((flow.value.held(now, zone()).map { it.id } - before.map { it.id }.toSet()).isNotEmpty()) ask(true)
    }

    /** A printed code that hasn't been scanned yet, so it can't unlock anything. */
    var newCode: String?
        get() = prefs.getString("newCode", null)
        set(value) = prefs.edit { putString("newCode", value) }

    /**
     * The codes that were scanned, by the id of their [Key], to print one again when the paper is lost. Kept apart from
     * [State], so they're never in a setup file. Up to 0.22 they weren't kept.
     */
    var codes: Map<String, String>
        get() = JSONObject(prefs.getString("codes", null) ?: "{}").let { o -> o.keys().asSequence().associateWith(o::getString) }
        private set(value) = prefs.edit { putString("codes", JSONObject(value).toString()) }

    /** The printed [newCode] was scanned. */
    fun keepCode(id: String) { newCode?.let { codes = codes + (id to it) }; newCode = null }

    /** Forgets the codes of tags that were removed. */
    fun dropCodes() { if (codes.isNotEmpty()) codes = codes.filterKeys { id -> flow.value.keys.any { it.id == id } } }

    /** The name of [newCode], chosen before it's made. Up to 0.22 it came last, so one that was waiting has none. */
    var codeName: String
        get() = prefs.getString("codeName", null) ?: "QR code"
        set(value) = prefs.edit { putString("codeName", value) }

    /** An invite that hasn't been answered yet, as its [Invite] code. It waits on the Lock tab. */
    var invite by mutableStateOf<String?>(null)
        private set
    fun invited(code: String?) {
        invite = code
        prefs.edit { putString("invite", code) }
    }

    /** Whether first-time setup has asked which device is the car. */
    var carAsked: Boolean
        get() = prefs.getBoolean("carAsked", false)
        set(value) = prefs.edit { putBoolean("carAsked", value) }

    /** Starts or ends scheduled and car locks that are due. Cheap; call it often. */
    fun tick() = update { it }

    /** Changes a setting. Ignored while locked, which is what makes the lock strict. */
    fun edit(change: (State) -> State) {
        update { if (it.locked) it else change(it) }
        claimTags()
    }

    @Synchronized
    fun update(change: (State) -> State) {
        val now = SteadyClock.now()
        val zone = zone()
        val next = change(flow.value.reconcile(now, zone)).reconcile(now, zone).limitsDue(now, zone).track(ZoneId.systemDefault().id, ::apps)
        if (next == flow.value) return
        prefs.edit(commit = true) { putString("state", next.toJson()) }
        val justLocked = next.locked && !flow.value.locked
        val lockChanged = next.reasons != flow.value.reasons
        val tileChanged = next.locked != flow.value.locked || next.modes != flow.value.modes || next.schedules != flow.value.schedules
        endedSession(flow.value, next, now)?.let { File(app.filesDir, Usage.HISTORY).appendText("$it\n") }
        modeChange(flow.value, next, now)?.let { File(app.filesDir, Usage.MODES).appendText("$it\n") }
        flow.value = next
        showLook()
        Gray.set(app, next.grayNow)
        if (tileChanged && tileAdded) LockTile.refresh(app)
        if (justLocked) {
            asked()
            Missed.newLock()
            if (!BlockerService.running) Backup.checkSoon(app)
        }
        if (lockChanged) {
            QuietService.sweep()
            // Another mode may have taken over, or headphones came off, while an app is open.
            BlockerService.recheck()
        }
    }

    /** See [State.connect]. */
    fun connect(devices: (Set<String>) -> Set<String>) = update { it.connect(devices(it.connected), SteadyClock.now(), zone()) }

    /** See [State.zone]. */
    fun zone(): ZoneId = flow.value.takeIf { it.active }?.let { s -> runCatching { ZoneId.of(s.zone) }.getOrNull() } ?: ZoneId.systemDefault()

    /** Whether the Quick Settings button is in the panel. */
    var tileAdded: Boolean
        get() = prefs.getBoolean("tile", false)
        set(value) = prefs.edit { putBoolean("tile", value) }

    /** Whether the warning about a stopped blocker has been shown since it last ran. */
    var warned: Boolean
        get() = prefs.getBoolean("warned", false)
        set(value) = prefs.edit { putBoolean("warned", value) }

    @Synchronized
    fun tap(keyId: String?): Tap = apply { it.tap(keyId, blockerOn(), SteadyClock.now(), zone()) }

    /** Answers the question asked after a key unlocks the phone. Null means stay unlocked. */
    fun chooseUnlock(minutes: Int?) = update { it.chooseUnlock(minutes) }

    @Synchronized
    fun lockNow(mode: String? = null): Tap = apply { it.tryLock(blockerOn(), SteadyClock.now(), zone(), mode) }

    private fun apply(step: (State) -> Pair<State, Tap>): Tap {
        lateinit var result: Tap
        update { s -> step(s).also { result = it.second }.first }
        return result
    }

    /** Gives [pkg] more time today. False if that isn't one of your keys. */
    @Synchronized
    fun moreTime(keyId: String?, pkg: String): Boolean {
        if (flow.value.keys.none { it.id == keyId }) return false
        update { it.moreTime(keyId, pkg, SteadyClock.now()) }
        return true
    }

    fun month(): String = YearMonth.from(Instant.ofEpochMilli(SteadyClock.now()).atZone(zone())).toString()

    fun blockerOn() = agreed && enabled()
    fun enabled() = enabledIn("enabled_accessibility_services", BlockerService::class.java)
    fun quietOn() = enabledIn("enabled_notification_listeners", QuietService::class.java)

    private val admin get() = ComponentName(app, LockAdmin::class.java)
    fun adminOn() = app.getSystemService(DevicePolicyManager::class.java).isAdminActive(admin)

    /**
     * Whether Settings stays closed during a lock. Google Play wants people to choose anything that keeps an app from
     * being switched off or uninstalled. There both come together, as [PROTECTION], and Android's own answer is the switch.
     */
    fun firm() = !BuildConfig.PLAY || adminOn()

    /** Turns [PROTECTION] off, but never during a lock. */
    fun unprotect(): Boolean {
        tick()
        if (flow.value.locked) return false
        protectionAsked = true
        app.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(admin)
        return true
    }

    /** Whether a no to [PROTECTION] has been given, so it isn't asked again. */
    var protectionAsked: Boolean
        get() = prefs.getBoolean("protectionAsked", false)
        set(value) = prefs.edit { putBoolean("protectionAsked", value) }

    /** Nothing left to ask about uninstalling. */
    fun protectionSettled() = adminOn() || BuildConfig.PLAY && protectionAsked

    /**
     * When a tag holds content, Android offers it first to apps that ask for that kind of content.
     * Asking only for the kinds your keys hold sends them straight here, past the phone's own
     * tag viewer, without grabbing every other tag you scan.
     */
    private fun claimTags() {
        val kinds = flow.value.keys.map { tagKind(it.details) }.toSet()
        for ((kind, alias) in listOf(TagKind.WEB to "WebTags", TagKind.TEXT to "TextTags", TagKind.DATA to "DataTags", TagKind.CUSTOM to "CustomTags")) {
            app.packageManager.setComponentEnabledSetting(
                ComponentName(app, "dev.nfckey.applock.$alias"),
                if (kind in kinds) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    private fun enabledIn(setting: String, service: Class<*>): Boolean {
        val me = ComponentName(app, service)
        return Settings.Secure.getString(app.contentResolver, setting).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun blocks(pkg: String?) = pkg != null && flow.value.locked && pkg != app.packageName && pkg !in flow.value.alwaysOn &&
        (isNew(pkg) || flow.value.isBlocked(pkg, ::isApp) && pkg !in neverBlock())

    /** Android names a floating video's window after its app, but doesn't say which app it is. If unsure, leave it be. */
    fun blocksNamed(name: String?): Boolean {
        val pm = app.packageManager
        return !name.isNullOrBlank() && apps().any { (blocks(it) || Limits.over(it)) && runCatching { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.getOrNull() == name }
    }

    private fun isApp(pkg: String) = app.packageManager.getLaunchIntentForPackage(pkg) != null

    /** Installed since the lock began, so in none of your lists yet. Updating an app doesn't count. */
    fun isNew(pkg: String) = flow.value.known.let { it.isNotEmpty() && pkg !in it } && isApp(pkg)

    fun phoneApp(): String? = app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage

    /** The phone's camera, if it may be opened now, whether the mode allows it or it's in Always On. */
    fun cameraApp(): String? = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).let { photo ->
        val pm = app.packageManager
        // An app that also takes pictures, such as a chat app, isn't the camera. The one you chose for it is, or the one that came with the phone.
        val cameras = pm.queryIntentActivities(photo, 0).map { it.activityInfo }
        val chosen = pm.resolveActivity(photo, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        (cameras.filter { it.packageName == chosen } + cameras.filter { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }).map { it.packageName }.find { isApp(it) && !blocks(it) }
    }

    /**
     * Opens [pkg] the way a home screen does, or null if it can't be opened. Without the flag, an app comes back at whatever was
     * last opened from it. The camera always starts fresh: it could otherwise come back at the photo you looked at last, in a
     * gallery app that is blocked, and there would be no way to reach the camera itself.
     */
    fun opening(pkg: String): Intent? = app.packageManager.getLaunchIntentForPackage(pkg)
        ?.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or if (pkg == cameraApp()) Intent.FLAG_ACTIVITY_CLEAR_TASK else 0)

    /** What the island home screen offers: the apps you ticked, and the phone and camera so that a call or a photo is one tap away. */
    fun openApps(): List<String> {
        return (flow.value.open + listOfNotNull(phoneApp(), cameraApp())).distinct().filter { isApp(it) && !blocks(it) }
    }

    /** What else can be opened: your Always On apps, the clock and this app. The island keeps them behind one line, so they don't crowd the ones you ticked. */
    fun alwaysOnApps() = (flow.value.alwaysOn + handlers(Intent(AlarmClock.ACTION_SHOW_ALARMS)) + app.packageName).filter(::isApp) - openApps().toSet()

    fun apps() = app.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName }.toSet()

    /** Apps that must always work: home screen, phone calls, alarms, keyboards and this app itself. Settings has its own rule in [Cover]. */
    fun neverBlock(): Set<String> {
        return buildSet {
            add(app.packageName)
            if (firm()) add("com.android.settings") else addAll(Cover.SETTINGS)
            add("com.android.systemui")
            add(AndroidAuto.PACKAGE)
            app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(::add)
            app.getSystemService(TelecomManager::class.java)?.systemDialerPackage?.let(::add)
            app.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { add(it.packageName) }
            addAll(handlers(Intent(AlarmClock.ACTION_SHOW_ALARMS)))
            addAll(homeScreens())
        }
    }

    /** The home screen itself, and not the recent apps screen that often belongs to the same app. */
    fun isHome(screen: ComponentName) = app.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .any { it.activityInfo.packageName == screen.packageName && (it.activityInfo.targetActivity ?: it.activityInfo.name) == screen.className } &&
        !Cover.isSettings(screen) && "FallbackHome" !in screen.className

    /** The small window some keyboards and apps open for voice typing. It may belong to an app that isn't switched on as a keyboard. */
    fun isVoiceTyping(screen: ComponentName) = app.packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0)
        .any { it.activityInfo.packageName == screen.packageName && (it.activityInfo.targetActivity ?: it.activityInfo.name) == screen.className }

    fun homeScreens() = handlers(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).toSet()

    private fun handlers(i: Intent) = app.packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }
}
