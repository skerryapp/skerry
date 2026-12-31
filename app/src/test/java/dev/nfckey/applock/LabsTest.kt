package dev.nfckey.applock

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LabsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val social = "com.example.social"
    private val tag = Key("k", "Fridge", "")

    @Before fun fresh() {
        Repo.agreed = true
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services", "io.github.skerryapp.skerry/dev.nfckey.applock.BlockerService")
        listOf(social, "com.example.notes").forEach(::install)
        Breather.left(); Repo.seen(social, -Breather.VISIT * 2)
        Repo.newCode = null; app.getSharedPreferences("app", 0).edit().remove("codeName").commit()
        Repo.update { State(keys = listOf(tag), modes = listOf(Mode("w", "Work", setOf("com.example.notes"))), selected = "w", drivingFilled = true, listeningFilled = true) }
    }

    private fun install(pkg: String) {
        val c = ComponentName(pkg, "$pkg.Main")
        shadowOf(app.packageManager).run { addActivityIfNotPresent(c); addIntentFilterForActivity(c, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }) }
    }

    private val blocker by lazy { Robolectric.setupService(BlockerService::class.java) }
    private fun opens(pkg: String): String? {
        while (shadowOf(app).nextStartedActivity != null) Unit
        blocker.onAccessibilityEvent(AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = pkg; className = "$pkg.Main" })
        return shadowOf(app).nextStartedActivity?.component?.className
    }
    private fun pass(minutes: Long) = ShadowSystemClock.advanceBy(Duration.ofMinutes(minutes))
    private val pause = PauseActivity::class.java.name

    @Test fun nothingIsOnFromTheStart() {
        assertNull(opens(social))
        State().run { assertTrue(pauseApps.isEmpty()); assertTrue(toDo.isEmpty()); assertFalse(modes.any { it.gray || it.quiet || it.dark }) }
        assertNull(Repo.newCode)
    }

    @Test fun onlyAppsYouChoseWaitAndOnlyOncePerVisit() {
        Repo.edit { it.copy(pauseApps = setOf(social)) }
        assertNull(opens("com.example.notes"))
        assertEquals(pause, opens(social))
        assertEquals("not opened yet", pause, opens(social))
        Breather.opened(social)
        assertNull(opens(social)); pass(4); assertNull("back soon", opens(social))
        pass(4); assertNull("counted from the last time it was open", opens(social))
        pass(6); assertEquals(pause, opens(social))
        // Pressing Open counts as being there, also when Android doesn't say so, and a restart doesn't forget it.
        Breather.opened(social); Breather.through = social
        blocker.onAccessibilityEvent(AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = app.packageName; className = pause })
        pass(4); BlockerService::class.java.getDeclaredMethod("look").apply { isAccessible = true }.invoke(blocker); pass(4)
        assertNull("still open 4 minutes ago", opens(social)); Breather.through = null
        assertTrue(app.getSharedPreferences("app", 0).contains("seen:$social"))
    }

    @Test fun neverDuringACallALockOrADrive() {
        Repo.edit { it.copy(pauseApps = setOf(social, "com.example.notes")) }
        val audio = app.getSystemService(AudioManager::class.java)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        assertNull(opens(social)); audio.mode = AudioManager.MODE_NORMAL; pass(6)
        Repo.connect { setOf(ANDROID_AUTO) }; Repo.update { it.unlock() }
        assertFalse("a passenger", Repo.state.value.locked); assertNull(opens(social)); Repo.connect { emptySet() }; pass(6)
        Repo.lockNow("w")
        assertEquals(BlockedActivity::class.java.name, opens(social))
        assertNull(opens("com.example.notes"))
        Repo.update { it.unlock() }
        assertNull("already in it when the lock ended", opens("com.example.notes"))
        assertEquals("was blocked until now", pause, opens(social))
    }

    @Test fun theListIsYours() {
        val s = State().withIdea(" Go for a walk ").withIdea("").withIdea("go for a walk").withIdea("Call Mom")
        assertEquals(listOf("Go for a walk", "Call Mom"), s.toDo)
        val all = s.copy(pauseApps = setOf(social))
        assertEquals(all, State.fromJson(all.toJson()))
        assertEquals("it moves to a new phone", all.toDo, State().withSetup(all.setupFile(), 0, java.time.ZoneId.of("UTC"))!!.toDo)
        assertTrue("never blocked, so never held up either", all.setAlwaysOn(social, true).pauseApps.isEmpty())
    }

    @Test fun colorsGoOnlyDuringAModeThatSaysSo() {
        val s = State(keys = listOf(tag), modes = listOf(Mode("w", "Sleep", setOf("a"), Suggestion.SLEEP.name, gray = true), Mode("d", "Work", setOf("a"))), selected = "w", driving = Mode(DRIVING, "Driving", setOf("m")))
        val utc = java.time.ZoneId.of("UTC")
        assertFalse(s.grayNow); assertTrue(s.lock(1).grayNow); assertFalse(s.editMode("w") { it.copy(gray = false) }.lock(1).grayNow); assertFalse("another mode", s.lock(1, "d").grayNow)
        assertFalse("a timed unlock", s.lock(1).unlockForNow(2).grayNow)
        assertFalse("the map", s.lock(1).connect(setOf(ANDROID_AUTO), 2, utc).reconcile(2, utc).grayNow)
    }

    @Test fun aModesSwitchesReachAndroidAndLeaveItsListAgain() {
        val rules = app.getSystemService(android.app.NotificationManager::class.java)
        shadowOf(rules).setNotificationPolicyAccessGranted(true)
        Gray.forget(app); Night.forget(app); Dark.forget(app)
        Repo.update { it.copy(modes = listOf(Mode("w", "Gym", quiet = true, dark = true, gray = true))).lock(1) }
        assertEquals("one for the colors, one for the quiet, one for the dark", 3, rules.automaticZenRules.size)
        Repo.update { it.editMode("w") { m -> m.copy(gray = false, dark = false) } }
        assertEquals("switched off, so they leave the list", 1, rules.automaticZenRules.size)
        assertTrue("the lock goes on", Repo.state.value.locked)
    }

    /** A Samsung without Modes and Routines, or one that says no, just keeps its colors. */
    @Test fun aSamsungThatDoesNotAnswerIsLeftAlone() {
        val rules = app.getSystemService(android.app.NotificationManager::class.java)
        shadowOf(rules).setNotificationPolicyAccessGranted(true)
        Gray.forget(app); Night.forget(app); Dark.forget(app)
        org.robolectric.shadows.ShadowBuild.setManufacturer("samsung")
        assertFalse(Gray.possible); Samsung.look(app); assertFalse(Samsung.works)
        Repo.update { it.copy(modes = listOf(Mode("w", "Gym", gray = true))).lock(1) }
        assertTrue(rules.automaticZenRules.isEmpty()); assertTrue(Repo.state.value.locked)
    }

    /** Twenty minutes in an app you waited for, and back a moment later: that isn't a new visit. */
    @Test fun aLongVisitCountsFromWhenYouLeft() {
        Repo.edit { it.copy(pauseApps = setOf(social)) }
        assertEquals(pause, opens(social)); Breather.opened(social); pass(20)
        opens("com.example.notes"); pass(4)
        assertNull("back within 5 minutes", opens(social))
        opens("com.example.notes"); pass(6); assertEquals(pause, opens(social))
    }

    @Test fun aPrintedCodeCanBeRead() {
        val code = QrCode.make()
        assertNotEquals(code, QrCode.make())
        val paper = QrCode.picture(code, 300)
        // Lying at an angle on a gray table, in the size of a camera picture.
        val seen = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        Canvas(seen).run { drawColor(Color.GRAY); rotate(100f, 320f, 240f); drawBitmap(paper, 170f, 3f, null) }
        val gray = ByteArray(640 * 480) { Color.green(seen.getPixel(it % 640, it / 640)).toByte() }
        assertEquals(code, QrCode.read(gray, 640, 480))
        assertNull(QrCode.read(ByteArray(640 * 480), 640, 480))
    }

    /** The saved picture on a computer screen: a dark room around it, washed-out black, a glow on one side, screen dots, and held a little crooked. */
    @Test fun aCodeOnAnotherScreenCanBeRead() {
        val code = QrCode.make()
        for (degrees in listOf(-12f, 0f, 9f)) for (wide in listOf(260, 380)) {
            val view = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.rgb(20, 20, 25)) }
            val picture = Bitmap.createScaledBitmap(QrCode.picture(code, 1200), wide, (wide * QrCode.TALL).toInt(), true)
            Canvas(view).apply { rotate(degrees, 320f, 240f); drawBitmap(picture, 320f - wide / 2, 240f - picture.height / 2, null) }
            val gray = ByteArray(640 * 480) { i ->
                val x = i % 640; val y = i / 640
                val dots = if (x % 3 == 0 || y % 3 == 0) 0.88 else 1.0
                ((45 + Color.green(view.getPixel(x, y)) * 0.55 + x * 0.07) * dots).toInt().coerceIn(0, 255).toByte()
            }
            assertEquals("$degrees degrees, $wide wide", code, QrCode.read(gray, 640, 480))
        }
    }

    @Test fun yourOwnIdeasTurnUpBetweenTheOthers() {
        assertEquals(250, Ideas.ALL.size); assertEquals("no two alike", 250, Ideas.ALL.map { it.lowercase() }.toSet().size)
        assertTrue("short enough for the quiet screen", Ideas.ALL.all { it.length <= 40 })
        val none = Ideas(kotlin.random.Random(1))
        assertEquals("each has its turn before one comes back", Ideas.ALL.toSet(), List(250) { none.next(emptyList()) }.toSet())
        for (own in listOf(listOf("Mine"), listOf("Mine", "Other"), listOf("Mine", "Other", "Third"))) {
            val ideas = Ideas(kotlin.random.Random(2)); val shown = List(1_000) { ideas.next(own) }
            assertTrue("never twice in a row", shown.zipWithNext().none { (a, b) -> a == b })
            val yours = shown.count { it in own }
            assertTrue("$own: $yours", yours in 170..300); assertTrue("they take turns", own.all { o -> shown.count { it == o } in yours / own.size - 5..yours / own.size + 5 })
            assertEquals("a new one comes first", "New", ideas.next(own + "New", listOf("New")))
        }
    }

    /** It could come back at a photo in a gallery app that is blocked, with no way to reach the camera itself. */
    @Test fun theCameraStartsFreshAndOtherAppsGoOn() {
        val pm = shadowOf(app.packageManager)
        for (pkg in listOf("com.example.camera", "com.example.maps")) {
            val part = android.content.ComponentName(pkg, "$pkg.Main")
            pm.addActivityIfNotPresent(part)
            pm.addIntentFilterForActivity(part, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
            if (pkg.endsWith("camera")) pm.addIntentFilterForActivity(part, android.content.IntentFilter(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }
        fun fresh(pkg: String) = Repo.opening(pkg)!!.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0
        assertEquals("com.example.camera", Repo.cameraApp())
        assertTrue(fresh("com.example.camera")); assertFalse(fresh("com.example.maps"))
        assertTrue(Repo.opening("com.example.maps")!!.flags and Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED != 0)
        assertNull(Repo.opening("com.example.gone"))
        // It works in every mode, and nobody has to choose it.
        Repo.update { State(keys = listOf(Key("k", "Fridge", ""))).orSimple().lock(SteadyClock.now()) }
        assertFalse(Repo.blocks("com.example.camera")); assertTrue(Repo.blocks("com.example.maps")); assertTrue("com.example.camera" in Repo.openApps()); assertFalse("com.example.camera" in Repo.alwaysOnApps())
        // In the car it still opens, but doesn't ask for attention.
        Repo.update { State(keys = listOf(Key("k", "Fridge", "")), driving = Mode(DRIVING, "Driving", setOf("com.example.maps")), drivingFilled = true).orSimple().connect(setOf(ANDROID_AUTO), SteadyClock.now(), Repo.zone()) }
        assertTrue(Repo.state.value.isDriving); assertFalse(Repo.blocks("com.example.camera"))
        assertFalse("com.example.camera" in Repo.openApps()); assertTrue("com.example.camera" in Repo.alwaysOnApps())
    }

    /** Someone may be looking for this phone, or for something they lost. */
    @Test fun whatFindsALostPhoneAlwaysWorks() {
        Repo.update { State(keys = listOf(Key("k", "Fridge", ""))).orSimple().lock(SteadyClock.now()) }
        for (pkg in listOf("com.google.android.apps.adm", "com.samsung.android.app.find")) { assertFalse(Repo.blocks(pkg)); assertFalse(pkg in Repo.alwaysOnApps()) }
    }

    @Test fun theIslandSaysThatALockWasASurprise() {
        fun locked(label: String, all: Boolean) = State(modes = listOf(Mode("m", "Hideaway", emptySet(), if (all) "HIDEAWAY" else "")), selected = "m", lockedAt = 1, reasons = listOf(Reason("r", label, 9, "m"))).islandNote
        assertEquals("A surprise lock. Enjoy the quiet. Calls still come through.", locked("Surprise lock", true))
        assertEquals("A surprise lock.", locked("Surprise lock", false))
        assertEquals("Enjoy the quiet. Calls still come through.", locked("Schedule", true))
        assertNull(locked("Schedule", false))
    }

    @Test fun aCodeCanBeSentToAComputerAndIsGoneAfterwards() {
        val send = QrCode.share(app, QrCode.make())
        val file = java.io.File(app.cacheDir, "code/${QrCode.FILE}")
        assertEquals("image/png", send.type); assertTrue(file.length() > 0)
        QrCode.forget(app); assertFalse(file.exists())
    }

    /** The share screen shows the code, so a lock that starts then closes it. */
    @Test fun aLockClosesTheShareScreen() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup()
        a.get().sendCode(QrCode.make()); a.pause()
        val shadow = shadowOf(app); while (shadow.nextStartedActivity != null) { /* the share screen itself */ }
        Repo.update { it.copy(lockedAt = SteadyClock.now(), reasons = listOf(Reason("manual", "By hand"))) }; shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(MainActivity::class.java.name, shadow.nextStartedActivity?.component?.className); assertFalse(java.io.File(app.cacheDir, "code").exists())
    }

    @Test fun aCodeCountsOnlyOnceScanned() {
        Repo.update { it.copy(keys = emptyList()) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val code = QrCode.make(); Repo.newCode = code
        fun scan(from: Screen, text: String) { a.screen = from; a.scan(); a.onCode(text); pass(1) }
        scan(Screen.HOME, code); assertFalse("printed but never scanned", Repo.state.value.locked); assertEquals(Screen.SCAN, a.screen)
        scan(Screen.QR, "SKERRY-OTHER"); assertTrue(Repo.state.value.keys.isEmpty())
        Repo.codeName = "Shed"
        scan(Screen.QR, code); assertEquals("named before it was made", "Shed", Repo.state.value.keys.single().name)
        assertTrue(Repo.state.value.keys.single().printed); assertNull(Repo.newCode); assertEquals("to print it again", code, Repo.codes.values.single())
        assertFalse("never in a setup file", code in Repo.state.value.toJson())
        scan(Screen.HOME, code); assertTrue("asks which mode and how long", a.pickMode); a.report(Repo.lockNow("w")); assertTrue(Repo.state.value.locked); assertEquals(Screen.HOME, a.screen)
        a.openCode(Repo.state.value.keys.single().id); assertEquals("never shown during a lock", Screen.HOME, a.screen)
        scan(Screen.HOME, "https://example.com"); assertTrue(Repo.state.value.locked); assertEquals("keeps looking", Screen.SCAN, a.screen)
        scan(Screen.HOME, code); assertFalse(Repo.state.value.locked); assertTrue(a.justUnlocked)
        a.openCode(Repo.state.value.keys.single().id); assertEquals(Screen.QR, a.screen); assertEquals(code, a.codeOnPage())
        Repo.edit { it.copy(keys = emptyList()) }; Repo.dropCodes(); assertTrue(Repo.codes.isEmpty())
    }
}
