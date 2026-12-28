package dev.nfckey.applock

import android.provider.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** On its own, because it goes through the pages with the back button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConsentTest {
    @Test fun nothingIsBlockedUntilYouAgree() {
        val app = RuntimeEnvironment.getApplication()
        fun enable() = Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services", "${app.packageName}/dev.nfckey.applock.BlockerService")
        Repo.welcomed = true; Repo.guide(false); Repo.carAsked = true
        Repo.update { State(keys = listOf(Key("k", "Fridge", "")), modes = listOf(Mode("w", "Work", setOf("com.example.notes"))), selected = "w", drivingFilled = true, listeningFilled = true) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun wait() = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        fun opened() = shadowOf(app).nextStartedActivity?.action
        while (opened() != null) Unit

        a.openAccessibility(); wait(); assertTrue(a.consent); assertNull("not before you agree", opened())
        a.disagree(); wait(); assertFalse(a.consent); assertFalse(Repo.agreed); assertNull(opened())
        assertEquals(Tap.BLOCKER_OFF, Repo.lockNow()); assertFalse(Repo.state.value.locked)
        // Back is no agreement either.
        a.openAccessibility(); wait(); a.onBackPressedDispatcher.onBackPressed(); wait(); assertFalse(a.consent); assertFalse(Repo.agreed)
        // Switched on in Android's settings without having agreed here.
        enable(); assertFalse(Repo.blockerOn()); assertEquals(Tap.BLOCKER_OFF, Repo.lockNow())
        a.openAccessibility(); wait(); assertTrue("asked again", a.consent)
        a.agree(); wait(); assertTrue(Repo.blockerOn()); assertNull("it's on already", opened()); assertEquals(Tap.LOCKED, Repo.lockNow("w"))
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services", "")
        a.openAccessibility(); assertFalse(a.consent); assertEquals("shows what to tap first", Screen.SWITCH_ON, a.screen); assertNull(opened())
        a.showAccessibility(); assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened())
    }

    @Test fun onlyAnUpdateKeepsBlockingWithoutAsking() {
        val app = RuntimeEnvironment.getApplication(); val prefs = app.getSharedPreferences("app", 0)
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services", "${app.packageName}/dev.nfckey.applock.BlockerService")
        prefs.edit().clear().putBoolean("welcomed", true).putInt("news", 27).commit(); Repo.init(app); assertTrue(Repo.agreed)
        prefs.edit().clear().putInt("news", 28).commit(); Repo.init(app); assertFalse(Repo.agreed)
        prefs.edit().clear().commit(); Repo.init(app); assertFalse("a new install", Repo.agreed)
        Repo.welcomed = true; Repo.init(app); assertFalse("still the same install", Repo.agreed)
    }
}
