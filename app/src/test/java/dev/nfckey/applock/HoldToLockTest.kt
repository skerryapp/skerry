package dev.nfckey.applock

import android.content.ComponentName
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Alone in its class, and so in its process: Compose's hold timer does not survive Robolectric's reset between tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HoldToLockTest {
    @Test fun holdingTheLockIconLocksWithoutTheKey() {
        Repo.welcomed = true
        Repo.update { State(keys = listOf(Key("k", "Key 1", "")), modes = listOf(Mode(FIRST_MODE, "Everyday", allowed = setOf("before")))) }
        val app = RuntimeEnvironment.getApplication()
        Repo.agreed = true
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services",
            ComponentName(app, BlockerService::class.java).flattenToString())
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val view = a.window.decorView
        val main = shadowOf(Looper.getMainLooper())
        fun touch(holdMs: Long) {
            val x = view.width / 2f; val y = 130 * a.resources.displayMetrics.density
            val t = SystemClock.uptimeMillis()
            view.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
            // Compose times a hold on the real clock, in more than one step.
            repeat((holdMs / 20).toInt()) { Thread.sleep(20); main.idleFor(Duration.ofMillis(20)) }
            view.dispatchTouchEvent(MotionEvent.obtain(t, t + holdMs, MotionEvent.ACTION_UP, x, y, 0))
            main.idleFor(Duration.ofMillis(500))
        }
        main.idleFor(Duration.ofSeconds(1))
        touch(80); assertFalse("a quick touch only shows the hint", Repo.state.value.locked)
        assertNotNull(a.message)
        touch(1000); assertTrue(Repo.state.value.locked)
        touch(1000); assertTrue("holding never unlocks", Repo.state.value.locked)
    }
}
