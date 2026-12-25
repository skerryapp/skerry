package dev.nfckey.applock

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OutingTest {
    private val utc = ZoneId.of("UTC")
    private val monday = LocalDate.of(2026, 12, 21)
    private val all = DayOfWeek.entries.toSet()
    private fun at(time: String, day: LocalDate = monday) = LocalDateTime.parse("${day}T$time").toInstant(ZoneOffset.UTC).toEpochMilli()

    private val work = Schedule("w", all, 540, 1020, mode = "w")
    private val outing = Schedule("o", setOf(DayOfWeek.MONDAY), 600, 720, mode = "o", once = monday)
    private val base = State(
        keys = listOf(Key("k", "Fridge", "")), zone = "UTC", selected = "w", alwaysOn = setOf("alarm"),
        modes = listOf(Mode("w", "Work", setOf("mail")), Mode("o", "Outside", setOf("maps"), "OUTSIDE"), Mode("h", "Hideaway", suggestion = "HIDEAWAY")),
        driving = Mode(DRIVING, "Driving", setOf("satnav")), listening = Mode(LISTENING, "Headphones", setOf("music")),
    )
    private fun State.at(time: String, day: LocalDate = monday): State = reconcile(this@OutingTest.at(time, day), utc)

    @Test fun locksOnceAndIsThenGone() {
        use24Hour = true
        val s = base.copy(schedules = listOf(outing))
        assertEquals(s, State.fromJson(s.toJson()))
        assertFalse(s.at("09:59").locked)
        val on = State.fromJson(s.at("10:00").toJson())
        assertEquals("Locked in Outside mode until 12:00.", on.lockLine)
        assertTrue(on.isBlocked("mail")); assertFalse(on.isBlocked("maps")); assertFalse(on.isBlocked("alarm"))
        val after = on.at("12:00")
        assertFalse(after.locked); assertTrue(after.schedules.isEmpty())
        assertEquals("also if the phone was off all along", emptyList<Schedule>(), s.at("10:30", monday.plusDays(7)).schedules)
        assertFalse(s.copy(keys = emptyList()).at("10:30").locked)
        assertFalse(s.copy(autoOff = true).at("10:30").locked)
    }

    @Test fun takesThePlaceOfWorkWhichGoesOnAfterwards() {
        use24Hour = true
        val s = base.copy(schedules = listOf(work, outing)).at("09:00")
        assertEquals("Locked in Work mode until 17:00.", s.lockLine)
        val out = s.at("10:00")
        assertEquals("Locked in Outside mode until 12:00, then Work mode until 17:00.", out.lockLine)
        assertFalse(out.isBlocked("maps")); assertTrue(out.isBlocked("mail")); assertEquals(setOf("maps"), out.open)
        val back = out.at("12:00")
        assertEquals("Locked in Work mode until 17:00.", back.lockLine)
        assertFalse(back.isBlocked("mail")); assertTrue(back.isBlocked("maps"))
        assertEquals("one lock all along", at("09:00"), back.lockedAt)
    }

    @Test fun aSurpriseLockNeitherInterruptsNorShows() {
        use24Hour = true
        // Locks every minute of its hours, 9:30 to 13:30.
        val surprise = Schedule("h", all, 570, 810, 240, 240, 1, "h")
        val plain = base.copy(schedules = listOf(work, outing)); val with = plain.copy(schedules = plain.schedules + surprise)
        assertTrue(with.at("09:40").hideaway)
        val out = with.at("09:40").at("11:00")
        assertEquals(2, out.reasons.count { it.mode != "o" })
        assertEquals(plain.at("11:00").lockLine, out.lockLine)
        assertFalse(out.isBlocked("maps")); assertFalse(out.hideaway)
        assertTrue(out.at("12:00").hideaway)
    }

    @Test fun drivingComesFirstAndHeadphonesAdd() {
        use24Hour = true
        val s = base.copy(schedules = listOf(work, outing), cars = listOf(Car("C", "Car", DRIVING), Car("H", "Buds", LISTENING)))
        val drive = s.connect(setOf("C"), at("11:00"), utc).at("11:00")
        assertFalse(drive.isBlocked("satnav")); assertTrue(drive.isBlocked("maps")); assertEquals("Locked in Driving mode.", drive.lockLine)
        assertFalse(drive.connect(emptySet(), at("11:30"), utc).at("11:30").isBlocked("maps"))
        val buds = s.connect(setOf("H"), at("11:00"), utc).at("11:00")
        assertFalse(buds.isBlocked("music")); assertFalse(buds.isBlocked("maps")); assertTrue(buds.isBlocked("mail"))
        assertEquals("Locked in Outside mode until 12:00, with Headphones.", buds.lockLine)
    }

    @Test fun takesOverFromALockByHand() {
        use24Hour = true
        val s = base.copy(schedules = listOf(outing))
        assertEquals("Outside" to at("10:00"), s.nextFixed(at("08:00"), utc)?.let { (m, t) -> m.name to t })
        val hand = s.tryLock(true, at("08:00"), utc, "w").first.at("08:00")
        assertEquals("Locked in Work mode until 10:00, then Outside mode until 12:00.", hand.lockLine)
        assertEquals("Locked in Outside mode until 12:00.", hand.at("10:00").lockLine)
        assertFalse(hand.at("10:00").at("12:00").locked)
    }

    @Test fun aShortUnlockComesBackAndEndingItEarlyHolds() {
        use24Hour = true
        val on = base.copy(schedules = listOf(work, outing)).at("10:30")
        val open = on.tap("k", true, at("10:30"), utc).first
        assertFalse(open.at("10:40").locked)
        assertEquals("Locked in Outside mode until 12:00, then Work mode until 17:00.", open.at("10:45").lockLine)
        val ended = open.chooseUnlock(null).at("10:31")
        assertFalse(ended.at("11:59").locked); assertFalse(ended.at("12:01").locked)
        assertEquals(listOf("Outside"), ended.byHand(at("11:00"), utc).first.map { it.name })
        // Unlocked for 15 minutes just before it starts: that time is kept, then the outing begins.
        val before = base.copy(schedules = listOf(work, outing)).at("09:50").tap("k", true, at("09:50"), utc).first
        assertFalse(before.at("10:04").locked); assertFalse(before.at("10:05").isBlocked("maps"))
    }

    @Test fun plansCanBeFarAheadPausedModesDontStopThemAndTwoCantOverlap() {
        val far = outing.copy(once = monday.plusDays(40))
        val s = base.copy(schedules = listOf(far))
        assertEquals(at("10:00", monday.plusDays(40)), s.nextFixed(at("08:00"), utc)?.second)
        val outside = s.mode("o")
        assertEquals(s, s.pauseMode(outside, at("08:00", monday.plusDays(41)), at("08:00"), utc))
        assertTrue(s.at("10:00", monday.plusDays(40)).locked)
        assertTrue(base.copy(schedules = listOf(work)).clashes(outing).isEmpty()); assertTrue(s.copy(schedules = listOf(outing)).clashes(work).isEmpty())
        val plan = base.copy(schedules = listOf(outing))
        assertEquals(1, plan.clashes(outing.copy(id = "p", from = 700, to = 800)).size)
        assertTrue(plan.clashes(outing.copy(id = "p", from = 720, to = 800)).isEmpty())
        assertTrue(plan.clashes(outing.copy(id = "p", once = monday.plusDays(7))).isEmpty())
        // One that starts the evening before runs into it.
        assertEquals(1, plan.clashes(outing.copy(id = "p", once = monday.minusDays(1), from = 1200, to = 660)).size)
        assertTrue(plan.deleteMode("o").schedules.isEmpty())
    }

    @Test fun oneThatIsOnAlreadyAsksFirst() {
        val s = base.copy(schedules = listOf(work)).at("11:00").tap("k", true, at("11:00"), utc).first.chooseUnlock(null)
        val planned = s.saveSchedule(outing, at("11:01"), utc).at("11:01")
        assertFalse(planned.locked)
        val started = planned.startReady(at("11:02"), utc)
        assertEquals(listOf("o"), started.reasons.map { it.mode })
        assertFalse("Work was ended by hand, so it stays off", started.at("12:00").locked)
    }
}
