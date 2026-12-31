package dev.nfckey.applock

import android.bluetooth.BluetoothDevice
import android.content.ComponentName
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.graphics.asImageBitmap
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBluetoothDevice
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TagFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val brick = byteArrayOf(4, 11, 22, 33, 44, 55, 66)

    private fun tag(uid: ByteArray): Tag = Tag::class.java.methods.first { it.name == "createMockTag" }
        .invoke(null, uid, intArrayOf(1), arrayOf(Bundle()), 0L) as Tag

    private fun scan(uid: ByteArray) = ScannedTag(tagKeyId(uid, null), "")
    fun install(pkg: String) {
        val pm = shadowOf(app.packageManager)
        val main = ComponentName(pkg, "$pkg.Main")
        pm.installPackage(android.content.pm.PackageInfo().apply {
            packageName = pkg
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg }
        })
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    private fun pass(ms: Long) = ShadowSystemClock.advanceBy(Duration.ofMillis(ms))
    private fun tapIntent(uid: ByteArray) = Intent(app, MainActivity::class.java)
        .setAction(NfcAdapter.ACTION_TECH_DISCOVERED).putExtra(NfcAdapter.EXTRA_TAG, tag(uid))

    @Before fun ready() {
        // Robolectric restarts the clock for each test but keeps the double-tap memory; real clocks only go forward.
        testsRun++
        pass(testsRun * 60_000L)
        Repo.update { State(modes = listOf(Mode(FIRST_MODE, "Everyday", allowed = setOf("before", "com.example.maps", "during", "onbreak") + (1..FEW).map { "app$it" }, mostOpen = true))) }
        Repo.agreed = true
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services",
            ComponentName(app, BlockerService::class.java).flattenToString())
    }

    private fun pairBrick(a: MainActivity) {
        a.startPairing(); a.onTag(scan(brick)); pass(1500); a.onTag(scan(brick))
        assertTrue("a name first", Repo.state.value.keys.isEmpty()); a.addKey(a.newKey!!.copy(name = "Fridge"))
        assertEquals(!Repo.guide, a.askSpare); a.askSpare = false
        assertEquals("Fridge", Repo.state.value.keys.single().name); assertEquals(1, Repo.state.value.keys.size)
        assertFalse("pairing must not lock", Repo.state.value.locked)
    }

    @Test fun pairThenLockAndUnlockWithAppOpen() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        pairBrick(a)
        pass(3000); a.onTag(scan(brick)); assertTrue(a.pickMode); a.report(Repo.lockNow(FIRST_MODE, 60)); assertTrue(Repo.state.value.locked)
        pass(3000); a.onTag(scan(byteArrayOf(4, 9, 9, 9, 9, 9, 9))); assertTrue(Repo.state.value.locked)
        pass(3000); a.onTag(scan(brick)); assertFalse(Repo.state.value.locked)
    }

    @Test fun mismatchedTapsAreNotTrusted() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.startPairing(); a.onTag(scan(brick)); pass(1500); a.onTag(scan(byteArrayOf(4, 9, 9, 9, 9, 9, 9)))
        assertTrue(Repo.state.value.keys.isEmpty())
    }

    @Test fun tapFromHomeScreenLocksOnceEvenIfSeenAgain() {
        Repo.update { it.copy(keys = listOf(Key(tagKeyId(brick, null)!!, "Key 1", ""))) }
        val a = Robolectric.buildActivity(MainActivity::class.java, tapIntent(brick)).setup().get()
        assertTrue(a.pickMode); a.report(Repo.lockNow(FIRST_MODE)); assertTrue(Repo.state.value.locked)
        pass(400); a.onTag(scan(brick))
        assertTrue("same physical tap", Repo.state.value.locked)
    }

    @Test fun reopeningFromRecentsIsNotATap() {
        Repo.update { it.copy(keys = listOf(Key(tagKeyId(brick, null)!!, "Key 1", ""))) }
        Robolectric.buildActivity(MainActivity::class.java,
            tapIntent(brick).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)).setup()
        assertFalse(Repo.state.value.locked)
    }

    @Test fun coversOnlyBlockedAppsAndOnlyWhileLocked() {
        val s = Robolectric.setupService(BlockerService::class.java); install("com.example.social")
        fun opens(pkg: String, screen: String = "$pkg.Main"): Intent? {
            s.onAccessibilityEvent(AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = pkg; className = screen })
            return shadowOf(app).nextStartedActivity
        }
        assertNull(opens("com.example.social"))
        Repo.update { it.copy(keys = listOf(Key("k", "K", ""))) }
        shadowOf(app.getSystemService(android.app.admin.DevicePolicyManager::class.java)).setActiveAdmin(ComponentName(app, LockAdmin::class.java))
        assertEquals(Tap.LOCKED, Repo.lockNow(FIRST_MODE))
        assertNull(opens("com.example.maps"))
        assertEquals(BlockedActivity::class.java.name, opens("com.example.social")?.component?.className)
        assertNotNull(opens("com.android.settings"))
        assertNotNull("Samsung", opens("com.samsung.accessibility"))
        assertNull("needed to turn NFC on", opens("com.android.settings", "com.android.settings.panel.SettingsPanelActivity"))
        Repo.update { it.unlock() }
        assertNull(opens("com.android.settings"))
    }

    @Test fun voiceTypingInItsOwnWindowIsNotCovered() {
        val s = Robolectric.setupService(BlockerService::class.java); install("com.example.voice")
        val window = ComponentName("com.example.voice", "com.example.voice.Listen")
        shadowOf(app.packageManager).run { addActivityIfNotPresent(window); addIntentFilterForActivity(window, android.content.IntentFilter("android.speech.action.RECOGNIZE_SPEECH").apply { addCategory(Intent.CATEGORY_DEFAULT) }) }
        fun opens(screen: String): Intent? {
            s.onAccessibilityEvent(AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = "com.example.voice"; className = screen })
            return shadowOf(app).nextStartedActivity
        }
        Repo.update { it.copy(keys = listOf(Key("k", "K", ""))) }; assertEquals(Tap.LOCKED, Repo.lockNow(FIRST_MODE))
        assertNull(opens(window.className))
        assertNotNull("the rest of that app is", opens("com.example.voice.Main"))
    }

    @Test fun timedUnlockAfterATapFromTheBlockScreen() {
        Repo.update { it.copy(keys = listOf(Key(tagKeyId(brick, null)!!, "Key 1", ""))) }
        Repo.lockNow(FIRST_MODE)
        val a = Robolectric.buildActivity(BlockedActivity::class.java, Intent().putExtra(BlockedActivity.PACKAGE, "com.example.social")).setup().get()
        a.onTag(scan(brick))
        assertFalse(Repo.state.value.locked); assertFalse("waits for the choice", a.isFinishing)
        assertNotNull("locks again even if nothing is chosen", Repo.state.value.pause)
        pass(3000); assertEquals(Tap.LOCKED, Repo.tap(tagKeyId(brick, null)))
        assertNull(Repo.state.value.pause)
    }

    @Test fun contactOpensAnEmailToTheAddress() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.email("x@example.com")
        val sent = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, sent.action)
        assertTrue(sent.dataString!!.startsWith("mailto:x@example.com?subject="))
    }

    @Test fun appsInstalledDuringALockAreBlocked() {
        Repo.update { it.copy(keys = listOf(Key("k", "Key 1", ""))) }
        install("before")
        assertFalse(Repo.blocks("before"))
        Repo.lockNow(FIRST_MODE); pass(60_000)
        install("during")
        assertTrue(Repo.blocks("during")); assertFalse(Repo.blocks("before"))
        Repo.tap("k"); pass(60_000); install("onbreak")
        assertFalse(Repo.blocks("onbreak"))
        pass(DEFAULT_UNLOCK * 60_000L); Repo.tick()
        assertTrue(Repo.blocks("onbreak")); assertTrue(Repo.blocks("during")); assertFalse(Repo.blocks("before"))
        Repo.tap("k"); Repo.chooseUnlock(null); pass(1000); Repo.lockNow(FIRST_MODE)
        assertFalse("a later lock goes by your modes", Repo.blocks("during"))
    }

    @Test fun helpStaysOpenWhenALockStarts() {
        Repo.update { it.copy(keys = listOf(Key("k", "Key 1", ""))) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val main = shadowOf(android.os.Looper.getMainLooper())
        a.screen = Screen.HELP; main.idleFor(Duration.ofSeconds(1))
        Repo.lockNow(FIRST_MODE); main.idleFor(Duration.ofSeconds(1))
        assertTrue(Repo.state.value.locked)
        assertEquals("emergency unlock must stay reachable", Screen.HELP, a.screen)
        Repo.update { it.unlock() }; a.screen = Screen.EMERGENCY; main.idleFor(Duration.ofSeconds(1))
        Repo.lockNow(FIRST_MODE); main.idleFor(Duration.ofSeconds(1))
        assertTrue(Repo.state.value.locked)
        assertEquals("on its own page too", Screen.EMERGENCY, a.screen)
    }

    @Test fun carBluetoothLocksAndUnlocks() {
        fun link(action: String, address: String, transport: Int = BluetoothDevice.TRANSPORT_BREDR) = CarReceiver().onReceive(app, Intent(action)
            .putExtra(BluetoothDevice.EXTRA_DEVICE, ShadowBluetoothDevice.newInstance(address)).putExtra(BluetoothDevice.EXTRA_TRANSPORT, transport))
        val car = "00:11:22:33:44:55"
        Repo.update { it.copy(keys = listOf(Key("k", "Key 1", "")), cars = listOf(Car(car, "Car"))) }
        link(BluetoothDevice.ACTION_ACL_CONNECTED, "00:11:22:33:44:66"); assertFalse("headphones", Repo.state.value.locked)
        link(BluetoothDevice.ACTION_ACL_CONNECTED, car); assertTrue(Repo.state.value.locked)
        link(BluetoothDevice.ACTION_ACL_DISCONNECTED, car, BluetoothDevice.TRANSPORT_LE); assertTrue(Repo.state.value.locked)
        link(BluetoothDevice.ACTION_ACL_DISCONNECTED, car); assertFalse(Repo.state.value.locked)
    }

    companion object { private var testsRun = 0 }

    @Test fun quickSettingsButtonLocksButNeverUnlocks() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tile = Robolectric.buildService(LockTile::class.java).create().get()
        // Opening the app needs the real panel, which these tests don't have.
        fun tap() { runCatching { tile.onClick() } }
        tap(); assertFalse("no key yet", Repo.state.value.locked)
        pairBrick(a)
        tap(); assertFalse("asks first", Repo.state.value.locked); Repo.lockNow(FIRST_MODE)
        tap(); assertTrue(Repo.state.value.locked)
    }

    @Test fun withNothingScheduledAModeIsAskedFor() {
        Repo.update { it.copy(keys = listOf(Key(tagKeyId(brick, null)!!, "Tag 1", ""))).addMode(Suggestion.HIDEAWAY, "z").saveMode("z", 0, Repo.zone()) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup()
        a.get().screen = Screen.HELP; a.get().onTag(scan(brick))
        assertTrue(a.get().pickMode); assertEquals(Screen.HOME, a.get().screen); assertFalse(Repo.state.value.locked)
        a.get().report(Repo.lockNow("z")); assertFalse(a.get().pickMode); assertEquals("z", Repo.state.value.reasons.single().mode)
        pass(3000); a.get().onTag(scan(brick)); assertFalse("unlocking doesn't ask", a.get().pickMode || Repo.state.value.locked)
        Repo.chooseUnlock(null)
        a.newIntent(MainActivity.open(app, true)); assertTrue("from the Quick Settings button", a.get().pickMode)
        a.pause().stop(); assertFalse(a.get().pickMode)
    }

    @Test fun holdingTheQuickSettingsButtonOpensTheLockTab() {
        val hold = Intent(app, MainActivity::class.java).setAction("android.service.quicksettings.action.QS_TILE_PREFERENCES")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup()
        a.get().screen = Screen.HELP; a.newIntent(hold)
        assertEquals(Screen.HOME, a.get().screen); assertFalse(Repo.state.value.locked)
    }

    @Test fun theFirstKeyAsksBeforeItLocks() {
        val always = Schedule("s", java.time.DayOfWeek.entries.toSet(), 0, 1439)
        val night = always.copy(id = "n", from = 1430, to = 1429) // Together they cover the whole day.
        Repo.update { it.copy(schedules = listOf(always, night)) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertFalse("a schedule is due, but there is no key", Repo.state.value.locked)
        fun read() { a.startPairing(); a.onTag(scan(brick)); pass(1500); a.onTag(scan(brick)) }
        read()
        assertTrue("asks first", Repo.state.value.keys.isEmpty()); assertNotNull(a.newKey)
        a.newKey = null
        assertFalse("turned down", Repo.state.value.locked)
        pass(3000); read(); a.addKey(a.newKey!!)
        assertFalse("time to finish", Repo.state.value.locked); assertTrue(Repo.askStart)
        pass(3000); a.onTag(scan(brick)); assertTrue(Repo.state.value.locked); assertFalse("answered", Repo.askStart)
        pass(3000); a.onTag(scan(brick)); assertFalse("and the key unlocks it", Repo.state.value.locked)
    }

    @Test fun theGuidedSetupPassesOverWhatIsDoneAndComesBackAfterEachStep() {
        Repo.guide(true)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        pairBrick(a); assertEquals("back to the guide", Screen.HOME, a.screen)
        assertFalse("one thing at a time", a.askSpare)
        Repo.guidePage = "WHEN"
        Repo.init(app); assertTrue(Repo.guide); assertEquals("closed and opened again", "WHEN", Repo.guidePage)
        Repo.guide(false); Repo.guide(true); assertNull("started over", Repo.guidePage)
        Repo.guide(false)
    }

    /** Going to bed in the middle of the setup, before its last page asks when to start. */
    @Test fun nothingLocksInTheMiddleOfTheFirstSetup() {
        Repo.guide(true)
        val now = SteadyClock.now(); val m = java.time.Instant.ofEpochMilli(now).atZone(Repo.zone()).run { hour * 60 + minute }
        Repo.update { it.copy(keys = listOf(Key("k", "Desk", ""))).orSimple().dayAndNight((m + 1) % 1440, (m + 700) % 1440, now, Repo.zone()) }
        pass(70_000); Repo.tick(); assertFalse(Repo.state.value.locked)
        Repo.guide(false); Repo.update { it.startReady(SteadyClock.now(), Repo.zone()) }; assertTrue(Repo.state.value.locked)
    }

    @Test fun writingOnATagSaysWhenItIsDone() {
        Repo.guide(true)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun empty() = ScannedTag("empty", "Serial", blank = true)
        a.place = "Attic"; a.startPairing(); a.onTag(empty()); pass(1500); a.onTag(empty())
        assertNotNull(a.emptyKey); a.writeTag(); assertEquals("empty", a.writeOn)
        a.onWritten(null); assertNotNull("says that it failed", a.message); assertNull(a.written); assertTrue(a.writing)
        a.onWritten(ScannedTag("empty", "Now ours", written = true)); assertNotNull(a.written); assertNull(a.message); assertTrue("waits for Next", Repo.state.value.keys.isEmpty())
        a.keepTag(a.emptyKey!!)
        Repo.state.value.keys.single().let { assertEquals("Attic", it.name); assertEquals("Now ours", it.details) }
        assertNull(a.written); assertFalse(a.writing); Repo.guide(false)
    }

    @Test fun theTagOfTheSetupIsNamedAfterItsPlace() {
        Repo.guide(true)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.newCode("Closet"); val code = Repo.newCode; a.newCode("Desk"); assertEquals("it may be on paper already", code, Repo.newCode); assertEquals("Desk", Repo.codeName)
        a.place = "Sock drawer"; a.startPairing(); a.onTag(scan(brick)); pass(1500); a.onTag(scan(brick))
        assertEquals("Sock drawer", Repo.state.value.keys.single().name); assertNull(Repo.newCode); assertEquals(Screen.HOME, a.screen)
        Repo.guide(false)
    }

    /** On a new phone, texts keep coming in during the day, and Always On is empty. Whoever updates keeps the list they made. */
    @Test fun theTextingAppIsInDaytimeFromTheStart() {
        val prefs = app.getSharedPreferences("app", 0); fun day() = Repo.state.value.mode(FIRST_MODE).allowed
        org.robolectric.shadows.ShadowTelephony.ShadowSms.setDefaultSmsPackage("com.texts")
        prefs.edit().clear().commit(); Repo.init(app); assertEquals("new", setOf("com.texts"), day()); assertTrue(Repo.state.value.alwaysOn.isEmpty())
        Repo.edit { s -> s.editMode(FIRST_MODE) { it.copy(allowed = emptySet()) } }; Repo.init(app); assertTrue("unticked, and it stays that way", day().isEmpty())
    }

    /** Per app since 0.19: past days are added even where their totals were saved before, and each only once. */
    @Test fun eachFinishedDayIsSavedOnceAlsoPerApp() {
        val ops = app.getSystemService(android.app.AppOpsManager::class.java)
        org.robolectric.Shadows.shadowOf(ops).setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        val zone = java.time.ZoneId.systemDefault(); val today = System.currentTimeMillis().toDate(zone)
        val stats = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.usage.UsageStatsManager::class.java))
        for (d in 0L..3L) for ((pkg, at, minutes) in listOf(Triple("maps", 0L, 5), Triple("chat", 6L, 2))) { val t = today.minusDays(d).span(zone).start - 3_600_000 + at * 60_000
            stats.addEvent(pkg, t, android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED); stats.addEvent(pkg, t + minutes * 60_000, android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED) }
        val totals = java.io.File(app.filesDir, "screentime.csv").apply { writeText("${today.minusDays(1)},420000,0\n") }; val apps = java.io.File(app.filesDir, "apptime.csv").apply { delete() }
        Usage.load(app); Usage.load(app)
        assertEquals("the total stays as it was", "${today.minusDays(1)},420000,0\n", totals.readText())
        assertEquals((3L downTo 1L).flatMap { listOf("${today.minusDays(it)},maps,300000,0,23", "${today.minusDays(it)},chat,120000,0,23") }, apps.readLines())
    }

    @Test fun whatsChangedShowsOnceAndOnlyAfterAnUpdate() {
        assertEquals("write the news for this version", BuildConfig.VERSION_CODE, NEWS_FOR)
        assertEquals("only the newest", NEWS[NEWS_FOR], newsSince(NEWS_FOR - 1)); assertEquals(emptyList<String>(), newsSince(NEWS_FOR))
        assertEquals("newest first, back to 0.12", listOf(17, 16, 15).flatMap { NEWS[it]!! }, newsSince(14).takeLast(listOf(17, 16, 15).sumOf { NEWS[it]!!.size }))
        val prefs = app.getSharedPreferences("app", 0)
        fun start(vararg saved: Pair<String, Any>): Boolean {
            prefs.edit().clear().apply { saved.forEach { (k, v) -> when (v) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); else -> putString(k, "$v") } } }.commit()
            Repo.init(app); return Repo.newsRead
        }
        assertTrue("new install", start()); Repo.welcomed = true; Repo.init(app); assertTrue("nor the second time it opens", Repo.newsRead)
        assertFalse("from 0.11", start("welcomed" to true, "state" to State().toJson()))
        Repo.readNews(); Repo.init(app); assertTrue(Repo.newsRead)
        assertFalse("from the version before", start("welcomed" to true, "news" to BuildConfig.VERSION_CODE - 1))
    }

    @Test fun onlyAFreshInstallGetsTheWelcome() {
        fun start(vararg saved: Pair<String, String>): Boolean {
            app.getSharedPreferences("app", 0).edit().clear().apply { saved.forEach { putString(it.first, it.second) } }.commit()
            Repo.init(app)
            return Repo.welcomed
        }
        assertFalse(start())
        Repo.init(app); assertFalse("until it's read", Repo.welcomed)
        assertTrue("an update", start("state" to State().toJson()))
    }

    @Test fun changingTheTimeInTheWayComesBack() {
        val days = java.time.DayOfWeek.entries.toSet()
        val work = Schedule("a", days, 540, 1020, mode = "w")
        Repo.update { State(modes = listOf(Mode("w", "Work", setOf("m"))), schedules = listOf(work)) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.addMode(Suggestion.SLEEP); val new = a.editing!!
        a.editInstead(work); assertEquals(work, a.editing); assertFalse(a.settingUp)
        a.closeEditor(); assertEquals(new, a.editing); assertTrue(a.settingUp); assertEquals(Screen.EDIT_SCHEDULE, a.screen)
        a.closeEditor(); assertEquals(Screen.APPS, a.screen)
        assertTrue(a.byItself); a.addMode(null, "Gym"); assertEquals("a blank one goes the same way", Screen.EDIT_SCHEDULE, a.screen); assertTrue(a.byItself)
        a.closeEditor(); assertEquals(Screen.APPS, a.screen)
        a.dropMode(); assertEquals(listOf("w"), Repo.state.value.modes.filter { it.filled }.map { it.id })
        a.addMode(Suggestion.HIDEAWAY); a.saveMode(); assertEquals(Screen.MODES, a.screen); assertTrue(Repo.state.value.modes.last().filled)
    }

    @Test fun timesCountOnlyOnceSaved() {
        val work = Schedule("a", setOf(java.time.DayOfWeek.MONDAY), 540, 1020, mode = "w"); val gym = Schedule("b", setOf(java.time.DayOfWeek.TUESDAY), 540, 600, mode = "w")
        Repo.update { State(keys = listOf(Key("k", "Fridge", "")), modes = listOf(Mode("w", "Work", setOf("m"))), schedules = listOf(work, gym)) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun saved() = Repo.state.value.schedules
        a.editMode("w"); a.editSchedule(work); a.leaveTimes()
        assertEquals("nothing to ask", Screen.APPS, a.screen); assertFalse(a.askTimes)
        a.editSchedule(work); a.editing = work.copy(to = 960); a.leaveTimes()
        assertTrue(a.askTimes); assertEquals(Screen.EDIT_SCHEDULE, a.screen); assertEquals(listOf(work, gym), saved())
        a.closeEditor(); assertEquals("not saved", listOf(work, gym), saved()); assertEquals(Screen.APPS, a.screen)
        a.editSchedule(work); a.editing = work.copy(to = 960); a.saveTimes()
        assertEquals(960, saved()[0].to); assertEquals(Screen.APPS, a.screen)
        for (bad in listOf(gym.copy(days = emptySet()), gym.copy(days = work.days))) for (leave in listOf(a::leaveTimes, a::saveTimes)) {
            a.editSchedule(gym); a.editing = bad; leave()
            assertTrue("asks first", a.askTimes); assertEquals(Screen.EDIT_SCHEDULE, a.screen); assertEquals(bad, a.editing)
            a.closeEditor(); assertEquals("the old times", gym, saved()[1]); assertFalse(a.askTimes); assertEquals(Screen.APPS, a.screen)
        }
        val more = gym.copy(id = "c", days = setOf(java.time.DayOfWeek.FRIDAY)); a.editSchedule(more); a.leaveTimes()
        assertTrue("one only looked at isn't added", a.askTimes); a.closeEditor(); assertEquals(2, saved().size)
        a.editSchedule(more); a.saveTimes(); assertEquals("a new one", more, saved().last())
        a.editSchedule(gym); a.editing = gym.copy(to = 660); a.leaveTimes(); a.editSchedule(work.copy(to = 960)); assertFalse("the question doesn't stick", a.askTimes)
    }

    /** People may send this file, so it holds nothing but the apps and where they are. */
    @Test fun appListShowsOnlyHowAppsAreSorted() {
        fun app(pkg: String, name: String, system: Boolean = false, spoken: Boolean = false, audio: Boolean = false, driving: Boolean = false, background: Boolean = false) =
            Entry(pkg, name, android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap(), system, driving, background, audio, spoken, false)
        val s = State(
            keys = listOf(Key("secret-id", "Fridge", "Serial: 04")), alwaysOn = setOf("smoke"), modes = listOf(Mode("w", "Work", setOf("mail", "maps")), Mode("s", "Sleep", setOf("audible"))),
            driving = Mode(DRIVING, "Driving", setOf("maps")), cars = listOf(Car("AA:BB", "My Ford", DRIVING)), schedules = listOf(Schedule("a", setOf(java.time.DayOfWeek.MONDAY), 540, 1020, mode = "w")),
        )
        val list = s.appList(listOf(app("maps", "Maps", system = true, driving = true), app("smoke", "X-Sense", background = true), app("audible", "Audible", spoken = true, audio = true, driving = true), app("mail", "mail"), app("com.android.settings", "Settings", system = true)), setOf("com.android.settings", "not.here"))
        assertEquals("""
            Your apps: 3
            Audible (audible) | suggested: Sleep, Daytime, Headphones, Driving | ticked: Sleep
            mail (mail) | suggested: - | ticked: Work
            X-Sense (smoke) | suggested: Always On | ticked: Always On

            System apps: 1
            Maps (maps) | suggested: Driving | ticked: Work, Driving

            Not in the lists, because no mode blocks them: 1
            Settings (com.android.settings)
        """.trimIndent() + "\n", list.substringAfter("\n\n"))
        for (secret in listOf("secret-id", "Fridge", "Serial", "AA:BB", "Ford", "540", "09:00")) assertFalse(secret, secret in list)
    }
}
