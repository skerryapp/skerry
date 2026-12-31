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
@Config(application = android.app.Application::class, sdk = [35])
class CoreTest {
    private val base = State(keys = listOf(Key("k", "Tag 1", "")), modes = listOf(Mode(FIRST_MODE, "Everyday", allowed = setOf("c.d"))))
    private fun State.edit(change: (Mode) -> Mode) = editMode(FIRST_MODE, change)

    @Test fun keyLocksThenUnlocks() {
        assertEquals("asks which mode, and for how long", base to Tap.PICK_MODE, base.tap("k", true, 5))
        val (locked, r1) = base.tryLock(true, 5, mode = FIRST_MODE)
        assertEquals(Tap.LOCKED, r1); assertTrue(locked.isBlocked("a.b")); assertFalse(locked.isBlocked("c.d"))
        val (open, r2) = locked.tap("k", true, 9)
        assertEquals(Tap.UNLOCKED, r2); assertFalse(open.isBlocked("a.b"))
    }

    @Test fun strangerTagDoesNothing() = assertEquals(base.lock(1) to Tap.UNKNOWN_KEY, base.lock(1).tap("x", true, 2))

    @Test fun wontPretendToLock() {
        assertEquals(Tap.BLOCKER_OFF, base.tap("k", false, 1).second)
        assertEquals(Tap.NO_APPS, base.edit { it.copy(draft = true) }.tap("k", true, 1).second)
        assertEquals("still unlocks", Tap.UNLOCKED, base.lock(1).tap("k", false, 2).second)
    }

    @Test fun emergencyRunsOutThenRefills() {
        var s = base
        repeat(EMERGENCY_PER_MONTH) { s = s.lock(1).emergencyUnlock("2026-12"); assertFalse(s.locked) }
        s = s.lock(1).emergencyUnlock("2026-12")
        assertTrue(s.locked)
        assertFalse(s.emergencyUnlock("2027-01").locked)
        assertEquals(4, s.emergencyUnlock("2027-01").emergencyLeft("2027-01"))
    }

    @Test fun aModeBlocksEveryOtherAppButNotAndroidItself() {
        val s = base.edit { it.copy(allowed = setOf("maps")) }.lock(1)
        val isApp = { p: String -> p != "hidden.part" }
        assertFalse(s.isBlocked("maps", isApp)); assertTrue(s.isBlocked("anything.new", isApp)); assertFalse(s.isBlocked("hidden.part", isApp))
        assertFalse(s.unlock().isBlocked("anything.new", isApp))
        assertEquals("allowing nothing still locks", Tap.LOCKED, base.edit { it.pick(emptySet()) }.tryLock(true, 1, mode = FIRST_MODE).second)
        assertEquals(s, State.fromJson(s.toJson()))
    }

    @Test fun historyRecordsFinishedLocks() {
        val timed = base.copy(reasons = listOf(Reason("schedule:s:1", "", 50)), lockedAt = 10)
        assertEquals("10,50,schedule", endedSession(timed, base, 99))
        assertEquals("10,30,schedule", endedSession(timed, base, 30))
        assertEquals("5,99,manual", endedSession(base.lock(5), base, 99))
        assertNull(endedSession(base, base.lock(5), 9)); assertNull(endedSession(timed, timed, 9))
    }

    @Test fun `time in each mode adds up, also over midnight and when modes overlap`() {
        fun span(mode: String, from: Long, to: Long, on: Boolean = false) = ModeSpan(mode, Span(from, to), on)
        // Counting starts unlocked, then Work, Work with Hideaway, Work again, nothing, Hideaway still on.
        val all = modeSpans(listOf("0,", "100000,Work", "200000,Hideaway\tWork", "400000,Work", "500000,", "600000,Hideaway", "broken"), 900_000)
        assertEquals(listOf(span("Work", 100_000, 500_000), span("Hideaway", 200_000, 400_000), span("Hideaway", 600_000, 900_000, true)), all)
        val first = modeTimes(all, Span(0, 700_000))
        assertEquals(listOf("Work" to 400_000L, "Hideaway" to 300_000L), first.map { it.mode to it.total })
        assertFalse("it went on after that day", first[1].times.last().on)
        assertTrue("less than a minute doesn't count", modeTimes(all, Span(0, 150_000)).isEmpty())
        assertEquals("midnight to ${clock(400_000L)}", timesLabel(span("Work", 0, 400_000), Span(0, 700_000)))
    }

    @Test fun `a mode change is written down once, at the time the lock was due to end`() {
        val asleep = base.copy(reasons = listOf(Reason("schedule:s:1", "", 50, FIRST_MODE)), lockedAt = 10)
        val name = asleep.mode(FIRST_MODE).name
        assertEquals("7,$name", modeChange(base, base.lock(7), 7)); assertEquals("50,", modeChange(asleep, base, 99)); assertEquals("30,", modeChange(asleep, base, 30))
        assertNull(modeChange(asleep, asleep, 99)); assertNull(modeChange(base, base, 99))
    }

    @Test fun `a daily limit gets stricter at once and looser tomorrow`() {
        val now = at("2027-01-14T21:00"); val later = at("2027-01-15T00:00"); val minute = 60_000L
        val key = base.keys.first().id
        val s = base.setLimit("fun", 30, now, utc)
        assertFalse(s.usedUp("fun", 29 * minute, now)); assertTrue(s.usedUp("fun", 30 * minute, now)); assertFalse(s.usedUp("other", 900 * minute, now))
        assertEquals(10, s.setLimit("fun", 10, now, utc).limitFor("fun", now))
        for ((new, label) in listOf(60 to ", 1 h from tomorrow", 0 to ", no limit from tomorrow")) s.copy(limits = listOf(Limit("fun", 30))).setLimit("fun", new, now, utc).let {
            assertEquals(30, it.limitFor("fun", now)); assertEquals(new, it.limitFor("fun", later)); assertEquals(label, it.limits.single().later())
            assertEquals(new, it.limitsDue(later, utc).limits.singleOrNull()?.minutes ?: 0)
            assertEquals("choosing today's time again calls it off", s.copy(limits = listOf(Limit("fun", 30))), it.setLimit("fun", 30, now, utc)); assertEquals(it, State.fromJson(it.toJson()))
        }
        val older = s.copy(limits = listOf(Limit("fun", 30)))
        assertEquals("Always On is no way out either", 30, older.setAlwaysOn("fun", true).limitsDue(now, utc).limitFor("fun", now))
        assertEquals(emptyList<Limit>(), older.setAlwaysOn("fun", true).limitsDue(now, utc).limitsDue(later, utc).limits)
        // More time needs a key, and is over after 15 minutes.
        assertTrue(s.moreTime("not mine", "fun", now).usedUp("fun", 30 * minute, now))
        s.moreTime(key, "fun", now).let { assertFalse(it.usedUp("fun", 40 * minute, now + 14 * minute)); assertTrue(it.usedUp("fun", 45 * minute, now + 15 * minute)); assertEquals(it, State.fromJson(it.toJson())) }
        s.liftLimits("2027-01", now, utc).let { assertEquals(0, it.limitFor("fun", now)); assertEquals(30, it.limitFor("fun", later)); assertEquals(4, it.emergencyLeft("2027-01")) }
        // Never without a key, and never in the car.
        val open = s.copy(keys = emptyList()); assertEquals(0, open.limitFor("fun", now)); assertEquals(emptyList<Limit>(), open.setLimit("fun", 0, now, utc).limits)
        assertEquals(0, s.copy(reasons = listOf(Reason(DRIVING_REASON, "Car", null, DRIVING))).limitFor("fun", now))
    }

    @Test fun `activity starts with today in a sentence`() {
        val day = Day(LocalDate.of(2027, 1, 14), 3 * 3_600_000L, 2 * 3_600_000L, 0)
        assertEquals("Today: locked 3 h, on your phone 2 h.", todayLine(day)); assertEquals("Today: locked 3 h.", todayLine(day.copy(screen = null)))
        assertEquals("Today: not locked yet, on your phone 2 h.", todayLine(day.copy(locked = 0)))
    }

    @Test fun `only the Wi-Fi pages of Settings stay open`() {
        fun covered(page: String) = Cover.isSettings(android.content.ComponentName("com.android.settings", "com.android.settings.$page"))
        for (page in listOf("Settings\$WifiSettingsActivity", "wifi.WifiPickerActivity", "wifi.WifiDialogActivity", "Settings\$NetworkProviderSettingsActivity", "panel.SettingsPanelActivity")) assertFalse(page, covered(page))
        for (page in listOf("Settings", "homepage.SettingsHomepageActivity", "SubSettings", "Settings\$AccessibilitySettingsActivity", "applications.InstalledAppDetails", "DeviceAdminAdd")) assertTrue(page, covered(page))
    }

