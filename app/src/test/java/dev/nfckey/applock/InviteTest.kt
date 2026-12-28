package dev.nfckey.applock

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InviteTest {
    private val london = ZoneId.of("Europe/London"); private val kolkata = ZoneId.of("Asia/Kolkata")
    private val saturday = LocalDate.of(2026, 12, 26)
    private val now = Instant.parse("2026-12-25T12:00:00Z").toEpochMilli()
    private val walk = Schedule("o", setOf(DayOfWeek.SATURDAY), 600, 720, mode = "o", once = saturday)

    @Test fun carriesTheSameMomentToAnotherTimeZone() {
        val code = Invite.code(walk, london)
        assertEquals("1.${(Instant.parse("2026-12-26T10:00:00Z").epochSecond / 60).toString(36)}.120", code)
        val same = Invite.read(code, now, london, "o")!!
        assertEquals(walk, same.copy(id = "o"))
        val there = Invite.read(code, now, kolkata, "w")!!
        assertEquals(15 * 60 + 30 to 17 * 60 + 30, there.from to there.to); assertEquals(saturday, there.once); assertEquals("w", there.mode)
        val night = walk.copy(from = 1320, to = 420)
        assertEquals(night, Invite.read(Invite.code(night, london), now, london, "o")!!.copy(id = "o"))
    }

    @Test fun turnsDownAnythingElse() {
        val start = Instant.parse("2026-12-26T10:00:00Z").epochSecond / 60
        fun code(from: Long, minutes: Any) = "1.${from.toString(36)}.$minutes"
        assertNotNull(Invite.read(code(start, 120), now, london))
        assertNotNull("on already", Invite.read(code(now / 60_000 - 30, 60), now, london))
        val bad = listOf(
            null, "", "1", "1..", "2.${start.toString(36)}.120", code(start, 4), code(start, 1440), code(start, 99999), code(start, 0), code(start, -5), code(start, "120.x"), code(start, "120 "),
            code(now / 60_000 - 60, 60), code(start + 400L * 24 * 60, 60), "1.zzzzzzzz.60", "1.zzzzzzzzzzzzzzzzzzzz.60", "1.-5.60", "1.${start.toString(36).uppercase()}.120x", "https://example.com",
        )
        bad.forEach { assertNull("$it", Invite.read(it, now, london)) }
    }

    @Test fun holdsTheTimeAndNothingElse() {
        val text = Invite.text(walk, london)
        assertTrue(text.endsWith(Invite.PAGE + "#" + Invite.code(walk, london)))
        fun open(link: String) = Invite.from(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
        assertEquals("1.abc.60", open("skerry://together/1.abc.60")); assertEquals("1.abc.60", open(Invite.PAGE + "#1.abc.60")); assertEquals("", open(Invite.PAGE))
        assertNull(Invite.from(Intent(Intent.ACTION_MAIN)))
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private fun phone(vararg modes: Mode): State {
        Repo.welcomed = true; Repo.guide(false); Repo.readNews(); Repo.invited(null)
        Repo.agreed = true
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services", "io.github.skerryapp.skerry/dev.nfckey.applock.BlockerService")
        return State(keys = listOf(Key("k", "Fridge", "")), modes = modes.toList().ifEmpty { State().modes }, selected = modes.firstOrNull()?.id ?: FIRST_MODE).also { s -> Repo.update { s } }
    }
    private fun today() = Instant.ofEpochMilli(SteadyClock.now()).atZone(Repo.zone()).toLocalDate()
    private fun link(): String { val t = today().plusDays(2); return "skerry://together/" + Invite.code(walk.copy(once = t), Repo.zone()) }
    private fun open(link: String) = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_VIEW, Uri.parse(link))).setup().get()
    private val work = Mode("w", "Work", setOf("m")); private val outside = Mode("o", "Outside", setOf("maps"), "OUTSIDE")

    @Test fun nothingIsPlannedUntilItIsSaved() {
        phone(work, outside)
        val a = open(link())
        assertEquals(Screen.EDIT_SCHEDULE, a.screen); assertTrue(a.invited); assertEquals("Outside first", "o", a.editing!!.mode)
        assertTrue(Repo.state.value.schedules.isEmpty()); assertNotNull(Repo.invite)
        a.leaveTimes(); assertTrue("asks", a.askTimes); a.closeEditor()
        assertTrue(Repo.state.value.schedules.isEmpty()); assertNull("answered", Repo.invite); assertEquals(Screen.HOME, a.screen)
        a.onNewIntentForTest(link())
        a.editing = a.editing!!.copy(mode = "w"); a.saveTimes()
        assertEquals("w", Repo.state.value.schedules.single().mode); assertNull(Repo.invite); assertFalse(a.invited)
    }

    @Test fun waitsWhileLocked() {
        phone(work); Repo.lockNow("w"); assertTrue(Repo.state.value.locked)
        val a = open(link())
        assertEquals(Screen.HOME, a.screen); assertNotNull(Repo.invite); assertTrue(Repo.state.value.locked); assertTrue(Repo.state.value.schedules.isEmpty())
        phone(); val b = open(link())
        assertEquals("Simple Phone is always there", Screen.EDIT_SCHEDULE, b.screen); assertNotNull(Repo.invite)
        phone(work); val c = open("skerry://together/nonsense")
        assertEquals(Screen.HOME, c.screen); assertNull(Repo.invite); assertNotNull(c.message)
    }

    @Test fun sendingSavesThePlanFirst() {
        phone(work);
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.editSchedule(Repo.state.value.newOuting("w", today())); a.sendInvite()
        val plan = Repo.state.value.schedules.single()
        val sent = shadowOf(a).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Invite.text(plan, Repo.zone()), sent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(Repo.state.value, State.fromJson(Repo.state.value.toJson()))
        a.editSchedule(plan); a.editing = plan.copy(to = plan.from); a.sendInvite()
        assertTrue("impossible times aren't sent", a.askTimes); assertNull(shadowOf(a).nextStartedActivity)
    }

    private fun MainActivity.onNewIntentForTest(link: String) = shadowOf(this).run { MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }.invoke(this@onNewIntentForTest, Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
}
