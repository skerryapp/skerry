package dev.nfckey.applock

import android.app.Notification
import android.content.Context
import android.os.Process
import android.service.notification.StatusBarNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MissedTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("missedTest", Context.MODE_PRIVATE)

    @Suppress("DEPRECATION")
    private fun posted(id: Int, written: Long, at: Long) =
        StatusBarNotification("com.chat", "com.chat", id, null, 1, 1, 0, Notification().apply { `when` = written }, Process.myUserHandle(), at)

    @Test fun oneThatComesBackAndIsHiddenAgainCountsOnce() {
        Missed.init(prefs)
        fun hide(n: StatusBarNotification) { ShadowSystemClock.advanceBy(Duration.ofSeconds(10)); Missed.add(n) }
        hide(posted(1, 100, 100)); hide(posted(2, 200, 200)); hide(posted(1, 100, 900))
        assertEquals(mapOf("com.chat" to 2), Missed.counts.value)
        hide(posted(1, 300, 1000)) // A new message in the same chat.
        assertEquals(mapOf("com.chat" to 3), Missed.counts.value)
    }

    @Test fun onlyWhatThisAppHidIsBroughtBack() {
        Hidden.init(prefs)
        val ours = posted(1, 1, 1)
        Hidden.add(ours); Hidden.init(prefs)
        assertTrue(Hidden.has(ours)); assertFalse(Hidden.endsSoon(ours)); assertFalse("snoozed by hand", Hidden.has(posted(2, 1, 1)))
        Hidden.woke(listOf(ours)); assertFalse(Hidden.has(ours))
    }
}
