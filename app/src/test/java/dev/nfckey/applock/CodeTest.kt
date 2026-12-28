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
class CodeTest {
    @Test fun anUnfinishedCodeWaitsUnderTagsAndLocksNothing() {
        Repo.agreed = true
        Settings.Secure.putString(RuntimeEnvironment.getApplication().contentResolver, "enabled_accessibility_services", "io.github.skerryapp.skerry/dev.nfckey.applock.BlockerService")
        Repo.welcomed = true; Repo.guide(false); Repo.carAsked = true
        Repo.update { State(modes = listOf(Mode("w", "Work", setOf("com.example.notes"))), selected = "w", drivingFilled = true, listeningFilled = true) }
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val main = shadowOf(android.os.Looper.getMainLooper())
        fun wait() = main.idleFor(Duration.ofSeconds(1))
        fun back(): Screen { wait(); a.onBackPressedDispatcher.onBackPressed(); wait(); return a.screen }
        // Made in 0.22, when the name came last.
        val code = QrCode.make(); Repo.newCode = code
        assertEquals("QR code", Repo.codeName)
        a.screen = Screen.KEYS; a.makeCode()
        a.scan(); assertEquals(Screen.QR, back()); assertEquals(Screen.KEYS, back()); assertEquals(Screen.SETTINGS, back())
        assertEquals("leaving keeps it", code, Repo.newCode)
        a.openCode(); a.finishLater(); assertEquals(Screen.KEYS, a.screen); assertEquals(code, Repo.newCode)
        a.openCode(); assertEquals(Screen.KEYS, back()); assertEquals(Screen.HOME, back().let { if (it == Screen.SETTINGS) back() else it })
        assertEquals("no locking without a key", Tap.NO_KEY, Repo.lockNow()); assertFalse(Repo.state.value.locked)
        // With a tag it can lock, and the unfinished code is no way out.
        Repo.update { it.copy(keys = listOf(Key("k", "Fridge", ""))) }; Repo.lockNow("w"); assertTrue(Repo.state.value.locked)
        a.screen = Screen.HOME; a.scan(); a.onCode(code); assertTrue(Repo.state.value.locked)
        a.screen = Screen.QR; Repo.update { it.unlock() }; wait(); a.openCode(); wait(); Repo.lockNow("w"); wait()
        assertEquals("never on screen during a lock", Screen.HOME, a.screen)
    }
}
