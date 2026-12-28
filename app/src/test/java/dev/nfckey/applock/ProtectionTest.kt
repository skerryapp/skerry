package dev.nfckey.applock

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Run with and without -Pstore=play: only there is it a choice whether this app can be stopped during a lock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProtectionTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val admin get() = shadowOf(app.getSystemService(DevicePolicyManager::class.java))

    @Before fun ready() {
        Repo.agreed = true; Repo.protectionAsked = false
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services", "${app.packageName}/dev.nfckey.applock.BlockerService")
        Repo.update { State(keys = listOf(Key("k", "Fridge", "")), modes = listOf(Mode("w", "Work", setOf("com.example.notes"))), selected = "w") }
    }

    /** Whether [pkg] is covered when it opens. */
    private fun covered(pkg: String): Boolean {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(pkg, "$pkg.Main")) // Only a full screen counts.
        val s = Robolectric.setupService(BlockerService::class.java)
        while (shadowOf(app).nextStartedActivity != null) Unit
        s.onAccessibilityEvent(AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply { packageName = pkg; className = "$pkg.Main" })
        return shadowOf(app).nextStartedActivity?.component?.className == BlockedActivity::class.java.name
    }

    @Test fun settingsStayOpenOnlyWhereYouChoseThat() {
        assertEquals(Tap.LOCKED, Repo.lockNow("w"))
        for (pkg in Cover.SETTINGS) assertEquals(pkg, !BuildConfig.PLAY, covered(pkg))
        admin.setActiveAdmin(ComponentName(app, LockAdmin::class.java))
        for (pkg in Cover.SETTINGS) assertTrue(pkg, covered(pkg))
    }

    @Test fun protectionNeverComesOffDuringALock() {
        admin.setActiveAdmin(ComponentName(app, LockAdmin::class.java))
        assertEquals(Tap.LOCKED, Repo.lockNow("w"))
        assertFalse(Repo.unprotect()); assertTrue(Repo.adminOn())
        Repo.update { it.unlock() }
        assertTrue(Repo.unprotect()); assertFalse(Repo.adminOn())
    }

    @Test fun aNoIsAskedOnlyOnce() {
        assumeTrue(BuildConfig.PLAY)
        assertFalse(Repo.protectionSettled())
        Repo.protectionAsked = true
        assertTrue(Repo.protectionSettled()); assertFalse(Repo.firm())
    }
}