    private val utc = ZoneId.of("UTC")
    private fun at(s: String) = LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val mwf = Schedule("s", setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), 540, 1020)

    @Test fun savesAndRestores() {
        val full = base.copy(schedules = listOf(mwf), cars = listOf(Car("AA", "Car")), connected = setOf("AA")).reconcile(at("2026-12-21T10:00"), utc).lock(7)
        assertEquals(3, full.reasons.size)
        assertEquals(full, State.fromJson(full.toJson()))
    }

    @Test fun readsSettingsFromVersion02() {
        val old = """{"lockedAt":9,"reasons":[{"id":"manual","label":"Locked by you","until":0}],"dismissed":[],"blocked":["a.b"],"allowOnly":true,"allowed":["maps"],
            "connected":[],"schedules":[{"id":"s","days":[1],"from":540,"to":600,"times":0,"length":30,"seed":1}],"cars":[{"address":"AA","name":"Car"}],
            "emergencyMonth":"2026-12","emergencyUsed":2,"keys":[{"id":"k","name":"Key 1","details":"d"}]}"""
        val s = State.fromJson(old)
        assertTrue(s.locked); assertFalse(s.isBlocked("maps")); assertTrue(s.isBlocked("other"))
        assertEquals(setOf("maps"), s.current.allowed); assertEquals(FIRST_MODE, s.schedules.single().mode); assertEquals(FIRST_MODE, s.cars.single().mode)
        assertEquals(3, s.emergencyLeft("2026-12")); assertEquals("k", s.keys.single().id)
    }

    @Test fun fixedScheduleLocksAndEndsItself() {
        val s = base.copy(schedules = listOf(mwf)) // 2026-12-21 is a Monday
        fun locked(t: String) = s.reconcile(at(t), utc).locked
        assertFalse(locked("2026-12-21T08:59")); assertTrue(locked("2026-12-21T09:00")); assertTrue(locked("2026-12-21T16:59"))
        assertFalse(locked("2026-12-21T17:00")); assertFalse("Tuesday", locked("2026-12-22T12:00")); assertTrue(locked("2026-12-23T12:00"))
        assertFalse(s.reconcile(at("2026-12-21T12:00"), utc).reconcile(at("2026-12-21T17:00"), utc).locked)
    }

    @Test fun overnightScheduleBelongsToTheDayItStarts() {
        val s = base.copy(schedules = listOf(mwf.copy(days = setOf(DayOfWeek.MONDAY), from = 22 * 60, to = 6 * 60)))
        assertTrue(s.reconcile(at("2026-12-22T05:59"), utc).locked)
        assertFalse(s.reconcile(at("2026-12-22T06:00"), utc).locked)
        assertFalse(s.reconcile(at("2026-12-21T05:00"), utc).locked)
    }

    @Test fun keyEndsAScheduleOnlyUntilItNextStarts() {
        val s = base.copy(schedules = listOf(mwf)).reconcile(at("2026-12-21T10:00"), utc).tap("k", true, 1).first.chooseUnlock(null)
        assertFalse(s.reconcile(at("2026-12-21T10:01"), utc).locked)
        assertTrue(s.reconcile(at("2026-12-23T10:00"), utc).locked)
    }

    /** A lock by hand fills the time until the next mode with set times, whichever mode's apps were picked. */
    @Test fun scheduledModesTakeOverFromALockByHand() {
        val all = DayOfWeek.entries.toSet(); val six = at("2026-12-21T18:00"); val eight = at("2026-12-21T20:00"); val min = 60_000L
        val sleep = Schedule("s", all, 1200, 480, mode = "s"); val work = Schedule("w", all, 540, 1020, mode = "w")
        // Its only surprise lock is from 19:50 to 20:20.
        val surprise = (1L..200_000).asSequence().map { Schedule("x", all, 1080, 1260, 30, 30, it, "x") }.first { it.blocksOn(LocalDate.of(2026, 12, 21), utc) == listOf(Block(eight - 10 * min, eight + 20 * min)) }
        val plain = base.copy(modes = listOf(Mode("w", "Work", setOf("mail")), Mode("s", "Sleep", setOf("books")), Mode("x", "Hideaway")), selected = "w", schedules = listOf(sleep, work), zone = "UTC")
        use24Hour = true
        for (pick in listOf("w", "s", "x")) for (s in listOf(plain, plain.copy(schedules = plain.schedules + surprise))) {
            val some = s !== plain && s.schedules.size == 3
            val locked = s.tryLock(true, six, utc, pick).first.reconcile(six, utc)
            assertEquals(eight, locked.reasons.single().until)
            assertEquals("no hint of a surprise", plain.tryLock(true, six, utc, pick).first.reconcile(six, utc).reasons, locked.reasons)
            assertEquals(if (pick == "s") "Locked in Sleep mode until 08:00." else "Locked in ${s.mode(pick).name} mode until 20:00, then Sleep mode until 08:00.", locked.lockLine)
            var phone = locked
            for (now in six..at("2026-12-22T08:00") step min) {
                // Every minute might also be the first one after a restart.
                phone = State.fromJson(phone.toJson()).reconcile(now, utc)
                assertEquals(phone.reasons.toSet(), locked.reconcile(now, utc).reasons.toSet())
                val modes = phone.reasons.map { it.mode }.toSet(); val stranded = some && now in eight - 10 * min until eight + 20 * min
                val expected = when { now < eight -> setOf(pick); now < at("2026-12-22T08:00") -> setOf("s"); else -> emptySet() } + if (stranded) setOf("x") else emptySet()
                assertEquals("$pick ${clock(now, utc)}", expected, modes)
                if (stranded) assertEquals("Locked in Hideaway mode until 20:20.", phone.lockLine) else if (now >= eight && phone.locked) assertEquals("Locked in Sleep mode until 08:00.", phone.lockLine)
            }
            // A timed unlock around the moment of change: locked again by Sleep alone, and Hideaway while it's on.
            for (from in listOf(eight - 12 * min, eight - 5 * min, eight - 1, eight + 5 * min)) for (length in listOf(15, 30)) {
                val open = locked.reconcile(from, utc).unlockForNow(from).chooseUnlock(length); val back = from + length * min
                assertFalse(open.reconcile(back - 1, utc).locked)
                assertEquals(setOf("s") + if (some && back < eight + 20 * min) setOf("x") else emptySet(), open.reconcile(back, utc).reasons.map { it.mode }.toSet())
                assertEquals("Locks again at ${clock(back, ZoneId.systemDefault())}, until ${clock(at("2026-12-22T08:00"))}.", relockLabel(open.through(open.paused(from, utc)), back))
                assertTrue("sooner by hand", open.tryLock(true, maxOf(eight, from) + 1, utc).first.reasons.none { it.id == "manual" })
            }
        }
        // Sleep paused, or gone, during a timed unlock: the lock by hand goes on to the next one there is.
        val open = plain.lock(six, "x").reconcile(six, utc).unlockForNow(six)
        for (changed in listOf(open.pauseMode(open.mode("s"), at("2026-12-28T20:00"), six, utc), open.deleteMode("s"))) {
            val on = changed.reconcile(six + 1, utc).reconcile(six + 15 * min, utc)
            assertEquals("x" to at("2026-12-22T09:00"), on.reconcile(eight, utc).reasons.single().let { it.mode to it.until })
        }
        assertNull("nothing scheduled, so until the tag", base.lock(six).reconcile(six, utc).reasons.single().until)
        assertNull(plain.copy(schedules = listOf(surprise)).lock(six).reconcile(six, utc).reasons.single().until)
        assertEquals(listOf("tomorrow at 09:00", "on Friday at 09:00", "on 28 December at 09:00"), listOf("22", "25", "28").map { startsAt(six, at("2026-12-${it}T09:00")) })
        val far = base.copy(modes = listOf(Mode("w", "Work"), Mode("x", "Hideaway")), schedules = listOf(mwf.copy(mode = "w")), zone = "UTC")
        assertEquals("Locked in Hideaway mode until Monday at 09:00, then Work mode until 17:00.", far.lock(at("2026-12-25T18:00"), "x").reconcile(at("2026-12-25T18:00"), utc).lockLine)
    }

    private fun checkRandom(r: Schedule) {
        assertTrue(r.fits)
        val starts = mutableSetOf<Long>(); val lengths = mutableSetOf<Long>(); val counts = mutableSetOf<Int>()
        repeat(200) { w ->
            val day = LocalDate.of(2026, 12, 21).plusWeeks(w.toLong())
            val open = day.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            val b = r.blocksOn(day, utc)
            assertEquals("same after a restart", b, r.blocksOn(day, utc))
            assertEquals(r.total * 60_000L, b.sumOf { it.end - it.start })
            assertTrue(b.all { it.end > it.start && it.end - it.start <= r.longest * 60_000L })
            assertTrue(b.first().start >= open && b.last().end <= open + r.windowMinutes * 60_000L)
            b.zipWithNext { x, y -> assertTrue("never run together", y.start - x.end >= 15 * 60_000L) }
            starts += b.first().start - open; lengths += b.map { it.end - it.start }; counts += b.size
        }
        if (r.total == 120 && r.longest == 45) { assertTrue(starts.size > 30); assertTrue(lengths.size > 10); assertTrue(counts.size > 1) }
    }

    @Test fun randomLocksAddUpAndStayUnderTheLimit() {
        val r = mwf.copy(total = 120, longest = 45, seed = 42)
        checkRandom(r)
        for (total in 15..720 step 15) for (longest in 15..240 step 45) r.copy(total = total, longest = longest).let { if (it.fits) checkRandom(it) }
        assertFalse(r.copy(total = 480, longest = 45).fits)
        assertTrue(r.copy(total = 240, longest = 240).fits)
    }

    @Test fun surpriseModesTakeTurns() {
        val all = DayOfWeek.entries.toSet(); val min = 60_000L; val start = LocalDate.of(2026, 12, 21)
        fun List<Schedule>.on(day: LocalDate) = map { Turns.of(this, utc).blocksOn(it, day) }
        fun List<List<Block>>.apart() = flatten().sortedBy { it.start }.zipWithNext { x, y -> assertTrue("$x $y", y.start - x.end >= 15 * min) }
        var moved = 0
        repeat(400) { i ->
            val day = start.plusDays(i.toLong())
            val two = listOf(Suggestion.HIDEAWAY.schedule("x").copy(seed = 11), Suggestion.WEEKEND.schedule("e")!!.copy(seed = 12, days = all))
            val (stranded, weekend) = two.on(day)
            listOf(stranded, weekend).apart()
            assertEquals("the first keeps its place", two[0].blocksOn(day, utc), stranded)
            assertEquals("and the other its total", 180 * min, weekend.sumOf { it.length }); assertTrue(weekend.all { it.length in 10 * min..45 * min })
            assertTrue(two[1].window(day, utc).let { w -> weekend.all { it.start >= w.start && it.end <= w.end } })
            assertEquals("same after a restart", weekend, Turns(two, utc).blocksOn(two[1], day))
            assertEquals("pausing one moves nothing", weekend, two.map { it.copy(offUntil = if (it.mode == "x") Long.MAX_VALUE else 0) }.on(day)[1])
            if (weekend != two[1].blocksOn(day, utc)) moved++
            // Past midnight, and three at once.
            listOf(two[0].copy(from = 1200, to = 120), two[1].copy(from = 0, to = 600), two[1].copy(id = "n", from = 1320, to = 480, seed = 13)).let { l -> l.on(day).zip(l.on(day.plusDays(1))) { a, b -> a + b }.apart() }
            // Hardly any room: less, but never at the same time.
            listOf(two[0].copy(from = 540, to = 780, total = 180, longest = 60), two[1].copy(from = 540, to = 780)).on(day).let { (a, b) -> listOf(a, b).apart(); assertEquals(180 * min, a.sumOf { it.length }); assertTrue(b.sumOf { it.length } < 180 * min) }
        }
        assertTrue("they do meet otherwise", moved > 100)

        // Minute by minute through a Saturday, together with a mode of fixed times.
        val s = base.copy(modes = listOf(Mode("w", "Work", setOf("mail", "notes")), Mode("e", "Weekend", setOf("notes", "games")), Mode("x", "Hideaway")), selected = "w",
            schedules = listOf(Schedule("w", all, 540, 1020, mode = "w"), Suggestion.WEEKEND.schedule("e")!!.copy(seed = 3), Suggestion.HIDEAWAY.schedule("x").copy(seed = 4)))
        use24Hour = false
        var phone = s; val time = mutableMapOf<String, Int>()
        for (now in at("2026-12-26T00:00") until at("2026-12-27T00:00") step min) {
            phone = phone.reconcile(now, utc)
            val on = phone.reasons.map { it.mode }
            assertFalse("both at once", "e" in on && "x" in on)
            on.forEach { time.merge(it, 1, Int::plus) }
            if ("e" in on && "w" in on) { assertEquals("a surprise never loosens a lock", setOf("notes"), phone.open); assertTrue(phone.isBlocked("games")); assertTrue(phone.isBlocked("mail")) }
            if (on.toSet() != setOf("w") && on.isNotEmpty()) assertTrue(phone.lockLine, phone.lockLine.startsWith(if ("x" in on) "Locked in Hideaway mode until" else "Locked in Weekend mode until") && "then" !in phone.lockLine)
            if (on == listOf("w")) assertEquals("Locked in Work mode until 5:00 PM.", phone.lockLine)
        }
        assertEquals(mapOf("w" to 480, "e" to 180, "x" to 120), time)
    }

    @Test fun surpriseTotalsAddUp() {
        val s = State().addMode(Suggestion.HIDEAWAY, "x").let { it.copy(schedules = listOf(Suggestion.HIDEAWAY.schedule("x").copy(total = 180), mwf.copy(id = "fixed", days = DayOfWeek.entries.toSet()))) }
        val weekend = Suggestion.WEEKEND.schedule("e")!!.copy(total = 120)
        assertEquals("Hideaway mode also locks by surprise on Sat and Sun. Together that's up to 5 h a day.", s.together(weekend))
        assertEquals("Hideaway mode also locks by surprise every day. Together that's up to 3 h 15 min a day.", s.together(weekend.copy(days = DayOfWeek.entries.toSet(), total = 15)))
        assertNull("not with itself", s.together(s.schedules[0])); assertNull(s.together(weekend.copy(days = emptySet())))
        val sat = s.copy(schedules = s.schedules.map { it.copy(days = setOf(DayOfWeek.SATURDAY)) })
        assertEquals("Hideaway mode also locks by surprise on Sat. Together that's up to 5 h a day.", sat.together(weekend)); assertNull(sat.together(weekend.copy(days = setOf(DayOfWeek.SUNDAY))))
        assertEquals("Another time of Hideaway mode also locks by surprise on Sat. Together that's up to 5 h a day.", sat.together(weekend.copy(mode = "x")))
    }

    @Test fun changingOneSurpriseModeStartsNoOther() {
        val all = DayOfWeek.entries.toSet()
        val s = base.copy(modes = listOf(Mode("e", "Weekend"), Mode("x", "Hideaway")), schedules = listOf(Schedule("e", all, 540, 1260, 180, 45, 3, "e"), Schedule("x", all, 540, 1260, 120, 30, 4, "x")))
        for (now in at("2026-12-26T09:00") until at("2026-12-26T21:00") step 7 * 60_000L) for (seed in 20L..30) {
            val was = s.reconcile(now, utc)
            val changed = was.saveSchedule(s.schedules[0].copy(seed = seed), now, utc).reconcile(now, utc)
            if (!was.locked) assertFalse(changed.locked)
        }
    }

    @Test fun randomSchedulesFromVersion03KeepTheirTotal() {
        val s = Schedule.fromJson(org.json.JSONObject("""{"id":"s","days":[1],"from":540,"to":1020,"times":3,"length":30,"seed":1,"mode":"default"}"""))
        assertEquals(90, s.total); assertEquals(30, s.longest)
        assertFalse(Schedule.fromJson(org.json.JSONObject("""{"id":"s","days":[1],"from":540,"to":1020,"times":0,"length":30,"seed":1}""")).random)
        assertEquals(s, Schedule.fromJson(s.toJson()))
        val packed = Schedule.fromJson(org.json.JSONObject("""{"id":"s","days":[1],"from":540,"to":780,"times":4,"length":60,"seed":1}"""))
        assertEquals("still locks", 240 * 60_000L, packed.blocksOn(LocalDate.of(2026, 12, 21), utc).sumOf { it.end - it.start })
    }

    private val twoModes = base.copy(modes = base.modes + Mode("work", "Work", allowed = setOf("mail")))

    @Test fun schedulesAndCarsUseTheirOwnMode() {
        val s = twoModes.copy(schedules = listOf(mwf.copy(mode = "work"))).reconcile(at("2026-12-21T10:00"), utc)
        assertTrue(s.isBlocked("games")); assertFalse(s.isBlocked("mail"))
        val both = s.lock(1) // your key's mode on top of the schedule's
        assertTrue("strictest wins", both.isBlocked("mail")); assertTrue(both.isBlocked("games"))
        assertEquals(both, State.fromJson(both.toJson()))
    }

    /** As 0.11 saved a mode. */
    private fun old(id: String, name: String, allowOnly: Boolean, blocked: Set<String> = emptySet(), allowed: Set<String> = emptySet(), made: String = "") = org.json.JSONObject()
        .put("id", id).put("name", name).put("allowOnly", allowOnly).put("blocked", org.json.JSONArray(blocked)).put("allowed", org.json.JSONArray(allowed)).put("suggestion", made).put("keepBrowsers", true)
    private fun from011(s: State, vararg modes: org.json.JSONObject) = State.fromJson(org.json.JSONObject(s.toJson()).put("modes", org.json.JSONArray(modes.toList())).toString())
    private val phone = setOf("a", "b", "c", "bank", "smoke")

    @Test fun modesFromBeforeBlockTheSameApps() {
        val s = from011(
            base.copy(alwaysOn = setOf("smoke")), old("w", "Work", false, setOf("a", "gone"), setOf("b"), "WORK"), old("s", "Sleep", true, setOf("a"), setOf("b"), "SLEEP"),
            old("n", "Mine", true), old("e", "Mode 4", false, allowed = setOf("b")), old("x", "Stranded", true, made = "STRANDED"), old("t", "Stranded 2", false, setOf("a"), made = "STRANDED"),
        ).openLists { phone }
        val (work, sleep, mine, empty, stranded) = s.modes
        assertEquals(setOf("b", "c", "bank"), work.allowed); assertTrue(work.mostOpen); assertTrue(work.filled)
        for (app in phone) assertEquals(app, app == "a", s.copy(reasons = listOf(Reason("manual", "", null, "w"))).isBlocked(app))
        assertEquals("the list that wasn't in use is dropped", setOf("b"), sleep.allowed); assertFalse(sleep.mostOpen)
        assertTrue("allowed nothing, so it blocked everything", mine.filled && mine.allowed.isEmpty())
        assertFalse("blocked nothing, so it never locked", empty.filled)
        assertTrue(stranded.everything && stranded.filled); assertFalse(s.modes[5].everything); assertEquals(setOf("b", "c", "bank"), s.modes[5].allowed)
        assertEquals("only once", s, State.fromJson(s.toJson()).openLists { error("not again") })
        assertEquals("no mode yet", State(), from011(State(), old(FIRST_MODE, "", false)).openLists { phone })
        assertEquals("not read as ours before it's carried over", work.id, State.fromJson(from011(base, old("w", "Work", false, setOf("a"))).toJson()).openLists { phone }.modes.single { it.allowed == phone - "a" }.id)
    }

    @Test fun aRunningLockSurvivesTheUpdate() {
        val t = at("2026-12-21T12:00"); val min = 60_000L
        // Work's schedule is on, a timed lock runs next to it, and an app was installed since.
        val was = base.copy(modes = listOf(Mode("w", "Work")), schedules = listOf(mwf.copy(mode = "w")), known = phone, lockedAt = t,
            reasons = listOf(Reason("manual", "Timed lock", t + 30 * min, "w"), Reason(mwf.current(t, utc)!!, "Scheduled lock", at("2026-12-21T17:00"), "w")))
        val s = from011(was, old("w", "Work", false, setOf("a"))).openLists { phone + "new" }.reconcile(t, utc)
        assertEquals(was.reasons, s.reasons); assertEquals(t, s.lockedAt); assertTrue(s.isBlocked("a")); assertFalse(s.isBlocked("b"))
        assertEquals("the timed lock ends on time", 1, s.reconcile(t + 30 * min, utc).reasons.size)
        assertFalse(s.reconcile(at("2026-12-21T17:00"), utc).locked)
        assertEquals(Tap.UNLOCKED, s.tap("k", true, t + min, utc).second)
        val timed = from011(was.copy(schedules = emptyList(), reasons = was.reasons.take(1)), old("w", "Work", false, setOf("a"))).openLists { phone }
        assertTrue(timed.reconcile(t + 29 * min, utc).locked); assertFalse(timed.reconcile(t + 30 * min, utc).locked)
        val paused = from011(was.copy(reasons = emptyList(), pause = Pause(t + 5 * min, was.reasons[0], setOf(mwf.current(t, utc)!!)), dismissed = setOf(mwf.current(t, utc)!!)), old("w", "Work", false, setOf("a"))).openLists { phone }
        assertFalse(paused.reconcile(t + 4 * min, utc).locked); assertEquals(2, paused.reconcile(t + 5 * min, utc).reasons.size)
    }

    @Test fun changingTheClockDoesNotMoveSteadyTime() {
        val a = Anchor(1_000_000, 500, 7)
        assertEquals("set ahead", 1_000_100, steadyTime(a, 99_000_000, 600, 7, null))
        assertEquals("set back", 1_000_100, steadyTime(a, 5, 600, 7, null))
        assertEquals("network time wins", 1_234, steadyTime(a, 5, 600, 7, 1_234))
        assertEquals("first run", 42, steadyTime(null, 42, 600, 7, null))
        assertEquals("after a restart", 2_000_000, steadyTime(a, 2_000_000, 10, 8, null))
        assertEquals("set back, then restarted", 1_000_000, steadyTime(a, 5, 10, 8, null))
    }

    @Test fun timesFollowThePhonesClockUnlessItsFarOff() {
        val m = 60_000L; var a = Anchor(100 * m, 0, 1)
        assertEquals("2 minutes behind", 98 * m, shownTime(100 * m, 98 * m)); assertEquals(103 * m, shownTime(100 * m, 103 * m))
        assertEquals("an hour ahead", 100 * m, shownTime(100 * m, 160 * m)); assertEquals(100 * m, shownTime(100 * m, 40 * m))
        // Nudged 4 minutes ahead again and again, with no connection, one minute apart.
        for (i in 1..30) {
            val phone = 100 * m + i * m + i * 4 * m
            val steady = steadyTime(a, phone, i * m, 1, null)
            a = Anchor(steady, i * m, 1)
            assertEquals(100 * m + i * m, steady); assertTrue(shownTime(steady, phone) - steady <= 5 * m)
        }
    }

    /** A phone whose real time, own clock, connection and restarts are set by hand. */
    private inner class Phone(var real: Long, var off: Long = 0, var online: Boolean = false) {
        var state = base; private var last: Anchor? = null; private var boot = 1; private var booted = real - 60_000; private var synced = false
        fun now(): Long {
            if (online) synced = true
            val clock = real + off; val up = real - booted
            val steady = steadyTime(last, clock, up, boot, if (synced) real else null)
            last = Anchor(steady, up, boot)
            return shownTime(steady, clock)
        }
        fun tick() = apply { state = state.reconcile(now(), utc) }
        fun wait(minutes: Int) = apply { repeat(minutes) { real += 60_000; tick() } }
        fun restart() = apply { real += 60_000; booted = real; boot++; synced = false; tick() }
        fun until(what: String) = apply { while (clock((real + off), utc) != clock(at("2026-12-21T$what"), utc)) wait(1) }
    }

    @Test fun locksAndUnlocksOnTimeWithNoConnection() {
        val work = at("a", listOf(1), 9, 17)
        for (off in listOf(-2L, 0L, 3L)) for (synced in listOf(false, true)) for (restart in listOf(false, true)) {
            val p = Phone(at("2026-12-21T08:00") - off * 60_000, off * 60_000, online = synced)
            p.state = base.copy(schedules = listOf(work)); p.tick(); p.online = false
            if (restart) p.restart()
            val case = "$off $synced $restart"
            p.until("08:59"); assertFalse(case, p.state.locked)
            p.until("09:00"); assertTrue("$case starts by the clock you see", p.state.locked)
            if (restart) { p.restart(); assertTrue(case, p.state.locked) }
            p.state = p.state.unlockForNow(p.now()); p.wait(14); assertFalse(case, p.state.locked)
            p.wait(1); assertTrue("$case locks again after 15 minutes", p.state.locked)
            p.online = true; p.wait(1); assertTrue("$case back online", p.state.locked)
            p.online = false; p.until("16:59"); assertTrue(case, p.state.locked)
            p.until("17:00"); assertFalse("$case ends by the clock you see", p.state.locked)
            p.online = true; p.wait(30); assertFalse("$case stays unlocked", p.state.locked)
        }
    }

    @Test fun movingTheClockOfflineIsNoWayOut() {
        val p = Phone(at("2026-12-21T10:00")); p.state = base.copy(schedules = listOf(at("a", listOf(1), 9, 17))); p.tick()
        p.off = 8 * 60 * 60_000; p.wait(5); assertTrue("ahead", p.state.locked)
        p.off = -8 * 60 * 60_000; p.wait(5); assertTrue("back", p.state.locked)
        p.restart(); assertTrue("back, then restarted", p.state.locked)
        // The known gap: ahead, then restarted. It closes as soon as there's a connection.
        p.off = 8 * 60 * 60_000; p.restart(); assertFalse(p.state.locked)
        p.online = true; p.tick(); assertTrue(p.state.locked)
    }

    @Test fun saysWhenThePhonesClockIsOff() {
        val h = 3_600_000L
        assertNull(clockNote(9 * h, 9 * h + 5 * 60_000, true))
        assertEquals("Your phone's clock is 2 hours ahead. Skerry goes by the real time.", clockNote(9 * h, 11 * h, true))
        assertEquals("Your phone's clock is 1 hour behind the time Skerry kept. If the clock is right, go online once.", clockNote(9 * h, 8 * h, false))
        assertEquals("Your phone's clock is 6 minutes ahead. Skerry goes by the real time.", clockNote(9 * h, 9 * h + 6 * 60_000, true))
        assertTrue(clockNote(90 * h, 9 * h, true)!!.contains("3 days behind"))
    }

    @Test fun aLockRemembersItsAppsAndZoneThroughBreaks() {
        val locked = base.lock(100).track("UTC") { setOf("old") }
        assertEquals(setOf("old"), locked.known)
        val onBreak = locked.unlockForNow(200).track("Asia/Tokyo") { setOf("old", "new") }
        val again = onBreak.reconcile(200 + DEFAULT_UNLOCK * 60_000L, utc).track("Asia/Tokyo") { setOf("old", "new") }
        assertTrue(again.locked); assertEquals(setOf("old"), again.known); assertEquals("UTC", again.zone)
        assertEquals(again, State.fromJson(again.toJson()))
        val free = again.unlock().track("Asia/Tokyo") { setOf("old", "new") }
        assertTrue(free.known.isEmpty()); assertEquals("Asia/Tokyo", free.zone)
    }

    @Test fun lostKeyWaitUnlocksForGood() {
        val t = at("2026-12-21T10:00"); val hour = 3_600_000L; val end = t + WAIT_HOURS * hour
        val auto = base.copy(schedules = listOf(mwf.copy(days = DayOfWeek.entries.toSet(), from = 0, to = 0)), cars = listOf(Car("c", "Car")), connected = setOf("c"))
        val locked = auto.reconcile(t, utc).lock(t)
        assertEquals("not while emergency unlocks are left", locked, locked.startWait(t, "2026-12"))
        val out = locked.copy(emergencyMonth = "2026-12", emergencyUsed = EMERGENCY_PER_MONTH)
        assertEquals("only while locked", auto.copy(emergencyMonth = "2026-12", emergencyUsed = 5), auto.copy(emergencyMonth = "2026-12", emergencyUsed = 5).startWait(t, "2026-12"))
        val waiting = out.startWait(t, "2026-12")
        assertEquals("a second tap doesn't restart it", waiting, waiting.startWait(t + hour, "2026-12"))
        assertTrue(waiting.reconcile(end - 1, utc).locked)
        val done = State.fromJson(waiting.toJson()).reconcile(end, utc)
        assertFalse(done.locked); assertNull(done.pause); assertEquals(0, done.waitUntil)
        assertFalse("nothing locks by itself", done.reconcile(end + 30 * hour, utc).locked)
        assertEquals("kept, not deleted", 1, done.schedules.size)
        assertTrue("locking by hand still works", done.tryLock(true, end, utc, FIRST_MODE).first.locked)
        assertTrue(done.copy(autoOff = false).reconcile(end + 30 * hour, utc).locked)
        assertTrue("cancelled", waiting.cancelWait().reconcile(end, utc).locked)
        val tapped = waiting.tap("k", true, t + hour, utc).first
        assertEquals("your key cancels it", 0, tapped.waitUntil)
        assertTrue(tapped.reconcile(end, utc).locked)
    }

    @Test fun islandHomeWhileLocked() {
        val few = (1..FEW).map { "f$it" }.toSet()
        val on = twoModes.copy(islandHome = true, selected = "work").editMode("work") { it.pick(few) }.editMode(FIRST_MODE) { it.pick(few + "f1" + "more") }
        assertFalse(on.island); assertTrue(on.lock(1).island)
        assertTrue("however many stay open", on.copy(selected = FIRST_MODE).lock(1).island)
        assertFalse(on.copy(islandHome = false).lock(1).island)
        // Two locks at once: only what both leave open counts.
        val both = on.copy(reasons = listOf(Reason("a", "", null, "work"), Reason("b", "", null, FIRST_MODE)))
        assertTrue(both.island); assertEquals(few, both.open); assertTrue(both.isBlocked("more"))
        assertEquals(on, State.fromJson(on.toJson()))
        // 0.7 kept the switch in each mode.
        fun from07(on: Boolean) = State.fromJson(org.json.JSONObject(twoModes.toJson()).apply { remove("islandHome"); getJSONArray("modes").getJSONObject(1).put("calm", on) }.toString())
        assertTrue(from07(true).islandHome); assertFalse(from07(false).islandHome)
    }

    @Test fun deletingAModeTakesItsSchedulesAlong() {
        val other = mwf.copy(id = "other", mode = FIRST_MODE); val car = Car("H", "Headphones", "work")
        val s = twoModes.copy(selected = "work", schedules = listOf(mwf.copy(mode = "work"), other), cars = listOf(car, car.copy(address = "C", mode = DRIVING))).deleteMode("work")
        assertEquals(FIRST_MODE, s.selected); assertEquals(listOf(other), s.schedules); assertEquals(listOf("C"), s.cars.map { it.address })
    }

    @Test fun timedLockEndsItselfOrByKey() {
        // Only from 0.11 or earlier: the update may come during one.
        val s = State.fromJson(base.copy(reasons = listOf(Reason("manual", "Timed lock", 45 * 60_000L)), lockedAt = 1).toJson())
        assertTrue(s.reconcile(44 * 60_000L, utc).locked); assertFalse(s.reconcile(45 * 60_000L, utc).locked)
        assertEquals(Tap.UNLOCKED, s.tap("k", true, 5).second)
    }

    @Test fun timedUnlockLocksAgain() {
        val t = at("2026-12-21T10:00"); val min = 60_000L
        val locked = base.copy(schedules = listOf(mwf)).lock(t).reconcile(t, utc)
        val p = locked.tap("k", true, t).first.reconcile(t, utc) // nothing chosen
        val half = p.chooseUnlock(30)
        assertFalse(half.reconcile(t + 29 * min, utc).locked); assertTrue(half.reconcile(t + 30 * min, utc).locked)
        assertFalse("stay unlocked", p.chooseUnlock(null).reconcile(t + 300 * min, utc).locked)
        assertFalse(p.reconcile(t + 14 * min, utc).locked)
        assertEquals("it locks again", 1, p.reconcile(t + 15 * min, utc).reasons.size)
        assertEquals(p, State.fromJson(p.toJson()))
        // Only a schedule, which ends during the pause: nothing to return to.
        val late = at("2026-12-21T16:55"); val only = base.copy(schedules = listOf(mwf)).reconcile(late, utc)
        assertFalse(only.tap("k", true, late).first.reconcile(late + 15 * min, utc).locked)
        // Tapping the key again goes straight back, without a second lock on top.
        val back = p.tryLock(true, t + min, utc); assertEquals(Tap.LOCKED, back.second); assertEquals(1, back.first.reasons.size)
    }

    @Test fun nothingNewLocksDuringATimedUnlock() {
        val t = at("2026-12-21T08:55"); val m = base.lock(t)
        val p = m.tap("k", true, t).first.copy(schedules = listOf(mwf))
        assertFalse(p.reconcile(at("2026-12-21T09:05"), utc).locked)
        assertEquals("the schedule takes over", listOf(mwf.current(at("2026-12-21T09:10"), utc)), p.reconcile(at("2026-12-21T09:10"), utc).reasons.map { it.id })
    }

    @Test fun screenTimeCountsOverlapsOnceAndStopsWithTheScreen() {
        fun o(t: Long, s: String) = UseEvent(t, UseEvent.Kind.OPEN, s)
        fun c(t: Long, s: String) = UseEvent(t, UseEvent.Kind.CLOSE, s)
        val spans = screenSpans(listOf(c(1, "x"), o(10, "a"), o(20, "b"), c(21, "a"), c(30, "b"), o(50, "a"), UseEvent(60, UseEvent.Kind.SCREEN_OFF), c(61, "a"), o(90, "a")), 100)
        assertEquals(listOf(Span(10, 30), Span(50, 60), Span(90, 100)), spans)
        assertEquals(20L, spans.within(Span(25, 95)))
    }

    @Test fun averagesLeaveOutTodayAndUnknownDays() {
        val d = LocalDate.of(2026, 12, 21)
        val days = listOf(Day(d, 100, null, null), Day(d.plusDays(1), 200, 50, 10), Day(d.plusDays(2), 999, 999, 0))
        assertEquals(Average(150, 50), average(days, d.plusDays(2), d))
        assertEquals(Average(null, null), average(days, d, d))
    }

    @Test fun carLocksUntilItDisconnects() {
        val s = base.copy(cars = listOf(Car("AA", "Car")))
        val driving = s.copy(connected = setOf("AA")).reconcile(1, utc)
        assertTrue(driving.locked)
        assertFalse(driving.copy(connected = emptySet()).reconcile(2, utc).locked)
        assertFalse(s.copy(connected = setOf("other headphones")).reconcile(1, utc).locked)
        val passenger = driving.tap("k", true, 1).first.chooseUnlock(null).reconcile(2, utc)
        assertFalse(passenger.locked)
        assertTrue(passenger.copy(connected = emptySet()).reconcile(3, utc).copy(connected = setOf("AA")).reconcile(4, utc).locked)
    }

    @Test fun neverLocksItselfWithoutAKey() =
        assertFalse(base.copy(keys = emptyList(), schedules = listOf(mwf)).reconcile(at("2026-12-21T10:00"), utc).locked)

    /** Everything that can lock a phone is set up and due; only the key is missing. */
    private val keyless = base.copy(
        keys = emptyList(), connected = setOf("CAR", "HEADPHONES", ANDROID_AUTO), driving = Mode(DRIVING, "Driving"),
        schedules = listOf(mwf, mwf.copy(id = "r", from = 0, to = 1439, total = 700, longest = 240, seed = 3)), cars = listOf(Car("CAR", "Car", DRIVING), Car("HEADPHONES", "Headphones")),
    )

    @Test fun nothingEverLocksWithoutAKey() {
        val noon = at("2026-12-21T12:00")
        fun never(why: String, s: State) = assertFalse(why, s.reconcile(noon, utc).active)
        val withKey = keyless.copy(keys = base.keys)
        val due = (0L..1439).map { withKey.reconcile(at("2026-12-21T00:00") + it * 60_000, utc).reasons.map { r -> r.id.substringBefore(':') + r.label } }.flatten().toSet()
        assertEquals("with a key, all of them do lock: $due", 4, due.size)
        for (minute in 0L..1439) assertFalse("schedule, surprise lock, driving and Bluetooth", keyless.reconcile(at("2026-12-21T00:00") + minute * 60_000, utc).active)
        assertEquals("icon and Quick Settings button", keyless to Tap.NO_KEY, keyless.tryLock(true, noon))
        assertEquals("a tag", keyless to Tap.UNKNOWN_KEY, keyless.tap("k", true, noon))
        never("even a lock that got in some other way", keyless.lock(noon))
        // The last key can be removed during a timed unlock. What was on hold then mustn't come back.
        val paused = withKey.lock(noon).unlockForNow(noon)
        assertTrue("with its key it does come back", paused.reconcile(noon + 3_600_000, utc).locked)
        never("last key removed", paused.copy(keys = emptyList()))
        assertFalse(paused.copy(keys = emptyList()).reconcile(noon, utc).reconcile(noon + 3_600_000, utc).active)
        never("setup file without keys", State().withSetup(keyless.setupFile(), noon, utc)!!)
        assertEquals("nor does that file take a key away", base.keys, base.withSetup(keyless.setupFile(), noon, utc)!!.keys)
    }

    @Test fun addingTheFirstKeyAsksAboutSchedulesAndSaysWhatDevicesWillLock() {
        val key = base.keys.single(); val monday = at("2026-12-21T12:00")
        val s = base.copy(keys = emptyList(), schedules = listOf(mwf))
        assertTrue(s.waitingFor(key, monday, utc).isEmpty())
        val added = s.reconcile(monday, utc).addKey(key, monday, utc).reconcile(monday, utc)
        assertFalse(added.locked); assertEquals(listOf(mwf), added.ready(monday, utc))
        val connected = s.copy(cars = listOf(Car("H", "Headphones")), connected = setOf("H"))
        assertEquals(1, connected.waitingFor(key, monday, utc).size)
        assertTrue("only the first key", base.waitingFor(Key("k2", "", ""), monday, utc).isEmpty())
        val spare = base.copy(schedules = listOf(mwf)).addKey(Key("k2", "", ""), monday, utc)
        assertTrue("a spare holds nothing off", spare.reconcile(monday, utc).locked)
    }

    @Test fun tagKinds() {
        fun k(c: String) = tagKind("Serial: 04\nType: NfcA, Ndef\nContent: $c")
        assertEquals(TagKind.WEB, k("https://x.y/z")); assertEquals(TagKind.TEXT, k("T: enhello")); assertEquals(TagKind.NONE, k("empty"))
        assertEquals(TagKind.DATA, k("application/json: {}")); assertEquals(TagKind.CUSTOM, k("vnd.android.nfc://ext/a:b"))
    }

    @Test fun tagIdentity() {
        val uid = byteArrayOf(4, 1, 2, 3, 4, 5, 6)
        assertEquals(tagKeyId(uid, null), tagKeyId(uid, byteArrayOf(9)))
        val r1 = byteArrayOf(8, 1, 1, 1); val r2 = byteArrayOf(8, 2, 2, 2)
        assertNull(tagKeyId(r1, null))
        assertEquals(tagKeyId(r1, byteArrayOf(9)), tagKeyId(r2, byteArrayOf(9)))
    }

    @Test fun oneTapReportedTwiceCountsOnce() {
        val d = Debounce(2000)
        assertFalse(d.isRepeat("k", 100)); assertTrue(d.isRepeat("k", 1500)); assertTrue(d.isRepeat("k", 3000))
        assertFalse(d.isRepeat("k", 5001))
    }

    @Test fun alwaysOnBeatsEveryMode() {
        val s = base.copy(modes = listOf(Mode("a", "A", allowed = setOf("x", "q")), Mode("b", "B", allowed = setOf("z"))), selected = "a").setAlwaysOn("x", true)
        assertEquals("ticked there too", setOf("x", "q"), s.modes[0].allowed); assertEquals(setOf("q"), s.unlisted("x").modes[0].allowed)
        for (mode in listOf("a", "b")) assertFalse(s.copy(selected = mode).lock(1).isBlocked("x") { true })
        assertTrue(s.copy(selected = "b").lock(1).isBlocked("y") { true })
        assertEquals(s, State.fromJson(s.toJson()))
        assertTrue(s.setAlwaysOn("x", false).alwaysOn.isEmpty())
    }

    @Test fun aNewPhonePicksItsFirstMode() {
        fun load(vararg m: Mode) = State.fromJson(State(modes = m.toList()).toJson())
        val empty = Mode(FIRST_MODE, "Everyday", draft = true); val used = empty.copy(allowed = setOf("a"), draft = false); val daytime = Mode("d", "Daytime", suggestion = "DAYTIME")
        assertTrue(State().noMode); assertTrue("Everyday from before, never filled in", load(empty).noMode)
        assertEquals("modes people have stay", listOf(used), load(used).modes); assertEquals(listOf(empty, daytime), load(empty, daytime).modes)
        assertEquals(Tap.NO_APPS, State(keys = base.keys).tryLock(true, 1).second)
        val s = State(keys = base.keys, connected = setOf("H"), cars = listOf(Car("H", "Watch")))
        assertFalse(s.reconcile(1, utc).locked)
        assertEquals("Hideaway", s.added(Suggestion.HIDEAWAY, "x").reconcile(1, utc).let { it.mode(it.reasons.single().mode).name })
        assertEquals("Reading", State().addMode(null, "x", " Reading ").current.name)
    }

    @Test fun strandedBlocksEverythingWithoutPickingApps() {
        val (s, tap) = State(keys = base.keys, alwaysOn = setOf("smoke")).added(Suggestion.HIDEAWAY, "x").tryLock(true, 1, mode = FIRST_MODE)
        assertEquals(Tap.LOCKED, tap); assertTrue(s.isBlocked("maps")); assertFalse(s.isBlocked("smoke"))
        val b = Suggestion.HIDEAWAY.schedule("x")
        assertEquals(listOf(7, 540, 1260, 120, 30), listOf(b.days.size, b.from, b.to, b.total, b.longest)); assertTrue(b.fits)
        assertTrue(b.blocksOn(java.time.LocalDate.of(2026, 12, 24), utc).let { l -> l.sumOf { it.end - it.start } == 120 * 60_000L && l.all { it.end - it.start <= 30 * 60_000L } })
        assertEquals(listOf(Suggestion.SIMPLE, Suggestion.SLEEP), s.suggestions())
        val e = Suggestion.WEEKEND.schedule("x")
        assertEquals(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), e.days.sorted()); assertEquals(listOf(540, 1260, 180, 45), listOf(e.from, e.to, e.total, e.longest)); assertTrue(e.fits); assertFalse(e.overlaps(Suggestion.WORK.schedule("y")))
        assertFalse(State().addMode(Suggestion.WEEKEND, "x").modes.single().mostOpen)
    }

    @Test fun strandedFromBeforeKeepsItsApps() {
        val made = State().added(Suggestion.HIDEAWAY, "x").current
        assertTrue(made.everything && made.filled); assertEquals(made, State.fromJson(State(modes = listOf(made)).toJson()).current)
        fun load(allowOnly: Boolean, blocked: Set<String> = emptySet(), allowed: Set<String> = emptySet()) = from011(base, old(FIRST_MODE, "Stranded", allowOnly, blocked, allowed, "STRANDED")).openLists { phone }.current
        assertEquals("switched to Block these, with nothing ticked", made, load(false))
        for (m in listOf(load(true, allowed = setOf("a")), load(false, setOf("a")))) { assertFalse(m.everything); assertTrue(m.pick(emptySet()).everything) }
    }

    @Test fun aModesOwnScheduleNeverLocksWhileItIsBeingSetUp() {
        val now = at("2026-12-24T12:00") // A Thursday.
        val s = State(keys = base.keys).addMode(Suggestion.WORK, "w").let { it.saveSchedule(it.startSchedule(FIRST_MODE), now, utc) }.reconcile(now, utc)
        val ready = State.fromJson(s.toJson()).editMode(FIRST_MODE) { it.pick(setOf("a")) }.saveMode(FIRST_MODE, now + 60_000, utc).reconcile(now + 60_000, utc)
        assertFalse("the apps are ticked during its hours", ready.locked)
        assertTrue("the next day", ready.reconcile(at("2026-12-25T09:01"), utc).locked)
    }

    @Test fun lockingInTheMiddleOfAScheduleUsesItAndEndsWithIt() {
        val now = at("2026-12-24T12:00"); val five = at("2026-12-24T17:00"); val soon = now + DEFAULT_UNLOCK * 60_000L
        val setUp = State(keys = base.keys).addMode(Suggestion.WORK, "w").let { it.saveSchedule(it.startSchedule(FIRST_MODE), now, utc) }.reconcile(now, utc)
        assertEquals("worth asking about", 1, setUp.held(now, utc).size)
        assertTrue("but not before it has apps", setUp.ready(now, utc).isEmpty()); assertEquals(setUp, setUp.startSoon(now, utc))
        // Another mode is picked for locking by hand, and has nothing to do with it.
        val s = setUp.editMode(FIRST_MODE) { it.pick(setOf("a")) }.saveMode(FIRST_MODE, now, utc).added(Suggestion.SLEEP, "z").copy(selected = "z").editMode("z") { it.pick(setOf("b")) }
        assertEquals(listOf("Work") to five, s.byHand(now, utc).let { (m, u) -> m.map { it.name } to u })

        for (locked in listOf(s.tap("k", true, now, utc).first, s.startReady(now, utc))) {
            assertEquals(listOf(FIRST_MODE to five), locked.reasons.map { it.mode to it.until }); assertEquals(now, locked.lockedAt)
            assertTrue(locked.reconcile(five - 1, utc).locked); assertFalse(locked.reconcile(five, utc).locked)
            val ended = locked.tap("k", true, now + 60_000, utc).first.chooseUnlock(null).reconcile(now + 120_000, utc)
            assertFalse("End this lock", ended.locked)
            assertTrue("and by hand again", ended.tap("k", true, now + 180_000, utc).first.locked)
        }
        val later = s.startSoon(now, utc).reconcile(now, utc)
        assertFalse(later.reconcile(soon - 1, utc).locked); assertEquals(five, later.reconcile(soon, utc).reasons.single().until)
        assertTrue("even if nothing is picked for that", later.editMode("z") { it.copy(draft = true) }.tap("k", true, now + 60_000, utc).first.locked)
        assertTrue("or sooner by hand", later.tap("k", true, now + 60_000, utc).first.locked)
        assertFalse("switched off meanwhile", later.copy(schedules = later.schedules.map { it.copy(offUntil = five) }).reconcile(soon, utc).locked)


        assertEquals("outside the hours it asks", s to Tap.PICK_MODE, s.tap("k", true, five + 1, utc))
        val picked = s.tryLock(true, five + 1, utc, "z").first
        assertEquals("and stays until the tag", "z" to null, picked.reasons.single().let { it.mode to it.until })
        assertEquals("last used comes first", listOf("z", FIRST_MODE), s.copy(selected = FIRST_MODE).tryLock(true, five + 1, utc, "z").first.usable.map { it.id })
        assertEquals("unlocking never asks", Tap.UNLOCKED, picked.tap("k", true, five + 2, utc).second)
        val back = picked.unlockForNow(five + 2)
        assertEquals("locking again during a timed unlock asks too", back to Tap.PICK_MODE, back.tap("k", true, five + 3, utc))
        assertEquals("until then, what was picked comes back by itself", "z", back.reconcile(back.pause!!.until, utc).reasons.single().mode)
        assertEquals(FIRST_MODE to null, back.tryLock(true, five + 3, utc, FIRST_MODE).first.also { assertNull(it.pause) }.reasons.single().let { it.mode to it.until })
        val one = s.editMode(FIRST_MODE) { it.copy(draft = true) }
        assertEquals("also with one, for how long", Tap.PICK_MODE, one.tap("k", true, five + 1, utc).second)
        assertEquals(Tap.NO_APPS, one.editMode("z") { it.copy(draft = true) }.tap("k", true, five + 1, utc).second)
    }

    /** Headphones was the only mode at first. Every later lock by hand came within a timed unlock, so it kept using Headphones. */
    @Test fun theFirstModePickedDoesNotStick() {
        val now = at("2026-12-24T17:48")
        val first = base.copy(schedules = emptyList(), modes = listOf(Mode("h", "Gym", setOf("music"))), selected = "h", cars = listOf(Car("H", "soundcore", "h")))
        val every = DayOfWeek.entries.toSet()
        val sleep = Schedule("s", every, 22 * 60, 8 * 60, mode = "sleep")
        // Not in a surprise lock just now: that would have locked the phone already.
        val stranded = (1L..99).map { Schedule("x", every, 9 * 60, 21 * 60, total = 120, mode = "x", seed = it) }.first { it.blockAt(now, utc) == null && it.blockAt(at("2026-12-24T22:01"), utc) == null }
        fun State.three() = copy(modes = modes + Mode("sleep", "Sleep", setOf("podcast")) + Mode("x", "Hideaway", emptySet(), Suggestion.HIDEAWAY.name), schedules = listOf(sleep, stranded))
        val unlocked = first.lock(now - 60_000).unlockForNow(now - 60_000).three()
        for (s in listOf(first.three(), unlocked)) {
            assertEquals("tag", Tap.PICK_MODE, s.tap("k", true, now, utc).second)
            assertEquals("icon and Quick Settings", Tap.PICK_MODE, s.tryLock(true, now, utc).second)
            assertEquals("one for a device locks with that only", listOf("sleep", "x"), s.byHand(now, utc).also { assertNull(it.second) }.first.map { it.id }.sorted())
            assertEquals(Tap.PICK_MODE, s.tryLock(true, now, utc, "h").second)
            val locked = s.tryLock(true, now, utc, "sleep").first
            assertEquals("sleep", locked.reasons.single { it.byHand }.mode)
            assertEquals("and every time after that", Tap.PICK_MODE, locked.unlockForNow(now + 1000).tap("k", true, now + 2000, utc).second)
        }
        assertEquals("the headphones still lock it", "h", first.copy(connected = setOf("H")).reconcile(now, utc).reasons.single().mode)

        // A surprise lock that began in the meantime isn't given away, but it isn't lost either.
        val block = generateSequence(now) { it + 60_000 }.first { stranded.on(it) && stranded.blockAt(it, utc) != null && stranded.blockAt(it - 60_000, utc) == null }
        val before = first.three().lock(block - 120_000, "sleep").unlockForNow(block - 120_000).reconcile(block, utc)
        assertEquals(before to Tap.PICK_MODE, before.tap("k", true, block, utc))
        assertEquals(listOf("sleep", "x"), before.tryLock(true, block, utc, "sleep").first.reconcile(block, utc).reasons.map { it.mode }.sorted())

        // Once Sleep's own times have begun, there is nothing to ask.
        val evening = at("2026-12-24T21:55"); val later = at("2026-12-24T22:01")
        assertTrue("sleep" in first.three().lock(evening, "x").unlockForNow(evening).tap("k", true, later, utc).first.reasons.map { it.mode })
    }

    @Test fun modesForADeviceAreNotForLockingByHand() {
        val now = at("2026-12-24T17:48")
        val gym = Mode("g", "Gym", setOf("music"))
        val s = base.copy(schedules = emptyList(), modes = listOf(gym), cars = listOf(Car("W", "Watch", "g")))
        assertEquals("only with its device", s to Tap.NO_APPS, s.tap("k", true, now, utc))
        assertEquals("paused is still for its device", s.pauseMode(gym, now + 86_400_000L, now, utc).usable, emptyList<Mode>())
        val timed = s.copy(schedules = listOf(mwf.copy(mode = "g")))
        assertEquals("with times too, it can be used by hand", Tap.PICK_MODE, timed.tap("k", true, at("2026-12-22T20:00"), utc).second)
        assertEquals("no device, no times", listOf("g"), s.copy(cars = emptyList()).usable.map { it.id })
    }

    @Test fun savingAScheduleInItsHoursLeavesTimeToFinish() {
        val now = at("2026-12-21T12:00")
        val s = base.saveSchedule(mwf, now, utc).reconcile(now, utc)
        assertFalse(s.locked); assertEquals(1, s.held(now, utc).size)
        assertTrue("the next day it starts by itself", s.reconcile(at("2026-12-23T12:00"), utc).locked)
        // During a timed unlock there's nothing to ask: it starts with the rest.
        val paused = base.lock(now).unlockForNow(now).saveSchedule(mwf, now, utc).reconcile(now, utc)
        assertFalse(paused.locked); assertTrue(paused.held(now, utc).isEmpty()); assertEquals(at("2026-12-21T17:00"), paused.reconcile(now + DEFAULT_UNLOCK * 60_000L, utc).reasons.single().until)
        assertFalse("back on after a lost tag", s.copy(autoOff = true).automaticOn(now, utc).reconcile(now, utc).locked)
        assertFalse("not in its hours", base.saveSchedule(mwf, at("2026-12-22T12:00"), utc).dismissed.isNotEmpty())
    }

    @Test fun saysWhichModesLockAndInWhichOrderTheyEnd() {
        use24Hour = false
        fun at(h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 24, h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s = State(modes = listOf(Mode("w", "Work"), Mode("x", "Hideaway")))
        fun line(vararg r: Pair<String, Long?>) = s.copy(reasons = r.mapIndexed { i, (m, end) -> Reason("r$i", "", end, m) }).lockLine
        assertEquals("Locked in Work mode until 5:00 PM.", line("w" to at(17)))
        assertEquals("Locked in Work mode until you unlock.", line("w" to null))
        assertEquals("Locked in Hideaway mode until 1:45 PM, then Work mode until 5:00 PM.", line("w" to at(17), "x" to at(13, 45)))
        assertEquals("Locked in Hideaway mode until 1:45 PM, then Work mode until you unlock.", line("w" to null, "x" to at(13, 45)))
        assertEquals("a mode that locks twice ends once", "Locked in Work mode until you unlock.", line("w" to at(17), "w" to null))
        assertEquals("Locked in Work mode and Hideaway mode until 5:00 PM.", line("w" to at(17), "x" to at(17)))
        assertEquals("Locked in Hideaway mode until 1:45 PM, then Driving mode until you unlock.", line(DRIVING to null, "x" to at(13, 45)))
        val hand = s.copy(reasons = listOf(Reason("schedule:a:${at(9)}", "", at(17), "w"))).lock(at(12), "x")
        assertEquals("Locked in Work mode until 5:00 PM, then Hideaway mode until you unlock.", hand.lockLine)
        assertEquals("Locked in Work mode until 5:00 PM.", hand.copy(reasons = hand.reasons.drop(1)).lockLine)
        assertEquals("Sleep mode", modeName("Sleep Mode"))
        assertEquals(listOf("less than a minute", "1 minute", "12 minutes", "1 hour", "2 hours 1 minute"), listOf(0L, 1, 12, 60, 121).map(::longLabel)); use24Hour = true
    }

    @Test fun aSurpriseLockIsNeverGivenAway() {
        val r = Schedule("r", DayOfWeek.entries.toSet(), 540, 1020, total = 120, longest = 30, seed = 3)
        val lock = r.blocksOn(LocalDate.parse("2026-12-24"), utc).first()
        val saved = base.saveSchedule(r, lock.start, utc)
        for (idle in listOf(saved.reconcile(lock.start, utc), base.copy(schedules = listOf(r)).reconcile(lock.start, utc).unlock().reconcile(lock.start, utc))) {
            assertFalse(idle.locked); assertTrue(idle.held(lock.start, utc).isEmpty())
            assertEquals("asks all the same", Tap.PICK_MODE, idle.added(Suggestion.HIDEAWAY, "z").tap("k", true, lock.start, utc).second)
            assertEquals("the same words as at any other time", idle.byHand(lock.start - 1, utc), idle.byHand(lock.start, utc))
            assertNull("by hand it stays until the tag", idle.tryLock(true, lock.start, utc, FIRST_MODE).first.reasons.single { it.id == "manual" }.until)
        }
        val paused = base.lock(lock.start).unlockForNow(lock.start)
        assertEquals("nor as something on hold", 1, paused.saveSchedule(r, lock.start, utc).paused(lock.start, utc).size)
    }

    @Test fun suggestionsLockNothingByThemselves() {
        val empty = State(keys = base.keys)
        Suggestion.entries.forEach { sug ->
            val s = empty.addMode(sug, "new")
            assertEquals(sug.title, s.modes.single().name); assertEquals(s.modes.single(), s.current)
            assertTrue(s.schedules.isEmpty()); assertFalse(s.reconcile(1, utc).locked)
        }
        assertEquals("a second one is added", 2, empty.addMode(Suggestion.WORK, "a").addMode(Suggestion.SLEEP, "b").modes.size)
        val used = base.addMode(Suggestion.SLEEP, "n1").addMode(Suggestion.SLEEP, "n2").addMode(null, "n3", "Gym")
        assertEquals(base.modes.size + 3, used.modes.size)
        assertEquals("Sleep 2", used.mode("n2").name)
        assertEquals(base.current.id, used.current.id)
        assertEquals(used, State.fromJson(used.toJson()))
    }

    @Test fun aNewScheduleStartsFromItsMode() {
        val s = State().addMode(Suggestion.WORK, "w").addMode(Suggestion.SLEEP, "s").addMode(null, "b", "Sleep")
        assertEquals(DayOfWeek.entries.take(5).toSet(), s.startSchedule(FIRST_MODE).days)
        assertEquals(listOf(22 * 60, 8 * 60, 7), s.startSchedule("s").let { listOf(it.from, it.to, it.days.size) })
        assertEquals(listOf(540, 1020, 5), s.startSchedule("b").let { listOf(it.from, it.to, it.days.size) })
        assertEquals("b", s.startSchedule("b").mode)
        assertEquals(listOf(false, false, false, true), listOf(" ", "work", "Driving", "Works").map(s::nameFree)); assertTrue(State().nameFree("Work"))
        assertFalse("built in", State().nameFree("Headphones"))
    }

    @Test fun suggestedSleepRunsThroughTheNight() {
        val s = base.added(Suggestion.SLEEP, "n").run { copy(modes = modes.map { if (it.id == "n") it.pick(setOf("clock")) else it }, schedules = listOf(Suggestion.SLEEP.schedule("n")!!)) }
        assertFalse(s.reconcile(at("2026-12-21T21:59"), utc).locked)
        assertTrue(s.reconcile(at("2026-12-22T03:00"), utc).locked)
        assertFalse(s.reconcile(at("2026-12-22T08:01"), utc).locked)
    }

    @Test fun aQuietModeIsQuietWheneverItIsOn() {
        val night = at("2026-12-22T03:00"); val s = base.added(Suggestion.SLEEP, "n").run { copy(modes = modes.map { if (it.id == "n") it.copy(name = "Night night", draft = false) else it }, schedules = listOf(Suggestion.SLEEP.schedule("n"))) }
        assertTrue("a new Sleep comes that way", s.mode("n").run { quiet && dark && !gray })
        assertFalse("not on yet", s.reconcile(at("2026-12-21T21:59"), utc).quietNow(at("2026-12-21T21:59"), utc))
        val on = s.reconcile(night, utc)
        assertTrue(on.quietNow(night, utc)); assertTrue(on.darkNow(night, utc))
        assertTrue("a timed unlock is still night", on.unlockForNow(night).quietNow(night, utc))
        assertFalse("ended for tonight", on.unlock().reconcile(night, utc).quietNow(night, utc))
        assertTrue("in the car too", on.copy(cars = listOf(Car("C", "Car", DRIVING)), drivingFilled = true).connect(setOf("C"), night, utc).quietNow(night, utc))
        val own = base.addMode(null, "m", "Sleep").editMode("m") { it.copy(draft = false) }.lock(night, "m")
        assertFalse("one of your own starts without", own.quietNow(night, utc))
        own.editMode("m") { it.copy(quiet = true, gray = true) }.let { assertTrue(it.quietNow(night, utc)); assertFalse(it.darkNow(night, utc)); assertTrue(it.grayNow) }
        assertTrue("any mode, not only Sleep", s.editMode("n") { it.copy(quiet = false) }.reconcile(night, utc).run { !quietNow(night, utc) && darkNow(night, utc) })
        val old = State.fromJson(base.copy(modes = listOf(Mode("o", "Sleep", setOf("a")))).toJson()).editMode("o") { it.copy(name = "Bed") }
        assertTrue("older ones keep it once renamed", State.fromJson(old.toJson()).mode("o").isSleep)
    }

    /** Up to 0.32, Do Not Disturb and black and white were settings of Sleep alone. */
    @Test fun oldNightSettingsMoveToSleep() {
        val old = org.json.JSONObject(base.copy(modes = listOf(Mode("d", "Daytime", setOf("a"), Suggestion.SIMPLE.name), Mode("n", "Bed", setOf("a"), Suggestion.SLEEP.name))).toJson()).apply {
            getJSONArray("modes").let { m -> for (i in 0 until m.length()) for (k in listOf("quiet", "dark", "gray")) m.getJSONObject(i).remove(k) }
            put("night", true); put("gray", true)
        }
        val s = State.fromJson(old.toString())
        assertEquals(listOf(false, false), s.mode("d").run { listOf(quiet, gray) }); assertEquals(listOf(true, true), s.mode("n").run { listOf(quiet, gray) })
        assertEquals(s, State.fromJson(s.toJson()))
    }

    @Test fun aWifiPasswordPageStaysOpenAndNoOther() {
        fun page(name: String) = android.content.ComponentName("com.android.settings", "com.android.settings.$name")
        val sub = page("SubSettings"); val wifi = page("Settings\$WifiSettingsActivity")
        Cover.WifiPath().run { assertFalse("from nowhere", opens(sub, 1)) }
        Cover.WifiPath().run { opens(wifi, 1); assertTrue(opens(sub, 2)); assertTrue("still the same page", opens(sub, 2)); assertFalse("one page further", opens(sub, 3)) }
        Cover.WifiPath().run { opens(wifi, 1); opens(android.content.ComponentName("com.example", "com.example.Main"), 2); assertFalse("by way of another app", opens(sub, 3)) }
        Cover.WifiPath().run { opens(wifi, 1); assertFalse(opens(page("Settings"), 2)); assertFalse(opens(sub, 3)) }
    }

    @Test fun samsungGetsARoutineItCanRead() {
        for (e in Samsung.Effect.entries) {
            val file = Samsung.file(e)
            val head = org.json.JSONObject(String(file, 0, 512).trimEnd('\u0000')); val size = head.getInt("body_size")
            val body = org.json.JSONObject(String(file, 512, size))
            assertEquals(e.routine, body.getString("name")); assertEquals(1, body.getJSONArray("actions").length())
            assertEquals("manual_execute", body.getJSONArray("conditions").getJSONObject(0).getString("tag"))
            assertEquals(file.size, 512 + size + head.getInt("footer_size"))
            org.json.JSONObject(String(file, 512 + size, head.getInt("footer_size")))
        }
    }

    @Test fun onlyAnEmptyTagIsEmpty() {
        val note = tagNote("io.github.skerryapp.skerry")
        assertTrue(isEmpty(null)); assertFalse(isEmpty(note)); assertTrue(note.byteArrayLength < 60)
        assertTrue(isEmpty(android.nfc.NdefMessage(android.nfc.NdefRecord(android.nfc.NdefRecord.TNF_EMPTY, null, null, null))))
    }

    @Test fun anEmergencyUnlockHasToBeTyped() {
        assertTrue(listOf("unlock", "Unlock ", "UNLOCK").all(::saysUnlock)); assertFalse(listOf("", "unloc", "un lock", "unlocked").any(::saysUnlock))
    }

    private fun at(id: String, days: List<Int>, from: Int, to: Int, mode: String = "w", total: Int = 0) =
        Schedule(id, days.map { DayOfWeek.of(it) }.toSet(), from * 60, to * 60, total, 30, 1, mode)

    @Test fun wholeTimeHoursCannotOverlap() {
        val work = at("a", listOf(1, 2, 3, 4, 5), 9, 17)
        fun meets(other: Schedule) = work.overlaps(other).also { assertEquals("either way round", it, other.overlaps(work)) }
        assertTrue("Thursday at work", meets(at("b", listOf(4), 10, 11))); assertTrue(meets(at("b", listOf(4), 16, 20))); assertTrue(meets(at("b", listOf(4), 9, 17)))
        assertFalse("Saturday", meets(at("b", listOf(6), 9, 17))); assertFalse("right after", meets(at("b", listOf(1), 17, 20))); assertFalse("right before", meets(at("b", listOf(1), 7, 9)))
        assertTrue("from the night before", meets(at("b", listOf(1), 22, 10))); assertFalse("Friday night", meets(at("b", listOf(5), 22, 10)))
        assertTrue("Sunday night runs into Monday", meets(at("b", listOf(7), 22, 10))); assertFalse(meets(at("b", listOf(7), 22, 9)))
        assertTrue("a whole day", meets(at("b", listOf(7), 10, 10))); assertFalse("no days", meets(at("b", emptyList(), 0, 0)))
        val stranded = at("s", (1..7).toList(), 9, 21, "x", 120)
        assertFalse("surprises may come at any time", meets(stranded)); assertFalse(stranded.overlaps(stranded.copy(id = "t")))

        val s = base.copy(modes = listOf(Mode("w", "Work", setOf("m")), Mode("z", "Sleep", setOf("m")), Mode("x", "Hideaway")), schedules = listOf(work, stranded))
        assertEquals(listOf(work), s.clashes(at("b", listOf(4), 9, 12, "z"))); assertEquals("within one mode too", listOf(work), s.clashes(at("b", listOf(4), 9, 12)))
        assertEquals("not with itself", emptyList<Schedule>(), s.clashes(work.copy(from = 8 * 60))); assertEquals(emptyList<Schedule>(), s.clashes(stranded))
        assertEquals("switched off, but it comes back", 1, s.pauseMode(s.modes[0], 9_999_999_999_999, 0, utc).clashes(at("b", listOf(4), 9, 12, "z")).size)
    }

    @Test fun anotherTimeStartsOnFreeDays() {
        val s = State().addMode(Suggestion.WORK, "w").run { copy(schedules = listOf(startSchedule("w"))) }
        val next = s.anotherTime(s.modes[0].id)
        assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), next.days); assertEquals(emptyList<Schedule>(), s.clashes(next))
        assertEquals("locks every day, so ask", emptySet<DayOfWeek>(), base.addMode(Suggestion.SLEEP, "z").run { copy(schedules = listOf(startSchedule("z"))) }.anotherTime("z").days)
    }

    @Test fun oldOverlapsKeepWorking() {
        val work = at("a", listOf(1, 2, 3, 4, 5), 9, 17); val gym = at("b", listOf(1), 12, 13, "z")
        val was = base.copy(modes = listOf(Mode("w", "Work", setOf("m", "n")), Mode("z", "Gym", setOf("m"))), schedules = listOf(work, gym))
        val s = State.fromJson(was.toJson())
        assertEquals(was, s)
        val noon = s.reconcile(at("2026-12-21T12:30"), utc)
        assertEquals(2, noon.reasons.size); assertEquals(setOf("m"), noon.open)
        assertEquals(1, noon.reconcile(at("2026-12-21T13:00"), utc).reasons.size)
    }

    /** Set up and saved. */
    private fun State.added(kind: Suggestion, id: String) = addMode(kind, id).let { s -> s.editMode(s.modes.last().id) { it.copy(draft = false) } }

    @Test fun aHalfMadeModeNeverLocks() {
        val t = at("2026-12-21T08:58"); val nine = at("2026-12-21T09:01")
        val had = base.copy(modes = listOf(Mode("w", "Work", setOf("m"))), selected = "w", schedules = emptyList())
        for (kind in Suggestion.entries + null) {
            val new = had.addMode(kind, "n").saveSchedule(at("a", listOf(1), 9, 17, "n"), t, utc).editMode("n") { it.pick(setOf("x")) }
            // As it would be found after the app was closed halfway.
            val left = State.fromJson(new.toJson()).reconcile(nine, utc)
            assertFalse("$kind", left.locked); assertEquals(listOf("w"), left.usable.map { it.id })
            assertEquals("thrown away", had, new.dropDraft("n"))
            val saved = left.saveMode("n", nine, utc)
            assertFalse("its hours began meanwhile, so it asks first", saved.reconcile(nine, utc).locked); assertEquals(1, saved.ready(nine, utc).size)
            assertTrue(saved.startReady(nine, utc).locked)
        }
        assertEquals("only one mode", State(), State().addMode(Suggestion.WORK, "x").saveSchedule(at("a", listOf(1), 9, 17, FIRST_MODE), t, utc).dropDraft(FIRST_MODE))
        assertEquals("a saved one stays", had, had.dropDraft("w"))
    }

    @Test fun aModesTimesSwitchOffTogether() {
        val work = at("a", listOf(1, 2, 3, 4, 5), 9, 17); val extra = at("b", listOf(6), 9, 12); val sleep = at("c", (1..7).toList(), 22, 8, "z")
        val s = base.copy(modes = listOf(Mode("w", "Work", setOf("m")), Mode("z", "Sleep", setOf("m"))), schedules = listOf(work, extra, sleep))
        val t = at("2026-12-21T10:00"); val until = offFor(2, t, utc)
        val off = s.pauseMode(s.modes[0], until, t, utc)
        assertEquals(listOf(until, until, 0L), off.schedules.map { it.offUntil }); assertFalse(off.reconcile(t, utc).locked)
        val on = off.pauseMode(s.modes[0], 0, t, utc)
        assertEquals(s.schedules, on.schedules)
        assertFalse("asks before it locks", on.reconcile(t, utc).locked); assertEquals(listOf(work), on.ready(t, utc))
    }

    @Test fun aSurpriseLockAlwaysSaysItsEnd() {
        val s = base.copy(modes = listOf(Mode("x", "Hideaway", suggestion = Suggestion.HIDEAWAY.name)), schedules = listOf(Suggestion.HIDEAWAY.schedule("x")), reasons = emptyList())
        val start = at("2026-12-21T09:00")
        val locked = (0L until 720L).map { s.reconcile(start + it * 60_000, utc) }.filter { it.locked }
        assertEquals(120, locked.size)
        locked.forEach { assertTrue(it.lockLine, Regex("Locked in Hideaway mode until \\d.*").matches(it.lockLine)) }
    }

    @Test fun deletingTheLastModeStartsOver() {
        val t = at("2026-12-21T10:00"); val work = at("a", listOf(1), 9, 17)
        val s = base.copy(modes = listOf(Mode("w", "Work", setOf("m"))), selected = "w", schedules = listOf(work), cars = listOf(Car("H", "Buds", "w"), Car("C", "My car", DRIVING)), connected = setOf("H"))
        val none = s.deleteMode("w")
        assertTrue(none.noMode); assertEquals(emptyList<Schedule>(), none.schedules); assertEquals(listOf("C"), none.cars.map { it.address })
        assertFalse(none.reconcile(t, utc).locked); assertEquals(Tap.NO_APPS, none.tryLock(true, t, utc).second)
        assertEquals(none, State.fromJson(none.toJson())); assertEquals(listOf("Work"), none.addMode(Suggestion.WORK, "n").modes.map { it.name })
        val hold = s.reconcile(t, utc).unlockForNow(t)
        assertTrue("comes back, so not now", hold.onHold(hold.modes[0], t, utc))
        assertFalse("ended", hold.chooseUnlock(null).let { it.onHold(it.modes[0], t, utc) })
        val hand = s.copy(schedules = emptyList(), connected = emptySet()).lock(t, "w").unlockForNow(t); assertTrue(hand.onHold(hand.modes[0], t, utc))
    }

    @Test fun pausingAModeCoversItsDevices() {
        val t = at("2026-12-21T10:00"); val until = t + 86_400_000
        val s = base.copy(modes = listOf(Mode("w", "Work", setOf("m"))), listening = Mode(LISTENING, "Headphones", setOf("m")), schedules = emptyList(), connected = setOf("H", "B"),
            cars = listOf(Car("H", "Buds", LISTENING), Car("B", "Speaker", "w"), Car("C", "My car", DRIVING)))
        val off = s.pauseMode(s.listening, until, t, utc)
        assertEquals("only its own", listOf(until, 0L, 0L), off.cars.map { it.offUntil })
        assertEquals(1, off.reconcile(t, utc).reasons.size); assertEquals("goes on by itself", 2, off.reconcile(until, utc).reasons.size)
        assertEquals(s, off.pauseMode(s.listening, 0, t, utc))
    }

    /** Up to 0.17 Headphones was one of the modes. Updating can come at any moment, also during its lock. */
    @Test fun headphonesFromBeforeKeepEverything() {
        fun load(s: State) = State.fromJson(org.json.JSONObject(s.toJson()).apply { remove("listening"); remove("listeningFilled") }.toString())
        val h = Mode("h", "Headphones", setOf("music"), "HEADPHONES"); val w = Mode("w", "Work", setOf("mail"), "WORK"); val time = mwf.copy(mode = "h")
        val was = base.copy(modes = listOf(h, w), selected = "h", schedules = listOf(time), connected = setOf("H"), cars = listOf(Car("H", "Buds", "h", 5), Car("S", "Speaker", "w"), Car("C", "Ford", DRIVING)))
        val now = load(was)
        assertEquals(listOf(w), now.modes); assertEquals("w", now.selected); assertTrue(now.listeningFilled)
        assertEquals(Mode(LISTENING, "Headphones", setOf("music")), now.listening)
        assertEquals("only its own devices move, and a pause stays", listOf(Car("H", "Buds", LISTENING, 5), Car("S", "Speaker", "w"), Car("C", "Ford", DRIVING)), now.cars)
        assertEquals(listOf(time.copy(mode = LISTENING)), now.schedules); assertEquals(now, State.fromJson(now.toJson()))
        assertTrue("the speaker still locks with Work", now.copy(schedules = emptyList(), connected = setOf("S")).reconcile(6, utc).isBlocked("music"))

        val free = was.copy(schedules = emptyList(), cars = was.cars.map { it.copy(offUntil = 0) })
        val locked = load(free.copy(reasons = listOf(Reason("car:H", "Connected to Buds", null, "h")), lockedAt = 3))
        val on = locked.reconcile(9, utc)
        assertEquals(locked.reasons, on.reasons); assertEquals("Locked in Headphones mode.", on.lockLine); assertEquals(3, on.lockedAt); assertFalse(on.isBlocked("music")); assertTrue(on.isBlocked("mail"))
        assertFalse(on.copy(connected = emptySet()).reconcile(10, utc).locked)

        assertTrue("it was the only one", load(free.copy(modes = listOf(h))).let { it.noMode && it.copy(connected = setOf("H")).reconcile(9, utc).locked })
        assertEquals("renamed", setOf("music"), load(free.copy(modes = listOf(w, h.copy(name = "Tunes")))).listening.allowed)
        assertEquals("from before 0.9", setOf("music"), load(free.copy(modes = listOf(w, h.copy(suggestion = "")))).listening.allowed)
        val mine = h.copy(suggestion = "OWN"); assertEquals("one of your own that only has the name", listOf(w, mine), load(free.copy(modes = listOf(w, mine))).modes)
        load(free.copy(modes = listOf(w, h.copy(draft = true)))).let { assertFalse("never finished", it.reconcile(9, utc).locked); assertEquals(listOf("S", "C"), it.cars.map { c -> c.address }); assertTrue(it.listening.filled) }
        assertFalse("never had it", load(free.copy(modes = listOf(w), cars = emptyList())).listeningFilled)
        // The same in a setup file from before.
        val file = org.json.JSONObject(was.setupFile()).apply { remove("listening"); remove("listeningFilled") }.toString()
        assertEquals(setOf("music"), base.copy(listening = Mode(LISTENING, "Headphones", setOf("x")), listeningFilled = true).withSetup(file, 1, utc)!!.listening.allowed)
    }

    @Test fun aModeCountsItsApps() {
        fun line(n: Int, id: String = "s", draft: Boolean = false) = allowedLine(Mode(id, "Sleep", (1..n).map { "a$it" }.toSet(), draft = draft))
        assertEquals(listOf("No apps are allowed in Sleep mode.", "1 app is allowed in Sleep mode.", "3 apps are allowed in Sleep mode."), listOf(0, 1, 3).map { line(it) })
        assertEquals("2 apps are allowed with headphones and speakers.", line(2, LISTENING)); assertEquals("Nothing is ticked yet.", line(0, draft = true))
    }

    @Test fun timeIsCountedForEachApp() {
        fun e(t: Long, k: UseEvent.Kind, s: String = "") = UseEvent(t, k, s)
        val open = UseEvent.Kind.OPEN; val close = UseEvent.Kind.CLOSE
        val events = listOf(e(50, open, "maps/A"), e(120, close, "maps/A"), e(130, open, "chat/A"), e(140, open, "chat/B"), e(141, close, "chat/A"), e(160, open, "maps/A"), e(180, UseEvent.Kind.SCREEN_OFF), e(190, open, "chat/B"))
        // The day runs from 100 to 200. Locked from 110 to 135, and from 170 on.
        val locks = listOf(Span(110, 135), Span(170, 300))
        assertEquals(listOf(AppTime("chat", 60, 25), AppTime("maps", 40, 20)), appTimes(events, locks, Span(100, 200), 250))
        assertEquals("still open now", listOf(AppTime("chat", 50, 50)), appTimes(events, locks, Span(200, 300), 250))
        assertTrue(appTimes(events, locks, Span(0, 50), 250).isEmpty())
        val h = 3_600_000L; val use = listOf(e(8 * h + h / 2, open, "chat/A"), e(10 * h, close, "chat/A"))
        assertEquals("by hour", listOf(8 to AppTime("chat", h / 2, 0), 9 to AppTime("chat", h, h / 4)), hourlyTimes(use, listOf(Span(9 * h, 9 * h + h / 4)), Span(0, 24 * h), 24 * h, utc))
    }

    @Test fun onlyWhatPlaysIsForListening() {
        for ((what, kind) in listOf("headphones" to 0x0418, "earbuds" to 0x0404, "speaker" to 0x0414, "portable speaker" to 0x041C)) assertTrue(what, playsSound(kind, emptyList()))
        for ((what, kind) in listOf("car stereo" to 0x0420, "hands-free kit" to 0x0408, "watch" to 0x0704, "phone" to 0x020C, "laptop" to 0x010C, "says nothing" to 0x1F00)) assertFalse(what, playsSound(kind, listOf("180d")))
        assertTrue("earbuds that don't say what they are", playsSound(0x1F00, listOf("180f", "110B"))); assertFalse("a watch that plays music", playsSound(0x0704, listOf("110b")))
        val s = base.copy(cars = listOf(Car("H", "Buds", LISTENING, 7)))
        assertEquals("waits with the others", Car("S", "Speaker", LISTENING, 7), s.listenWith(Car("S", "Speaker"), true).cars.last())
        assertEquals("one device, one use", listOf(Car("S", "Speaker", LISTENING)), base.copy(cars = listOf(Car("S", "Speaker", "work"))).listenWith(Car("S", "Speaker"), true).cars)
        assertTrue(s.listenWith(s.cars[0], false).cars.isEmpty())
    }

    /** At work, then off in the car or for a walk with headphones on. */
    @Test fun carAndHeadphonesDuringWork() {
        use24Hour = false
        val s = base.copy(
            modes = listOf(Mode("w", "Work", setOf("mail", "podcast"))), listening = Mode(LISTENING, "Headphones", setOf("podcast", "music")), schedules = listOf(mwf.copy(from = 540, to = 1020, mode = "w")),
            cars = listOf(Car("H", "Buds", LISTENING), Car("C", "My car", DRIVING)), driving = base.driving.pick(setOf("maps", "music")),
        )
        val t = at("2026-12-21T10:00"); val work = s.reconcile(t, utc)
        assertEquals("Locked in Work mode until 5:00 PM.", work.lockLine)
        fun State.opens() = listOf("mail", "podcast", "music", "maps").filter { !isBlocked(it) }
        val walk = work.copy(connected = setOf("H")).reconcile(t + 1, utc)
        assertEquals("Locked in Work mode until 5:00 PM, with Headphones.", walk.lockLine); assertEquals("Work's and the headphones'", listOf("mail", "podcast", "music"), walk.opens())
        val drive = work.copy(connected = setOf("C")).reconcile(t + 1, utc)
        assertEquals("Locked in Driving mode.", drive.lockLine); assertEquals("only what's ticked under Driving", listOf("music", "maps"), drive.opens())
        for (it in listOf(walk, drive)) {
            assertEquals(it.opens().toSet(), it.open)
            val after = it.copy(connected = emptySet()).reconcile(t + 2, utc)
            assertEquals("Locked in Work mode until 5:00 PM.", after.lockLine); assertEquals(listOf("mail", "podcast"), after.opens())
        }
        val evening = walk.reconcile(at("2026-12-21T17:00"), utc)
        assertEquals("Locked in Headphones mode.", evening.lockLine); assertEquals(listOf("podcast", "music"), evening.opens())
    }

    /** Headphones open their apps in every mode but Hideaway, whichever came first, and a restart changes nothing. */
    @Test fun headphonesAddTheirApps() {
        val apps = listOf("mail", "podcast", "music", "maps", "game")
        val kinds = listOf(Mode("w", "Work", setOf("mail")), Mode("s", "Sleep", setOf("podcast"), Suggestion.SLEEP.name), Mode("n", "Mine", emptySet(), "OWN"), Mode("x", "Hideaway", suggestion = Suggestion.HIDEAWAY.name), Mode("b", "Beach", suggestion = Suggestion.HIDEAWAY.name))
        val s = base.copy(modes = kinds, listening = Mode(LISTENING, "Headphones", setOf("podcast", "music")), schedules = emptyList(), reasons = emptyList(), alwaysOn = emptySet(), driving = base.driving.pick(setOf("maps")),
            cars = listOf(Car("H", "Buds", LISTENING), Car("C", "My car", DRIVING), Car("B", "Speaker", "w")))
        val t = at("2026-12-21T10:00")
        fun State.with(vararg on: String) = State.fromJson(copy(connected = on.toSet()).reconcile(t, utc).toJson()).reconcile(t + 1, utc)
        fun State.opens() = apps.filter { !isBlocked(it) }.toSet().also { assertEquals(open, it) }
        assertEquals(setOf("podcast", "music"), s.with("H").opens()); assertEquals("each adds its own", setOf("mail", "podcast", "music"), s.with("H", "B").opens())
        for (m in kinds) {
            val added = if (m.everything) emptySet() else setOf("podcast", "music")
            val alone = s.lock(t, m.id); val line = alone.with().lockLine
            val lists = mapOf(
                "before" to alone.with("H"), "after" to s.with("H").lock(t, m.id).with("H"),
                "by surprise" to s.copy(schedules = listOf(Schedule("r", DayOfWeek.entries.toSet(), 0, 1439, 700, 240, 3, m.id))).with("H").let { it.copy(reasons = it.reasons.filter { r -> r.connected } + Reason("r", "Surprise lock", t + 9, m.id)) },
            )
            for ((how, both) in lists) {
                assertEquals("${m.name} $how", m.allowed + added, both.opens()); assertEquals(both.lockLine, !m.everything, both.lockLine.endsWith(", with Headphones."))
            }
            assertEquals(if (m.everything) line else line.dropLast(1) + ", with Headphones.", alone.with("H").lockLine)
            val later = alone.copy(schedules = listOf(mwf.copy(from = 720, to = 780, mode = "x"))); if (m.id == "w") { use24Hour = true; assertEquals("Locked in Work mode until 12:00, with Headphones.", later.with("H").lockLine); assertEquals("Locked in Work mode until 12:00, then Hideaway mode until 13:00.", later.with().lockLine) }
            assertEquals("off again", line, alone.with("H").with().lockLine); assertEquals("Locked in Driving mode.", alone.with("H", "C").lockLine); assertFalse(alone.with("C").hideaway)
            assertEquals("${m.name} taken off", m.allowed, alone.with("H").with().opens()); assertEquals("and on again", m.allowed + added, alone.with("H").with().with("H").opens())
            assertEquals("${m.name} in the car", setOf("maps"), alone.with("H", "C").opens())
        }
    }

    @Test fun endingALockLeavesLaterOnesAlone() {
        use24Hour = true
        val random = Schedule("r", DayOfWeek.entries.toSet(), 9 * 60, 17 * 60, 300, 45, 7, "default")
        val night = Schedule("n", DayOfWeek.entries.toSet(), 22 * 60, 9 * 60, mode = "default")
        val s = base.copy(modes = listOf(Mode("default", "Sleep")), schedules = listOf(random, night))
        val (first, second) = random.blocksOn(LocalDate.of(2026, 12, 21), utc)
        val now = first.start + 60_000
        val open = s.reconcile(now, utc).unlockForNow(now)
        val held = open.paused(now, utc)
        assertEquals(listOf(first.end), held.map { it.until })
        val ended = open.chooseUnlock(null)
        assertFalse(ended.reconcile(first.end - 1, utc).locked)
        assertTrue("the next surprise lock still comes", ended.reconcile(first.end, utc).reconcile(second.start, utc).locked)
        assertTrue("so does the night", ended.reconcile(at("2026-12-21T22:00"), utc).locked)
        assertEquals("Sleep" to at("2026-12-21T22:00"), ended.nextFixed(now, utc)!!.let { it.first.name to it.second })
        assertEquals("Next: Sleep mode, today at ${clock(at("2026-12-21T22:00"))}. Sleep mode can still lock it by surprise.", laterLabel(ended, now, utc))
        assertEquals("End Sleep mode early", endLabel(open, held))
        assertEquals("no end of its own", "End Sleep mode", endLabel(open, listOf(Reason("manual", "", null, "default"))))
        assertEquals("End Sleep mode and Driving", endLabel(open, held + Reason("car", "", null, DRIVING)))
        val none = base.copy(schedules = emptyList(), cars = emptyList())
        assertEquals("Stays unlocked until you lock it.", laterLabel(none, now, utc))
        val car = Car("H", "Headphones", "default"); val all = ended.copy(cars = listOf(car, car.copy(address = "C", mode = DRIVING)), schedules = listOf(random))
        assertEquals("Sleep mode can still lock it by surprise, and so can your connected devices and car's Bluetooth.", laterLabel(all, now, utc))
        assertEquals("Your headphones and car's Bluetooth can still lock it.", laterLabel(all.copy(cars = all.cars.map { if (it.mode == DRIVING) it else it.copy(mode = LISTENING) }, schedules = emptyList()), now, utc))
        assertEquals("Unlocked for the rest of this drive.", laterLabel(none.copy(cars = listOf(car.copy(mode = DRIVING))), now, utc, driving = true))
        assertEquals("This lock will be over by then.", relockLabel(held, first.end))
        // One that starts during a timed unlock isn't given away.
        assertTrue(s.copy(reasons = emptyList()).lock(first.start - 60_000).unlockForNow(first.start - 60_000).paused(first.start + 1, utc).none { it.id.startsWith("schedule") })
    }

    @Test fun switchedOffComesBackByItself() {
        val time = at("2026-12-21T10:00")
        assertEquals(at("2026-12-22T10:00"), offFor(1, time, utc)); assertEquals(at("2026-12-28T10:00"), offFor(99, time, utc))
        val s = base.copy(schedules = listOf(mwf)); val off = s.copy(schedules = listOf(mwf.copy(offUntil = offFor(2, time, utc))))
        assertTrue(s.reconcile(time, utc).locked); assertFalse(off.reconcile(time, utc).locked)
        assertFalse(off.reconcile(at("2026-12-23T09:59"), utc).locked)
        assertTrue("back in the middle of its hours", off.reconcile(at("2026-12-23T10:00"), utc).locked)
        assertEquals(at("2026-12-23T10:00"), off.nextFixed(time, utc)!!.second)
        assertEquals(off, State.fromJson(off.toJson()))
        val away = s.copy(schedules = listOf(mwf.copy(total = 60, offUntil = offFor(7, time, utc))))
        assertEquals("What you paused goes on by itself later.", laterLabel(away, time, utc))

        val car = Car("AA", "Car", "gone")
        val driving = base.copy(connected = setOf("AA"), cars = listOf(car))
        assertTrue(driving.reconcile(1, utc).locked)
        val quiet = driving.copy(cars = driving.cars.map { it.copy(mode = "kept", offUntil = 100) })
        assertFalse(quiet.reconcile(99, utc).locked); assertTrue(quiet.deviceModes(99).isEmpty()); assertTrue(quiet.reconcile(100, utc).locked)
        assertEquals(quiet, State.fromJson(quiet.toJson()))
    }

    @Test fun setupMovesButTheLockDoesNot() {
        val now = at("2026-12-21T10:00")
        val old = base.copy(schedules = listOf(mwf.copy(offUntil = Long.MAX_VALUE)), cars = listOf(Car("AA", "Car")), alwaysOn = setOf("smoke"), islandHome = true)
            .copy(emergencyMonth = "2026-12", emergencyUsed = 4).lock(now)
        val new = State(emergencyMonth = "2026-12", emergencyUsed = 2)
        val moved = new.withSetup(old.setupFile(), now, utc)!!
        assertEquals(old.modes, moved.modes); assertEquals(old.keys, moved.keys); assertEquals(old.cars, moved.cars)
        assertEquals(setOf("smoke"), moved.alwaysOn); assertTrue(moved.islandHome)
        assertFalse(moved.locked)
        assertEquals("a file can't hand out more emergency unlocks", 2, moved.emergencyUsed)
        assertEquals("nor switch a schedule off for good", offFor(MAX_DAYS_OFF, now, utc), moved.schedules.single().offUntil)
        assertNull(new.withSetup("{}", now, utc)); assertNull(new.withSetup("not a file", now, utc))
    }

    /** The Lock tab names the next lock at a set time, and never gives a surprise away. */
    @Test fun nextLockIsShownButNoSurprise() {
        use24Hour = true; val now = at("2026-12-21T18:00"); val all = DayOfWeek.entries.toSet() // A Monday.
        val sleep = Schedule("s", all, 22 * 60, 8 * 60, mode = "s"); val hide = Schedule("x", all, 18 * 60, 21 * 60, 120, 30, 7, "x"); val work = mwf.copy(id = "w", mode = "w", from = 540, to = 1020)
        val s = base.copy(modes = listOf(Mode("w", "Work", setOf("mail")), Mode("s", "Sleep mode", setOf("podcast")), Mode("x", "Hideaway", suggestion = Suggestion.HIDEAWAY.name)), selected = "w", reasons = emptyList(), schedules = listOf(work, sleep, hide))
        fun State.next(t: Long = now) = nextLabel(this, t, utc)
        assertEquals("Sleep mode starts at 22:00.", s.next()); assertEquals("a surprise alone", null, s.copy(schedules = listOf(hide)).next()); assertEquals(null, s.copy(schedules = emptyList()).next())
        assertEquals("Work mode starts on Wednesday at 09:00.", s.copy(schedules = listOf(work, hide)).next()); assertEquals("Work mode starts tomorrow at 09:00.", s.copy(schedules = listOf(work)).next(at("2026-12-22T18:00")))
        assertEquals("nothing locks without a tag", null, s.copy(keys = emptyList()).next()); assertEquals("switched off", null, s.copy(autoOff = true).next())
        assertEquals("paused", "Work mode starts on Wednesday at 09:00.", s.pauseMode(s.modes[1], at("2026-12-28T18:00"), now, utc).next())
        val locked = s.copy(schedules = listOf(work, sleep)).lock(now, "w"); assertEquals("the lock line says it", null, locked.next()); assertEquals("so does a timed unlock", null, locked.tap("k", true, now).first.next())
        assertEquals("ended", "Sleep mode starts at 22:00.", locked.tap("k", true, now).first.chooseUnlock(null).next())
    }

    /** Getting in the car ends a timed unlock. One made in the car holds. */
    @Test fun theCarEndsATimedUnlock() {
        val t = at("2026-12-21T10:00"); val min = 60_000L
        val s = base.copy(modes = listOf(Mode("w", "Work", setOf("mail"))), listening = Mode(LISTENING, "Headphones", setOf("music")), selected = "w", reasons = emptyList(), schedules = listOf(mwf.copy(from = 540, to = 1020, mode = "w")),
            driving = base.driving.pick(setOf("maps")), cars = listOf(Car("C", "Ford", DRIVING), Car("H", "Buds", LISTENING)))
        fun State.link(at: Long, vararg on: String) = connect(on.toSet(), at, utc).reconcile(at, utc)
        val work = s.reconcile(t, utc)
        for (minutes in listOf(15, 30)) for (car in listOf("C", ANDROID_AUTO)) {
            val free = work.tap("k", true, t).first.chooseUnlock(minutes).reconcile(t + min, utc); assertFalse(free.locked)
            assertFalse("headphones wait", free.link(t + 2 * min, "H").locked)
            val drive = State.fromJson(free.link(t + 2 * min, car).toJson())
            assertTrue(drive.locked); assertNull(drive.pause); assertFalse(drive.isBlocked("maps")); assertTrue(drive.isBlocked("mail")); assertEquals(t + 2 * min, drive.lockedAt)
            val out = drive.link(t + 5 * min); assertEquals("Work goes on", work.reasons, out.reasons)
            assertFalse("over meanwhile", drive.link(at("2026-12-21T17:01")).locked)
            for (off in listOf(t + 60 * min, FOREVER)) assertFalse("Driving is off", free.copy(drivingOffUntil = off).link(t + 2 * min, car).locked)
            // A passenger, whose phone the car had locked already.
            val passenger = drive.tap("k", true, t + 3 * min).first.chooseUnlock(minutes).reconcile(t + 3 * min, utc)
            assertFalse(passenger.locked); assertFalse("the other link joins", passenger.link(t + 4 * min, "C", ANDROID_AUTO).locked)
            assertFalse("one of two drops", passenger.link(t + 4 * min, "C", ANDROID_AUTO).link(t + 5 * min, "C").locked)
            assertTrue("time is up", passenger.reconcile(t + 3 * min + minutes * min, utc).locked)
            assertTrue("a new drive", passenger.link(t + 4 * min).link(t + 5 * min, car).locked)
        }
        // A lock by hand on hold comes back after the drive.
        val hand = s.copy(schedules = emptyList()).lock(t, "w"); val drive = hand.tap("k", true, t).first.link(t + min, "C")
        assertEquals("Locked in Driving mode.", drive.lockLine)
        assertEquals("Locked in Work mode until you unlock.", drive.link(t + 2 * min).lockLine)
    }

    @Test fun drivingLocksWithCarOrAndroidAuto() {
        val s = base.copy(driving = base.driving.copy(allowed = setOf("maps"))).driveWith(Car("AA", "Ford"), true)
        fun with(vararg c: String) = s.copy(connected = c.toSet())
        assertFalse(s.reconcile(1, utc).locked); assertFalse(with("headphones").reconcile(1, utc).locked)
        assertTrue(with("AA").reconcile(1, utc).locked); assertTrue(base.copy(connected = setOf(ANDROID_AUTO)).reconcile(1, utc).locked)
        assertFalse("no key yet", with("AA").copy(keys = emptyList()).reconcile(1, utc).locked)
        // A passenger ends it once, and Android Auto joining later doesn't undo that.
        val passenger = with("AA").reconcile(1, utc).tap("k", true, 2).first.chooseUnlock(null)
        assertFalse(passenger.copy(connected = setOf("AA", ANDROID_AUTO)).reconcile(3, utc).locked)
        assertTrue(passenger.copy(connected = emptySet()).reconcile(4, utc).copy(connected = setOf("AA")).reconcile(5, utc).locked)
        // Maps stay open even when a surprise lock would block them.
        val both = with("AA").reconcile(1, utc).lock(2).copy(modes = listOf(Mode("default", "D")))
        assertFalse(both.isBlocked("maps")); assertTrue(both.isBlocked("x"))
        assertTrue(both.copy(connected = emptySet()).reconcile(3, utc).isBlocked("maps"))
        for (off in listOf(100L, FOREVER)) assertFalse(with("AA").copy(drivingOffUntil = off).reconcile(99, utc).locked)
        assertTrue(with("AA").copy(drivingOffUntil = 100).reconcile(100, utc).locked)
        assertEquals(both, State.fromJson(both.toJson()))
        assertTrue(s.driveWith(Car("AA", "Ford"), false).cars.isEmpty())
    }

    @Test fun aDrivingModeFromBeforeBecomesTheBuiltInOne() {
        val old = base.copy(
            modes = listOf(Mode("default", "Daytime", allowed = setOf("a")), Mode("d", "Driving", allowed = setOf("maps", "audible"))), selected = "d",
            cars = listOf(Car("1", "Toyota", "d"), Car("2", "JBL", "default")), schedules = listOf(mwf.copy(mode = "d")),
        )
        fun load(s: State) = State.fromJson(org.json.JSONObject(s.toJson()).apply { remove("driving"); remove("drivingFilled") }.toString())
        val new = load(old)
        assertEquals(setOf("maps", "audible"), new.driving.allowed); assertTrue(new.drivingFilled)
        assertEquals(listOf("Daytime"), new.modes.map { it.name }); assertEquals("Daytime", new.current.name)
        assertEquals(listOf("Toyota"), new.drivingCars.map { it.name }); assertEquals(listOf("JBL"), new.otherCars.map { it.name })
        assertEquals("nothing is dropped", DRIVING, new.schedules.single().mode)
        assertTrue("it was the only one", load(old.copy(modes = listOf(old.modes[1]))).noMode)
        assertFalse(load(base).drivingFilled)
    }

    @Test fun strandedBecomesHideaway() {
        val lock = base.lock(1).reasons.single().copy(mode = "x")
        fun load(vararg modes: Mode) = State.fromJson(base.copy(modes = modes.toList(), selected = "x", reasons = listOf(lock), lockedAt = 5, schedules = listOf(mwf.copy(mode = "x"))).toJson())
        val stranded = Mode("x", "Stranded", suggestion = "STRANDED"); val own = Mode("o", "hideaway", setOf("a"), "OWN")
        val new = load(stranded)
        assertEquals("Hideaway", new.current.name); assertTrue(new.current.everything); assertTrue("still locked", new.hideaway)
        assertEquals(listOf(lock), new.reasons); assertEquals(5L, new.lockedAt); assertEquals(listOf(mwf.copy(mode = "x")), new.schedules)
        assertEquals("Locked in Hideaway mode until you unlock.", new.lockLine); assertEquals("only once", new, State.fromJson(new.toJson()))
        assertFalse("not offered again", Suggestion.HIDEAWAY in new.suggestions())
        assertEquals("the ticks stay", setOf("a"), load(stranded.copy(allowed = setOf("a"))).current.allowed)
        assertEquals("yours stays", "Beach", load(stranded.copy(name = "Beach")).current.name); assertTrue(load(stranded.copy(name = "Beach")).current.everything)
        assertEquals("no two alike", listOf("Stranded", "Hideaway"), load(stranded, own).modes.map { it.name })
        assertEquals(listOf("Hideaway", "Stranded"), load(stranded, stranded.copy(id = "y")).modes.map { it.name })
        assertEquals("made by you", "Stranded", load(stranded.copy(suggestion = "OWN")).current.name)
        val back = new.editMode("x") { it.copy(name = "Stranded") }
        assertEquals("your choice", "Stranded", State.fromJson(back.toJson()).current.name)
    }

    @Test fun namesReadWellWhateverTheyAre() {
        assertEquals(listOf("Gym mode", "Gym mode", "Gym mode", "GYM mode", "TV mode", "Commode mode", "Mode mode"), listOf("gym", "Gym Mode", "gym MODE", "GYM", "TV", "commode", "mode").map { Mode("m", capital(it)).spoken })
        assertEquals("Driving", State().driving.spoken); assertEquals("Headphones", State().listening.spoken)
        val before = base.copy(modes = listOf(Mode("a", "gym time", setOf("a")), Mode("b", "éveil", setOf("a"))), selected = "a")
        assertEquals("also ones from before", listOf("Gym time", "Éveil"), State.fromJson(before.toJson()).modes.map { it.name })
        assertEquals("Reading", State().addMode(null, "r", " reading ").modes.single().name)
    }

    @Test fun saysWhyAModeIsNotLocking() {
        val mwf = Schedule("s", DayOfWeek.entries.take(5).toSet(), 9 * 60, 17 * 60, mode = "w")
        val s = State(keys = listOf(Key("k", "Tag 1", "")), modes = listOf(Mode("w", "Work", setOf("c.d"))), selected = "w", schedules = listOf(mwf))
        val noon = at("2026-12-25T12:00") // A Friday.
        val locked = s.reconcile(noon, utc); assertTrue(locked.locked)
        assertNull(locked.offLabel(noon, utc)); assertNull(locked.waitingLabel(locked.mode("w"), noon, utc))
        // Tapped, then "End Work mode early".
        val pause = locked.unlockForNow(noon); assertNull("it locks again by itself", pause.offLabel(noon, utc))
        val ended = pause.chooseUnlock(null).reconcile(noon, utc)
        assertEquals("Work mode is off until 17:00, because you ended it early.", ended.offLabel(noon, utc))
        assertEquals("Ended early. Locks again on Monday at 09:00.", ended.waitingLabel(ended.mode("w"), noon, utc))
        assertEquals("kept", ended, State.fromJson(ended.toJson()))
        assertTrue(ended.start(listOf(ended.waiting(ended.mode("w"), noon, utc)!!), noon, utc).let { it.locked && it.ended.isEmpty() })
        assertTrue(ended.reconcile(at("2026-12-25T18:00"), utc).let { it.ended.isEmpty() && it.offLabel(at("2026-12-25T18:00"), utc) == null })
        assertTrue("next time it locks again", ended.reconcile(at("2026-12-28T09:00"), utc).locked)
        // Changing its time isn't ending it.
        val changed = s.saveSchedule(mwf.copy(from = 10 * 60), noon, utc).reconcile(noon, utc)
        assertEquals("Work mode is off until 17:00, because you set it up during its hours.", changed.offLabel(noon, utc))
        assertEquals("Set up during its hours. Locks on Monday at 10:00.", changed.waitingLabel(changed.mode("w"), noon, utc))
        val off = s.pauseMode(s.modes[0], at("2026-12-28T00:00"), noon, utc).reconcile(noon, utc)
        assertEquals("Work mode is paused until Mon 28 Dec, 00:00.", off.pausesLabel(noon, utc)); assertNull(off.offLabel(noon, utc)); assertNull(s.pausesLabel(noon, utc))
        // Nothing here may give a surprise away.
        val surprise = s.copy(schedules = listOf(mwf.copy(total = 480, longest = 480)))
        val gone = surprise.reconcile(noon, utc).also { assertTrue(it.locked) }.unlock().reconcile(noon, utc)
        assertNull(gone.offLabel(noon, utc)); assertNull(gone.waitingLabel(gone.mode("w"), noon, utc))
    }

    @Test fun theIslandNamesItsListAfterTheMode() {
        val s = State(modes = listOf(Mode("o", "Outside", setOf("a")), Mode("m", "Quiet mode", setOf("b"))))
    }

    /** The app got a new id in 0.24, so everyone moves over with a file. This one has the shape 0.23 writes. */
    @Test fun aSetupFileFrom023Loads() {
        val file = """{"skerrySetup":1,"modes":[{"id":"w","name":"Work","allowOnly":true,"allowed":["com.example.notes"],"suggestion":"WORK","mostOpen":false,"draft":false}],"selected":"w",
            "schedules":[{"id":"s","days":[1,2,3,4,5],"from":540,"to":1020,"total":0,"longest":45,"seed":7,"mode":"w","offUntil":0}],
            "cars":[{"address":"00:11","name":"Car","mode":"driving","offUntil":0}],"keys":[{"id":"abc","name":"Fridge","details":"NTAG215"},{"id":"q","name":"Desk","details":"Printed QR code"}],
            "alwaysOn":["com.example.alarm"],"islandHome":true,"driving":{"id":"driving","name":"Driving","allowOnly":true,"allowed":["com.example.maps"],"suggestion":"","mostOpen":false,"draft":false},"drivingOffUntil":0,"drivingFilled":true,
            "listening":{"id":"listening","name":"Headphones","allowOnly":true,"allowed":["com.example.music"],"suggestion":"","mostOpen":false,"draft":false},"listeningFilled":true,"pauseApps":["com.example.social"],"toDo":["Go for a walk"],"gray":false}"""
        val now = at("2026-12-25T18:00")
        val s = State().withSetup(file, now, utc)!!
        assertEquals(setOf("com.example.notes"), s.mode("w").allowed); assertEquals(listOf("Fridge", "Desk"), s.keys.map { it.name }); assertTrue(s.keys[1].printed)
        assertEquals(setOf("com.example.maps"), s.driving.allowed); assertEquals(setOf("com.example.music"), s.listening.allowed)
        assertEquals(listOf("Go for a walk"), s.toDo); assertEquals(setOf("com.example.alarm"), s.alwaysOn); assertEquals(1, s.cars.size)
        assertTrue("its times work", s.reconcile(at("2026-12-28T09:00"), utc).locked)
        assertEquals("a file made now reads the same", s, State().withSetup(s.setupFile(), now, utc))
    }
}
