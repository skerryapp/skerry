package dev.nfckey.applock

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** On its own, because it goes through the pages with the back button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirstTagTest {
    @Test fun gettingATagLeadsBackToWhereYouWere() {
        Repo.welcomed = true; Repo.guide(true)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun wait() = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        fun back() { a.onBackPressedDispatcher.onBackPressed(); wait() }
        a.findTag(); wait(); assertEquals(Screen.FIND_TAG, a.screen); back(); assertEquals(Screen.HOME, a.screen)
        a.startPairing(); wait(); a.findTag(); wait(); back(); assertEquals(Screen.PAIR, a.screen)
        back(); assertEquals("the setup", Screen.HOME, a.screen)
        a.findTag(); wait(); a.makeCode(); wait(); back(); assertEquals("the setup", Screen.HOME, a.screen)
        Repo.guide(false); a.startPairing(); wait(); back(); assertEquals(Screen.KEYS, a.screen)
    }
}
