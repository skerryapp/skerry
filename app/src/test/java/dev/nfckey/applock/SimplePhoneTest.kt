package dev.nfckey.applock

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SimplePhoneTest {
    private val utc = ZoneOffset.UTC
    private fun at(t: String) = LocalDateTime.parse(t).toInstant(utc).toEpochMilli()
    private val sleep = Suggestion.SLEEP.schedule("s")
    private val base = State(keys = listOf(Key("k", "Tag 1", "")), alwaysOn = setOf("texts"), zone = "Z").orSimple()
    private fun surprise(mode: String) = Suggestion.HIDEAWAY.schedule(mode)
    /** Around the clock, as a test version of 0.32 could make it. */
    private fun allTheTime(mode: String) = Schedule("always", DayOfWeek.entries.toSet(), 0, 0, mode = mode)
    private val both = base.copy(modes = base.modes + Mode("s", "Sleep", setOf("book"), Suggestion.SLEEP.name), schedules = listOf(allTheTime(FIRST_MODE), sleep))

    @Before fun clock() { use24Hour = true }

    @Test fun itIsThereFromTheStartAndComesBack() {
        assertEquals("Daytime", base.modes.single().name); assertTrue(base.modes.single().filled); assertTrue(base.modes.single().isSimple)
        assertEquals(base, base.orSimple()); assertEquals("Daytime", base.deleteMode(FIRST_MODE).orSimple().modes.single().name)
        assertEquals(both, State.fromJson(both.toJson()))
        assertEquals("no other presets", listOf(Suggestion.SLEEP), base.suggestions()); assertTrue(both.suggestions().isEmpty())
    }

    @Test fun theOnlySimplePhoneStays() {
        assertTrue(base.onlySimple(base.modes.single())); assertFalse(both.onlySimple(both.modes[0]))
        val work = base.copy(modes = listOf(Mode("w", "Work"))); assertFalse(work.onlySimple(work.modes.single()))
    }

    @Test fun allTheTimeGivesWayToOtherModes() {
        assertTrue("no overlap to complain about", both.copy(schedules = listOf(sleep)).clashes(allTheTime(FIRST_MODE)).isEmpty())
        val noon = both.reconcile(at("2026-12-21T12:00"), utc)
        assertTrue(noon.locked); assertTrue(noon.isBlocked("book")); assertTrue(noon.lockedIn == listOf("Daytime"))
        assertEquals("Locked in Daytime mode, then Sleep mode at 22:00.", noon.lockLine)
        val night = noon.reconcile(at("2026-12-21T22:00"), utc)
        assertFalse("only Sleep counts", night.isBlocked("book")); assertEquals(listOf("Sleep"), night.lockedIn)
        assertEquals("Locked in Sleep mode until 08:00, then Daytime mode.", night.lockLine)
        val morning = night.reconcile(at("2026-12-22T08:00"), utc)
        assertTrue(morning.locked); assertTrue(morning.isBlocked("book"))
    }

    @Test fun yourWakingHoursMakeRoomForTheRest() {
        val work = Suggestion.WORK.schedule("w")
        val day = base.copy(modes = both.modes + Mode("w", "Work", setOf("mail")), schedules = listOf(Suggestion.SIMPLE.schedule(FIRST_MODE).copy(days = DayOfWeek.entries.toSet(), from = 8 * 60, to = 22 * 60), sleep, work))
        assertNull(day.problem(day.schedules[0])); assertNull(day.problem(work)); assertNotNull("not twice itself", day.problem(day.schedules[0].copy(id = "2")))
        fun line(t: String, s: State = day) = s.reconcile(at("2026-12-21T$t"), utc).lockLine
        assertEquals("Locked in Daytime mode, then Work mode at 09:00.", line("08:30"))
        assertEquals("Locked in Work mode until 17:00, then Daytime mode until 22:00.", line("10:00"))
        assertEquals("Locked in Daytime mode until 22:00, then Sleep mode until 08:00.", line("17:00")); assertEquals("Locked in Sleep mode until 08:00, then Daytime mode until 09:00.", line("23:00"))
        assertEquals("not past the next mode", "Locked in Work mode until 17:00, then Daytime mode until 22:00.", line("10:00", day.copy(schedules = listOf(day.schedules[0].copy(to = 23 * 60), sleep, work))))
        val ten = day.reconcile(at("2026-12-21T10:00"), utc)
        assertFalse("Work's own apps", ten.isBlocked("mail")); assertTrue(ten.reconcile(at("2026-12-21T17:00"), utc).isBlocked("mail"))
        // Ended early, the day is yours. Going back brings both back.
        val ended = ten.unlockForNow(at("2026-12-21T10:00")).chooseUnlock(null)
        assertFalse(ended.reconcile(at("2026-12-21T18:00"), utc).locked); assertTrue(ended.reconcile(at("2026-12-21T22:00"), utc).locked)
        assertEquals("Back to my schedule, until 22:00", lockWord(ended, at("2026-12-21T11:00"), utc))
        assertTrue(ended.tryLock(true, at("2026-12-21T11:00"), utc).first.reconcile(at("2026-12-21T18:00"), utc).lockedIn == listOf("Daytime"))
        // A lock by hand in another mode goes first, and doesn't end when Daytime starts.
        val own = base.copy(modes = day.modes, schedules = listOf(day.schedules[0])).tryLock(true, at("2026-12-21T07:30"), utc, "w", at("2026-12-21T12:00")).first.reconcile(at("2026-12-21T08:00"), utc)
        assertEquals("Locked in Work mode until 12:00, then Daytime mode until 22:00.", own.lockLine); assertFalse(own.isBlocked("mail"))
        assertEquals("Locked in Daytime mode until 22:00.", own.reconcile(at("2026-12-21T12:00"), utc).lockLine)
        // A surprise in the same mode doesn't show.
        val noon = at("2026-12-21T08:10"); val quiet = day.reconcile(noon, utc)
        assertEquals(quiet.lockLine, quiet.copy(reasons = quiet.reasons + Reason("r", "Surprise lock", noon + 60_000, FIRST_MODE)).lockLine)
    }

    @Test fun endedEarlyItIsBackAtMidnight() {
        val now = at("2026-12-21T12:00")
        val alone = both.copy(schedules = listOf(allTheTime(FIRST_MODE)))
        val open = alone.reconcile(now, utc).unlockForNow(now)
        assertTrue("again after a break", open.reconcile(now + DEFAULT_UNLOCK * 60_000L, utc).locked)
        val ended = open.chooseUnlock(null)
        assertFalse(ended.reconcile(at("2026-12-21T23:59"), utc).locked); assertTrue(ended.reconcile(at("2026-12-22T00:00"), utc).locked)
        // And by hand sooner.
        val (again, tap) = ended.tryLock(true, at("2026-12-21T15:00"), utc)
        assertEquals(Tap.LOCKED, tap); assertEquals("Locked in Daytime mode.", again.lockLine)
        assertTrue(again.reconcile(at("2026-12-22T03:00"), utc).locked)
    }

    @Test fun aLockByHandEndsWhenYouChose() {
        val now = at("2026-12-21T18:00"); val end = at("2026-12-21T19:00")
        val none = both.copy(schedules = listOf(sleep))
        assertEquals("asks first", Tap.PICK_MODE, none.tap("k", true, now, utc).second)
        val hour = none.tryLock(true, now, utc, FIRST_MODE, end).first
        assertEquals("Locked in Daytime mode until 19:00.", hour.lockLine)
        assertTrue(hour.reconcile(end - 1, utc).locked); assertFalse(hour.reconcile(end, utc).locked)
        // A mode with set times comes first, for good.
        val long = none.tryLock(true, now, utc, FIRST_MODE, at("2026-12-22T01:00")).first.reconcile(now, utc)
        assertEquals("Locked in Daytime mode until 22:00, then Sleep mode until 08:00.", long.lockLine)
        assertEquals("Locked in Sleep mode until 08:00.", long.reconcile(at("2026-12-21T22:00"), utc).lockLine)
        assertEquals("Locked in Daytime mode until you unlock.", none.copy(schedules = emptyList()).tryLock(true, now, utc, FIRST_MODE).first.lockLine)
        // A break doesn't move the end.
        val back = hour.unlockForNow(now + 60_000).reconcile(now + 60_000 + DEFAULT_UNLOCK * 60_000L, utc)
        assertEquals(end, back.reasons.single().until)
    }

    @Test fun anEndThatCouldBeTodaySaysTheDay() {
        val now = at("2026-12-20T17:46")
        val s = base.copy(modes = base.modes + Mode("w", "Work"), schedules = listOf(Suggestion.WORK.schedule("w"))).tryLock(true, now, utc, "w").first.reconcile(now, utc)
        assertTrue(s.lockLine, s.lockLine.contains("tomorrow") || s.lockLine.contains("Monday") || s.lockLine.contains("Mon"))
    }

    @Test fun aSurpriseOnTopOfYourOwnLockKeepsWhatComesAfter() {
        val now = at("2026-12-21T18:00")
        val s = both.copy(schedules = listOf(sleep)).tryLock(true, now, utc, FIRST_MODE).first
        val r = s.copy(modes = s.modes + Mode("h", "Hideaway", suggestion = "HIDEAWAY")).let { it.copy(reasons = it.reasons + Reason("r", "Surprise lock", now + 60_000, "h")) }
        assertTrue(r.lockLine, r.lockLine.startsWith("Locked in Hideaway mode until 18:01"))
        assertNull("yours is no surprise", s.islandNote)
    }

    @Test fun offersTheSameTimeEveryDay() {
        val now = at("2026-12-21T18:02"); val simple = base.modes.single()
        base.habit(simple, 60, now, utc)!!.let { assertEquals(18 * 60 to 19 * 60, it.from to it.to); assertEquals(7, it.days.size) }
        assertNull("has times already", both.habit(both.modes[0], 60, now, utc)); assertNull("in Sleep's way", base.copy(modes = both.modes + Mode("w", "Work"), schedules = listOf(sleep)).run { habit(modes.last(), 300, now, utc) }); assertNotNull("Daytime gives way", base.copy(modes = both.modes, schedules = listOf(sleep)).habit(simple, 300, now, utc))
        assertEquals(listOf("15 min", "1 hour", "2 hours", "1 h 15 min"), listOf(15, 60, 120, 75).map(::lengthLabel))
    }

    @Test fun twoTimesMakeADayAndANight() {
        val noon = at("2026-12-21T12:00")
        val s = base.dayAndNight(7 * 60, 23 * 60, noon, utc)
        assertEquals(listOf("Daytime", "Sleep"), s.modes.map { it.name }); assertEquals(listOf(420 to 1380, 1380 to 420), s.schedules.map { it.from to it.to })
        assertFalse("asks before the first lock", s.reconcile(noon, utc).locked)
        assertEquals("Locked in Sleep mode until 07:00, then Daytime mode until 23:00.", s.reconcile(at("2026-12-21T23:30"), utc).lockLine); assertEquals("Locked in Daytime mode until 23:00, then Sleep mode until 07:00.", s.reconcile(at("2026-12-22T07:00"), utc).lockLine)
        assertEquals("again changes them", listOf(480 to 1320, 1320 to 480), s.dayAndNight(480, 1320, noon, utc).schedules.map { it.from to it.to })
        assertEquals(2, s.dayAndNight(480, 1320, noon, utc).modes.size)
    }

    @Test fun nightIsQuietAndGrayButTheDayIsNot() {
        val s = both.copy(nightCalls = Callers.CONTACTS).run { copy(modes = modes.map { if (it.isSleep) it.copy(quiet = true, gray = true) else it }) }
        assertEquals(s, State.fromJson(s.toJson())); assertFalse("off by itself", State.fromJson(org.json.JSONObject(base.toJson()).apply { remove("nightCalls") }.toString()).modes.any { it.quiet })
        assertFalse(s.reconcile(at("2026-12-21T12:00"), utc).grayNow)
        val night = s.reconcile(at("2026-12-21T23:00"), utc); assertTrue(night.grayNow); assertTrue(night.quietNow(at("2026-12-21T23:00"), utc))
        val pause = night.unlockForNow(at("2026-12-21T23:00")); assertFalse(pause.grayNow); assertTrue("still quiet", pause.quietNow(at("2026-12-21T23:01"), utc))
        for (who in Callers.entries) Night.policy(who).run {
            val yes = android.service.notification.ZenPolicy.STATE_ALLOW; val no = android.service.notification.ZenPolicy.STATE_DISALLOW
            assertEquals(yes, priorityCategoryAlarms); assertEquals(yes, priorityCategoryMedia); assertEquals(no, priorityCategoryMessages)
            assertEquals(who.people, priorityCallSenders); assertEquals(if (who == Callers.NOBODY) no else yes, priorityCategoryRepeatCallers)
        }
    }

    @Test fun aReportNamesNothingYouTypedOrUse() {
        val now = at("2026-12-21T18:00")
        val s = both.copy(modes = both.modes + Mode("o", "Dr. Miller", setOf("com.secret"), OWN), alwaysOn = setOf("com.private"), pauseApps = setOf("com.secret"), schedules = both.schedules + surprise("o"),
            cars = listOf(Car("AA:BB", "Our car", DRIVING)), connected = setOf("AA:BB"), keys = listOf(Key("tagid", "Fridge", "")))
        val events = listOf("$now,Locked: Locked by you,Dr. Miller", "$now,Break until ${now + 60_000},Old name\tSleep", "5,Locked: Locked by you,Sleep", "nonsense")
        val pauses = listOf("$now,com.secret,Shown", "$now,com.secret,Not now")
        fun report(names: Boolean) = Report.setup(s.reconcile(now, utc), Report.Names(s, names) { "Name of $it" }, events, pauses, now, utc).joinToString("\n") { (t, l) -> "$t\n" + l.joinToString("\n") }
        report(false).let { r ->
            for (private in listOf("Miller", "secret", "private", "Our car", "AA:BB", "Fridge", "tagid", "Old name")) assertFalse(private, private in r)
            for (part in listOf("Own mode 1", "Sleep", "Daytime", "App 1: Not now", "Break until 21 Dec 18:01:00", "An earlier mode")) assertTrue("$part in\n$r", part in r)
            assertFalse("too old", "1 Jan" in r)
        }
        report(true).let { r -> assertTrue("Dr. Miller" in r); assertTrue("Name of com.secret" in r); assertFalse("Our car" in r); assertFalse("tagid" in r) }
    }

    @Test fun everyLockAndBreakIsWrittenDown() {
        val now = at("2026-12-21T18:00")
        val locked = base.tryLock(true, now, utc, FIRST_MODE, now + 3_600_000).first
        assertEquals("$now,Locked: Locked by you,Daytime", lockEvent(base, locked, now)); assertNull(lockEvent(locked, locked, now))
        val pause = locked.unlockForNow(now); assertEquals("$now,Break,Daytime", lockEvent(locked, pause, now))
        assertTrue(lockEvent(pause, pause.chooseUnlock(null), now)!!.startsWith("$now,Ended early,"))
    }

    @Test fun anAccidentalLimitCanBeUndone() {
        val now = at("2026-12-21T18:00"); val s = base.setLimit("fun", 30, now, utc)
        assertTrue(s.setLimit("fun", 0, now + 60_000, utc).limits.isEmpty()); assertEquals(30, s.setLimit("fun", 0, now + 6 * 60_000, utc).limitFor("fun", now + 6 * 60_000))
    }

    @Test fun simpleTimesFitTogether() {
        for (s in listOf(allTheTime(FIRST_MODE), surprise(FIRST_MODE), Suggestion.SIMPLE.schedule(FIRST_MODE))) assertNull(base.problem(s))
        assertEquals(DayOfWeek.entries.toSet(), allTheTime(FIRST_MODE).days); assertEquals("All the time", allTheTime(FIRST_MODE).title())
    }

    @Test fun theDayTakesItsNewNameButYoursStays() {
        fun loaded(vararg modes: Mode) = State.fromJson(State(modes = modes.toList()).toJson()).modes.map { it.name }
        val old = Mode("a", "Simple Phone", suggestion = Suggestion.SIMPLE.name)
        assertEquals(listOf("Daytime"), loaded(old)); assertEquals(listOf("My day"), loaded(old.copy(name = "My day")))
        assertEquals("never two of the same name", listOf("Simple Phone", "Daytime"), loaded(old, Mode("b", "Daytime", suggestion = OWN)))
    }

    @Test fun aNewBedtimeAlsoEndsTheDay() {
        val now = at("2026-12-21T12:00")
        val s = base.dayAndNight(420, 1380, now, utc)
        fun hours(x: State) = x.schedules.map { it.from to it.to }
        val later = s.changeTimes(s.schedules[1].copy(from = 1410, to = 450), now, utc)
        assertEquals(listOf(450 to 1410, 1410 to 450), hours(later))
        val short = s.changeTimes(s.schedules[0].copy(from = 600, to = 900), now, utc)
        assertEquals("the day alone", listOf(600 to 900, 1380 to 420), hours(short))
        assertEquals("a day you shortened stays short", listOf(600 to 900, 1410 to 420), hours(short.changeTimes(short.schedules[1].copy(from = 1410), now, utc)))
        assertTrue(s.hasDayAndNight); assertFalse(base.hasDayAndNight)
    }

    @Test fun aBreakSaysWhatComesAfterIt() {
        val s = base.withDayAndNight().dayAndNight(8 * 60, 22 * 60, at("2026-12-20T12:00"), utc)
        fun says(from: String, state: State = s) = at("2026-12-21T$from").let { state.reconcile(it, utc).unlockForNow(it).chooseUnlock(15).relockLines(it, utc).replace(Regex("again at [0-9:]+"), "again") }
        assertEquals("Locks again.\nDaytime until 22:00,\nthen Sleep until 08:00.", says("14:25"))
        assertEquals("the day ends during the break", "Locks again.\nSleep until 08:00,\nthen Daytime until 22:00.", says("21:50"))
        val chance = s.copy(schedules = s.schedules + surprise(FIRST_MODE).copy(id = "r", days = DayOfWeek.entries.toSet(), from = 8 * 60, to = 21 * 60, total = 600, longest = 200))
        // Over before the day is: one that outlasts it is on the screen already.
        for (seed in 1L..20L) for (h in 9..19) assertEquals("no surprise is given away", says("%02d:00".format(h)), says("%02d:00".format(h), chance.copy(schedules = chance.schedules.map { if (it.id == "r") it.copy(seed = seed) else it })))
    }

    @Test fun hoursInTheWaySayWhatFits() {
        val s = base.withDayAndNight().dayAndNight(8 * 60, 22 * 60, at("2026-12-20T12:00"), utc).let { it.copy(modes = it.modes + Mode("w", "Family time")) }
        fun says(from: Int, to: Int) = s.problem(Schedule("n", setOf(DayOfWeek.SATURDAY), from * 60, to * 60, mode = "w"))
        assertNull(says(9, 12))
        assertEquals("Sleep mode is on until 08:00. Start at 08:00 or later, or change Sleep mode first.", says(7, 12)?.replace('\u00a0', ' ')?.replace("\u2060", ""))
        assertEquals("Sleep mode starts at 22:00. End by then, or change Sleep mode first.", says(18, 23)?.replace('\u00a0', ' ')?.replace("\u2060", ""))
        assertTrue(says(23, 5)!!.contains("Pick other hours"))
    }

    /** At 9:35 for an hour, and Daytime starts at 10:00. */
    @Test fun aLockThatRunsIntoAModeSaysWhenItReallyEnds() {
        fun hours(up: Int, bed: Int, from: Int, to: Int) = base.dayAndNight(Suggestion.SIMPLE.schedule("").copy(from = up, to = bed), Suggestion.SLEEP.schedule("").copy(from = from, to = to), at("2026-12-20T12:00"), utc)
        val s = hours(600, 960, 1320, 480); val now = at("2026-12-21T09:35")
        assertEquals("Daytime mode starts at 10:00, so your phone stays locked until 16:00.", s.runsInto(FIRST_MODE, 60, now, utc))
        assertNull("over before", s.runsInto(FIRST_MODE, 15, now, utc))
        assertEquals("it does", at("2026-12-21T16:00"), s.tryLock(true, now, utc, FIRST_MODE, now + 3_600_000).first.reconcile(now + 3_600_000, utc).reasons.single().until)
        assertEquals("straight on into the next", "Sleep mode starts at 22:00, so your phone stays locked until tomorrow at 08:00.", s.runsInto(FIRST_MODE, 60, at("2026-12-21T21:30"), utc))
        assertNotNull("Daytime right after Sleep", hours(480, 1320, 1320, 480).runsInto(FIRST_MODE, 60, at("2026-12-20T21:30"), utc))
        val secret = s.copy(schedules = s.schedules + surprise(FIRST_MODE).copy(id = "r", days = DayOfWeek.entries.toSet(), from = 0, to = 1439, total = 700, longest = 300))
        assertNull("no surprise is given away", secret.runsInto(FIRST_MODE, 15, now, utc)); assertEquals(s.runsInto(FIRST_MODE, 60, now, utc), secret.runsInto(FIRST_MODE, 60, now, utc))
    }

    @Test fun theSetupTakesDaysAndHoursOfBoth() {
        val now = at("2026-12-21T12:00")
        val day = Suggestion.SIMPLE.schedule(""); val night = Suggestion.SLEEP.schedule("")
        assertEquals(9 * 60 to 17 * 60, day.from to day.to); assertEquals(5, day.days.size); assertEquals(7, night.days.size)
        val s = base.dayAndNight(day, night, now, utc)
        assertTrue(s.hasDayAndNight); assertTrue(s.reconcile(at("2026-12-26T12:00"), utc).reasons.isEmpty()); assertTrue(s.modes.first { it.isSleep }.quiet)
        val only = s.dayAndNight(null, night, now, utc)
        assertEquals("only at night", 1, only.schedules.size); assertEquals(2, only.modes.size); assertTrue(only.hasDayAndNight)
        val own = Schedule("o", setOf(DayOfWeek.MONDAY), 600, 660, mode = "w")
        assertTrue("other modes keep theirs", own in s.copy(modes = s.modes + Mode("w", "Work"), schedules = s.schedules + own).dayAndNight(day, night, now, utc).schedules)
    }
}

/** Every day, from getting up to going to bed and back. */
fun State.dayAndNight(up: Int, bed: Int, now: Long, zone: java.time.ZoneId) = dayAndNight(Suggestion.SIMPLE.schedule("").copy(days = DayOfWeek.entries.toSet(), from = up, to = bed), Suggestion.SLEEP.schedule("").copy(from = bed, to = up), now, zone)
