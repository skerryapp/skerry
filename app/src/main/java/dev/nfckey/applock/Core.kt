package dev.nfckey.applock

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId

const val EMERGENCY_PER_MONTH = 5

/** The last way in when the key is lost and the emergency unlocks are used up. */
const val WAIT_HOURS = 12

/** Minutes a key tap unlocks for, unless you choose otherwise. */
const val DEFAULT_UNLOCK = 15

data class Key(val id: String, val name: String, val details: String) {
    /** A QR code on paper instead of an NFC tag: see [QrCode]. */
    val printed get() = details == QrCode.DETAILS
}

/** A Bluetooth device that locks the phone while connected. See [offFor] for [offUntil]. */
data class Car(val address: String, val name: String, val mode: String = FIRST_MODE, val offUntil: Long = 0) {
    fun on(now: Long) = now >= offUntil
}

/** Schedules and devices are only ever paused for a while: this many days at most. Deleting them is the way to stop them for good. */
const val MAX_DAYS_OFF = 7

fun offFor(days: Int, now: Long, zone: ZoneId) =
    Instant.ofEpochMilli(now).atZone(zone).plusDays(days.coerceIn(1, MAX_DAYS_OFF).toLong()).toInstant().toEpochMilli()

const val FIRST_MODE = "default"

/** The built-in mode for the car, which can't be picked, renamed or deleted. */
const val DRIVING = "driving"
/** The other built-in mode: your headphones and speakers, and the apps they open. */
const val LISTENING = "listening"
const val DRIVING_REASON = "car:driving"
/** Stands in [State.connected] for Android Auto, which can also come by cable. */
const val ANDROID_AUTO = "android-auto"
/** Off until switched on again, which only driving can be. */
const val FOREVER = Long.MAX_VALUE

/** From before 0.12: a mode that kept nearly everything open counts as strict all the same with this few apps. See [State.strict]. */
const val FEW = 15

/** A named choice of apps, such as Work or Sleep. It blocks every app except the [allowed] ones, so also any installed later. */
data class Mode(
    val id: String,
    val name: String,
    val allowed: Set<String> = emptySet(),
    /** The [Suggestion] it was made from, so that its schedule or car can still be offered. */
    val suggestion: String = "",
    /** From before 0.12, when a mode could list what it blocks: nearly everything was open. Work and Weekend had it up to 0.14. */
    val mostOpen: Boolean = false,
    /** Still being set up. Until it is saved it never locks, so that a half-made mode is no trap. */
    val draft: Boolean = false,
    /** From up to 0.11, when a mode could list what to block instead. See [State.openLists]. */
    val oldBlocked: Set<String>? = null,
    /** While it's on: Do Not Disturb, see [Night]. Up to 0.32 only Sleep could have these three. */
    val quiet: Boolean = false,
    /** While it's on: a dark screen, see [Dark]. */
    val dark: Boolean = false,
    /** While it's on: no colors on the whole phone, see [Gray]. */
    val gray: Boolean = false,
) {
    fun without(pkg: String) = copy(allowed = allowed - pkg)
    fun pick(apps: Set<String>) = copy(allowed = apps, draft = draft && id != DRIVING && id != LISTENING)

    /** Hideaway, as it comes: there is nothing to tick. */
    val everything get() = suggestion == Suggestion.HIDEAWAY.name && allowed.isEmpty()
    val filled get() = !draft

    /** [isApp] says whether something is an app you can open, as opposed to a hidden part of Android. */
    fun blocks(pkg: String, isApp: (String) -> Boolean) = pkg !in allowed && isApp(pkg)

    fun summary() = when {
        draft -> "Not finished yet, so it never locks"
        allowed.isEmpty() -> "Only your Always On apps open"
        else -> count
    }
    val count get() = if (allowed.size == 1) "1 app is allowed" else "${allowed.size} apps are allowed"
}

/** One thing keeping the phone locked, and the mode it locks with. [until] is when it ends by itself, if it does. */
data class Reason(val id: String, val label: String, val until: Long? = null, val mode: String = FIRST_MODE, /** The end you chose for a lock by hand. For one that lies underneath the others, when the next of them comes in between. */ val chosen: Long? = null) {
    /** Lasts as long as a car or another device is connected. */
    val connected get() = id.startsWith("car:")
    /** Lasts until a tag ends it or the next mode with set times begins: see [State.handOver]. */
    val byHand get() = id == MANUAL && label == BY_HAND
    /** From a [Schedule.always]. */
    val always get() = label == SCHEDULED && until == null
}

/** A timed unlock. When it ends, [manual] comes back, and so do the schedules and cars in [ids] if still going. */
data class Pause(val until: Long, val manual: Reason?, val ids: Set<String>)

/** Holds the place of the first mode until one is picked: see [State.noMode]. It has no name, and blocks nothing. */
private val FIRST = Mode(FIRST_MODE, "", draft = true)

private const val MANUAL = "manual"
const val SURPRISE = "Surprise lock"
private const val SCHEDULED = "Scheduled lock"
private const val OUTING = "Planned outing"
private const val BY_HAND = "Locked by you"
private const val DAY = 24 * 3_600_000L
/** Places in [State.lockedWith] for a lock without an end, and for what goes on after all others. */
private const val OPEN = Long.MAX_VALUE - 1
private const val LAST = Long.MAX_VALUE
private const val NO_END = " until you unlock"
/** Longer than this, a time alone could be taken for today's. */
private const val LONG = 16 * 3_600_000L

/** Names start with a capital, however they were typed, so that they stand out in a sentence. */
fun capital(name: String) = name.replaceFirstChar { it.titlecaseChar() }

/** How a sentence names it, so that it reads well whatever it's called. Driving and headphones have a name of their own. */
val Mode.spoken get() = if (id == DRIVING || id == LISTENING) name else modeName(name)

private val SAYS_MODE = Regex("\\smode$", RegexOption.IGNORE_CASE)

/** "Work mode", also when it is already called that, in whatever capitals. */
fun modeName(name: String) = "${name.replace(SAYS_MODE, "")} mode"

data class State(
    val reasons: List<Reason> = emptyList(),
    /** Schedules and cars you already unlocked with your key; ignored until they next start. */
    val dismissed: Set<String> = emptySet(),
    val pause: Pause? = null,
    val lockedAt: Long = 0,
    val keys: List<Key> = emptyList(),
    /** Never empty. */
    val modes: List<Mode> = listOf(FIRST),
    /** The mode last used to lock by hand. */
    val selected: String = FIRST_MODE,
    val schedules: List<Schedule> = emptyList(),
    val cars: List<Car> = emptyList(),
    val connected: Set<String> = emptySet(),
    val emergencyMonth: String = "",
    val emergencyUsed: Int = 0,
    /** When the wait for a lost key is over, or zero when nobody is waiting. */
    val waitUntil: Long = 0,
    /** Schedules and cars are switched off, as they are after that wait. */
    val autoOff: Boolean = false,
    /** The apps that were on the phone when it was last locked from fully unlocked. Timed unlocks don't reset it. Empty when unlocked. */
    val known: Set<String> = emptySet(),
    /** The time zone schedules go by. Held during a lock or timed unlock, so changing it is no way out. */
    val zone: String = "",
    /** Whether to show [IslandActivity] over the home screen while locked. */
    val islandHome: Boolean = true,
    /** Apps no mode ever blocks or silences, such as a smoke alarm. They are in no mode's lists. */
    val alwaysOn: Set<String> = emptySet(),
    val driving: Mode = Mode(DRIVING, "Driving"),
    val drivingOffUntil: Long = 0,
    /** Whether [driving] has its first apps: the maps and music on this phone. */
    val drivingFilled: Boolean = false,
    val listening: Mode = Mode(LISTENING, "Headphones"),
    /** The same for [listening]: everything that plays. */
    val listeningFilled: Boolean = false,
    /** Labs: the apps that wait a moment before they open, while unlocked. See [Breather]. */
    val pauseApps: Set<String> = emptySet(),
    /** Your own ideas for something else to do, shown one at a time during that moment, together with [Ideas]. */
    val toDo: List<String> = emptyList(),
    /** Who can still call during any mode with Do Not Disturb. */
    val nightCalls: Callers = Callers.FAVORITES,
    /** Labs: how long some apps may be open each day, sorted by app. */
    val limits: List<Limit> = emptyList(),
    /** Until when a key gave an app more time than its limit. */
    val extraTime: Map<String, Long> = emptyMap(),
    /** An emergency unlock lifted all [limits] until then. */
    val limitsOffUntil: Long = 0,
    /** Those of [dismissed] that locked the phone and were ended early. The others wait because they were set up in the middle of their hours. */
    val ended: Set<String> = emptySet(),
) {
    val locked get() = reasons.isNotEmpty()
    /** Locked, or in a timed unlock that will lock again. */
    val active get() = locked || pause != null
    val island get() = islandHome && locked

    /** The modes that are on, for what else they do to the phone. A timed unlock in the middle of one, or a drive, doesn't end that. */
    private fun modesOn(now: Long, zone: ZoneId): List<Mode> {
        val all = (if (locked) reasons else paused(now, zone)).filter { it.id != DRIVING_REASON }
        val (devices, rest) = all.partition { it.connected }
        return outing(rest).ifEmpty { giveWay(rest) }.ifEmpty { devices }.map { mode(it.mode) }
    }
    fun quietNow(now: Long, zone: ZoneId) = modesOn(now, zone).any { it.quiet }
    fun darkNow(now: Long, zone: ZoneId) = modesOn(now, zone).any { it.dark }

    /** Notes the time zone and the apps on the phone at the start of a stretch of locking. */
    fun track(phoneZone: String, apps: () -> Set<String>) = when {
        !active -> copy(known = emptySet(), zone = phoneZone)
        known.isEmpty() -> copy(known = apps(), zone = zone.ifEmpty { phoneZone })
        else -> this
    }

    /** The modes with a page of their own on the Lock tab. They lock with something you connect, so they are never offered by hand. */
    val builtIn get() = listOf(driving, listening)

    fun mode(id: String) = (builtIn + modes).find { it.id == id } ?: modes.first()
    val current get() = mode(selected)
    /** Nobody has picked a mode on this phone yet. */
    val noMode get() = modes.singleOrNull() == FIRST

    /** Locks only while a device is connected, so never by hand. Only from up to 0.17, when any mode could have devices. */
    fun deviceOnly(mode: Mode) = schedules.none { it.mode == mode.id } && cars.any { it.mode == mode.id }

    /** The modes to lock with by hand, the last one used first. */
    val usable get() = modes.filter { it.filled && !deviceOnly(it) }.sortedBy { it.id != current.id }

    /** There are finished modes, but none to lock with by hand. */
    val onlyDevices get() = usable.isEmpty() && modes.any { it.filled }

    /**
     * Adds or changes a schedule. In the middle of its hours it doesn't lock at once, so there is time to finish: the
     * app asks when to start, and a timed unlock already running starts it when it ends. A surprise lock is let go.
     */
    fun saveSchedule(s: Schedule, now: Long, zone: ZoneId): State {
        val saved = copy(schedules = if (schedules.any { it.id == s.id }) schedules.map { if (it.id == s.id) s else it } else schedules + s)
        // Other surprise locks may have moved to make room. One that would begin right now is let go too, unless it was on hold.
        val moved = saved.schedules.filter { it.random && it.id != s.id }.mapNotNull { o -> saved.due(o, now, zone)?.let { it to due(o, now, zone) } }.filter { (new, old) -> new != old }
        val held = pause?.ids.orEmpty()
        val own = saved.due(s, now, zone)?.takeIf { it !in dismissed }
        val back = listOfNotNull(own.takeIf { !s.random }) + moved.filter { it.second in held }.map { it.first }
        return saved.copy(dismissed = dismissed + listOfNotNull(own) + moved.map { it.first }, pause = pause?.let { it.copy(ids = it.ids + back) })
    }

    /** The lock of [s] that is due now. Surprise ones take turns: see [Turns]. */
    fun blockAt(s: Schedule, now: Long, zone: ZoneId) = if (s.random) s.blockAt(now, zone) { Turns.of(schedules, zone).blocksOn(s, it) } else s.blockAt(now, zone)

    /** Its name, unless [s] is paused. */
    fun due(s: Schedule, now: Long, zone: ZoneId) = if (s.on(now)) blockAt(s, now, zone)?.let(s::reasonId) else null

    /** Everything that locks with this mode at set times or by surprise, time after time. */
    fun times(mode: Mode) = schedules.filter { it.once == null && this.mode(it.mode).id == mode.id }

    /** Planned ahead, each for one day. Pausing the mode leaves them alone: a plan says exactly when. */
    fun outings(mode: Mode) = schedules.filter { it.once != null && this.mode(it.mode).id == mode.id }.sortedWith(compareBy({ it.once }, { it.from }))

    fun devices(mode: Mode) = cars.filter { this.mode(it.mode).id == mode.id }

    /** Keeps a mode from locking by itself until then, or with 0, lets it again. Locking by hand always works. */
    fun pauseMode(mode: Mode, until: Long, now: Long, zone: ZoneId) = times(mode).fold(this) { s, it -> s.saveSchedule(it.copy(offUntil = until), now, zone) }
        .run { val of = devices(mode).map { it.address }; copy(cars = cars.map { if (it.address in of) it.copy(offUntil = until) else it }) }

    /** Saved ones that lock during the hours of [s], so it can't be saved like this. */
    fun clashes(s: Schedule) = schedules.filter { it.id != s.id && isBase(it) == isBase(s) && it.overlaps(s) }

    /** With the first key, schedules in the middle of their hours start the way they do in [saveSchedule]. */
    fun addKey(key: Key, now: Long, zone: ZoneId) = copy(keys = keys + key).let { if (keys.isEmpty()) it.holdSchedules(now, zone) else it }
    fun automaticOn(now: Long, zone: ZoneId) = copy(autoOff = false).holdSchedules(now, zone)
    fun holdSchedules(now: Long, zone: ZoneId) = copy(dismissed = dismissed + schedules.mapNotNull { due(it, now, zone) })

    fun drivingOn(now: Long) = now >= drivingOffUntil
    /** A device can lock for driving or for another mode, not both. */
    fun driveWith(car: Car, yes: Boolean) = connectWith(Car(car.address, car.name, DRIVING), yes)

    /** One added while the others are paused waits with them. */
    fun listenWith(car: Car, yes: Boolean) = connectWith(Car(car.address, car.name, LISTENING, devices(listening).minOfOrNull { it.offUntil } ?: 0), yes)

    private fun connectWith(car: Car, yes: Boolean) = copy(cars = cars.filter { it.address != car.address } + listOfNotNull(car.takeIf { yes }))

    val drivingCars get() = cars.filter { it.mode == DRIVING }
    val otherCars get() = cars.filter { it.mode != DRIVING }

    fun editMode(id: String, change: (Mode) -> Mode) = if (id == DRIVING) copy(driving = change(driving)) else if (id == LISTENING) copy(listening = change(listening)) else copy(modes = modes.map { if (it.id == id) change(it) else it })

    /** A mode can have it ticked as well: then it's on the home screen itself during that mode, and not under "Always On". */
    fun setAlwaysOn(pkg: String, on: Boolean) = if (!on) copy(alwaysOn = alwaysOn - pkg) else copy(alwaysOn = alwaysOn + pkg, pauseApps = pauseApps - pkg)

    /** Takes [pkg] out of every list: it's allowed anyway. */
    fun unlisted(pkg: String) = copy(alwaysOn = alwaysOn - pkg, modes = modes.map { it.without(pkg) }, driving = driving.without(pkg), listening = listening.without(pkg))

    /** Done setting up: from now on it can lock. Hours that began in the meantime wait, as in [saveSchedule]. */
    fun saveMode(id: String, now: Long, zone: ZoneId) = times(mode(id)).fold(this) { s, it -> s.saveSchedule(it, now, zone) }.editMode(id) { it.copy(draft = false) }

    /** Throws away a mode that was never saved. */
    fun dropDraft(id: String) = if (modes.any { it.id == id && it.draft }) deleteMode(id) else this

    /** Its schedules and devices go with it: they were set up for that mode. After the last one it's as if none was ever picked. */
    fun deleteMode(id: String): State {
        val left = modes.filter { it.id != id }.ifEmpty { listOf(FIRST) }
        return copy(
            modes = left, selected = if (selected == id) left.first().id else selected,
            schedules = schedules.filter { mode(it.mode).id != id }, cars = cars.filter { mode(it.mode).id != id },
        )
    }

    /** Its lock comes back when a timed unlock ends, so deleting it now would be a way out of that. */
    fun onHold(mode: Mode, now: Long, zone: ZoneId) = paused(now, zone).any { mode(it.mode).id == mode.id }

    /** Headphones and other devices, but not the car. */
    private val devices get() = reasons.filter { it.connected && it.id != DRIVING_REASON }

    /** What the phone is locked in. In the car that's driving alone, and on a plan for one day that's the plan alone. Devices only count when nothing else locks it: otherwise they add to this, see [adding]. */
    private val main get() = reasons.filter { it.id == DRIVING_REASON }.ifEmpty { outing(reasons) }.ifEmpty { giveWay(reasons - devices.toSet()) }.ifEmpty { devices }

    /**
     * Daytime at set times, or any mode around the clock, lies underneath the others: it steps aside during their hours and
     * comes back afterwards. That way your phone can be simple the whole day, with Work and Sleep in between.
     */
    private fun isBase(r: Reason) = r.label == SCHEDULED && (r.always || mode(r.mode).isSimple)
    private fun isBase(s: Schedule) = s.always || s.once == null && !s.random && mode(s.mode).isSimple

    /** Not for a surprise lock: that could open more apps. */
    private fun giveWay(all: List<Reason>) = if (all.any { !isBase(it) && it.label != SURPRISE }) all.filter { !isBase(it) } else all

    private fun outing(of: List<Reason>) = of.filter { it.label == OUTING }

    /** The devices whose apps open as well. Putting headphones on says what you're about to do. Hideaway stays empty all the same, and driving is only for the car. */
    private val adding get() = if (hideaway || isDriving) emptyList() else devices

    /** In the car the colors come back: a map needs them. */
    val grayNow get() = !isDriving && main.any { mode(it.mode).gray }

    val isDriving get() = reasons.any { it.id == DRIVING_REASON }

    /** Adds one of your own ideas, unless it's there already. */
    fun withIdea(idea: String) = idea.trim().let { new -> if (new.isEmpty() || toDo.any { it.equals(new, true) }) this else copy(toDo = toDo + new) }

    /** Whether [pkg] waits a moment before it opens. A lock has its own rules, and in the car nothing should ask for attention. */
    fun waitsFor(pkg: String) = !locked && !inCar && pkg in pauseApps

    /** If locks overlap, an app is blocked when any of their modes blocks it, unless it's for a connected device. */
    fun isBlocked(pkg: String, isApp: (String) -> Boolean = { true }) = pkg !in alwaysOn &&
        main.any { mode(it.mode).blocks(pkg, isApp) } && adding.all { mode(it.mode).blocks(pkg, isApp) }

    /** The same as a list: the apps you ticked that are open now. */
    val open: Set<String> get() = main.map { mode(it.mode).allowed }.reduceOrNull { a, b -> a intersect b }.orEmpty() +
        adding.flatMap { mode(it.mode).allowed }

    /**
     * Turns the lists of blocked apps from before into what they left open, out of [installed]. An app installed
     * during a lock stays blocked until that lock is over: see [known].
     */
    fun openLists(installed: () -> Set<String>): State {
        if ((modes + builtIn).all { it.oldBlocked == null }) return this
        val apps = installed()
        fun Mode.opened() = oldBlocked?.let { copy(allowed = apps - it - alwaysOn, mostOpen = true, oldBlocked = null) } ?: this
        return copy(modes = modes.map { it.opened() }, driving = driving.opened(), listening = listening.opened())
    }

    /** Whether some lock blocks nearly everything. Pop-ups are then left alone: too many of them belong to Android. */
    val strict get() = main.any { r -> mode(r.mode).let { !it.mostOpen || it.allowed.size <= FEW } }

    fun emergencyLeft(month: String) =
        if (month == emergencyMonth) (EMERGENCY_PER_MONTH - emergencyUsed).coerceAtLeast(0) else EMERGENCY_PER_MONTH

    /** Stays until [until], until a key ends it or until a mode's own times begin: [reconcile] works out which comes first. */
    fun lock(now: Long, mode: String = selected, until: Long? = null) = copy(reasons = listOf(Reason(MANUAL, BY_HAND, until, mode(mode).id, until)) + reasons, lockedAt = now, selected = mode)

    fun unlock() = copy(reasons = emptyList(), lockedAt = 0, waitUntil = 0, dismissed = dismissed + reasons.map { it.id } - MANUAL, ended = ended + reasons.map { it.id } - MANUAL)

    /** Unlocks for [DEFAULT_UNLOCK] minutes. Staying unlocked longer has to be chosen: see [chooseUnlock]. */
    fun unlockForNow(now: Long) = if (!locked) this else unlock().copy(
        pause = Pause(now + DEFAULT_UNLOCK * 60_000L, reasons.find { it.id == MANUAL }, reasons.map { it.id }.toSet() - MANUAL)
    )

    /** Changes the unlock just started to [minutes], counted from the tap, or to no limit. */
    fun chooseUnlock(minutes: Int?) =
        if (minutes == null) copy(pause = null, ended = ended + pause?.ids.orEmpty()) else copy(pause = pause?.let { it.copy(until = it.until + (minutes - DEFAULT_UNLOCK) * 60_000L) })

    fun resume(now: Long) = pause?.let { p ->
        copy(pause = null, dismissed = dismissed - p.ids, ended = ended - p.ids, reasons = listOfNotNull(p.manual?.takeIf { it.until == null || it.until > now }))
    } ?: this

    /** The locks a timed unlock is holding off, leaving out surprise ones that began since: those stay a surprise. */
    fun paused(now: Long, zone: ZoneId) = pause?.let { p -> resume(now).reconcile(now, zone).reasons.filter { it.id == MANUAL || it.id in p.ids || it.label == SCHEDULED || it.label == OUTING } }.orEmpty()

    /**
     * A lock by hand fills the time until the next mode with set times begins, which then takes over with its own apps
     * and its own end. Worked out again at every change, so that it never ends for times that are gone.
     */
    private fun handOver(r: Reason, now: Long, zone: ZoneId) = if (r.byHand && (r.until == null || r.until > now)) r.copy(until = listOfNotNull(r.chosen, nextTimed(now, zone)?.second).minOrNull()) else r

    /** What takes over from a lock by hand, and until when. */
    private fun after(r: Reason) = r.until?.takeIf { r.byHand }?.let(::at)

    /** The mode with set times at that moment, and its end, if it has one. */
    private fun at(at: Long): Pair<Mode, Long?>? {
        val place = runCatching { ZoneId.of(zone) }.getOrDefault(ZoneId.systemDefault())
        return automatic.filter { !it.random && due(it, at, place).let { id -> id != null && id !in dismissed } }.sortedBy { if (it.once != null) 0 else if (isBase(it)) 2 else 1 }
            .firstNotNullOfOrNull { s -> s.blockAt(at, place)?.let { mode(s.mode) to if (s.always) null else if (isBase(s)) minOf(it.end, nextTimed(at, place)?.second ?: it.end) else it.end } }
    }

    /** The same locks, each lasting as long as the phone stays locked, so with what takes over from a lock by hand. */
    fun through(held: List<Reason>) = held.map { r -> after(r)?.let { r.copy(until = it.second) } ?: r }

    private fun List<Schedule>.outingsFirst() = sortedBy { it.once == null }

    private val automatic get() = if (keys.isEmpty() || autoOff) emptyList() else schedules.filter { mode(it.mode).filled }

    /** Schedules in the middle of their hours but not locking: just set up, or ended with "End this lock". Surprise ones are never given away. */
    fun held(now: Long, zone: ZoneId) = if (active || autoOff) emptyList() else schedules.filter { !it.random && due(it, now, zone) in dismissed }

    /** Those of [held] that have something to block. On an outing, that's the outing alone. */
    fun ready(now: Long, zone: ZoneId) = held(now, zone).filter { it in automatic }.let { all -> all.filter { it.once != null }.ifEmpty { all.filter { !isBase(it) } }.ifEmpty { all } }

    /** The same with what lies underneath, so that it's back once they're over. */
    private fun allReady(now: Long, zone: ZoneId) = ready(now, zone).let { on -> if (on.any { it.once != null }) on else (on + held(now, zone).filter { it in automatic && isBase(it) }).distinct() }

    /** Until when going back to the schedule locks the phone, or null if that has no end. */
    fun readyUntil(now: Long, zone: ZoneId) = allReady(now, zone).let { on -> if (on.any { it.always }) null else on.maxOfOrNull { blockAt(it, now, zone)!!.end } }

    /** What locking by hand would use, and until when: the schedules whose hours it is, or else one of the [usable] modes. */
    fun byHand(now: Long, zone: ZoneId): Pair<List<Mode>, Long?> = ready(now, zone).let { on ->
        val waiting = if (asksAgain(now, zone)) emptyList() else paused(now, zone).let { all -> outing(all).ifEmpty { giveWay(all) } }
        if (waiting.isNotEmpty()) waiting.map { mode(it.mode) }.distinct() to waiting.map { it.until }.let { ends -> if (null in ends) null else ends.filterNotNull().max() }
        else if (on.isEmpty()) usable to null else on.map { mode(it.mode) }.distinct() to on.maxOf { blockAt(it, now, zone)!!.end }
    }

    /**
     * Whether locking by hand during a timed unlock is a new choice. It is when only a lock by hand is on hold and there
     * are other modes: otherwise the first mode ever picked would stick, tap after tap. Times that began meanwhile are
     * used without asking, except a surprise lock's, as asking or not would give it away.
     */
    fun asksAgain(now: Long, zone: ZoneId): Boolean {
        val held = pause?.manual?.takeIf { it.byHand } ?: return false
        return usable.any { it.id != held.mode } && resume(now).reconcile(now, zone).reasons.all { r ->
            r.id == MANUAL || r.id !in pause.ids && schedules.any { it.random && due(it, now, zone) == r.id }
        }
    }

    /** Starts them after all, so that they end when the schedule does. */
    fun startReady(now: Long, zone: ZoneId) = start(allReady(now, zone), now, zone)
    fun start(which: List<Schedule>, now: Long, zone: ZoneId) = copy(dismissed = dismissed - which.mapNotNull { due(it, now, zone) }.toSet()).reconcile(now, zone)

    /** The one of [held] that belongs to [mode]: why it isn't locking, although it's time for it. */
    fun waiting(mode: Mode, now: Long, zone: ZoneId) = held(now, zone).find { it in automatic && this.mode(it.mode).id == mode.id }
    fun endedEarly(s: Schedule, now: Long, zone: ZoneId) = due(s, now, zone) in ended

    /** When a mode paused as a whole goes on, or null if it isn't. */
    fun pausedUntil(mode: Mode, now: Long) = (times(mode).map { it.offUntil } + devices(mode).map { it.offUntil }).distinct().singleOrNull()?.takeIf { it > now }

    /** The same, but with time left to change things first. */
    fun startSoon(now: Long, zone: ZoneId) = allReady(now, zone).mapNotNull { due(it, now, zone) }.toSet().let { ids ->
        if (ids.isEmpty()) this else copy(pause = Pause(now + DEFAULT_UNLOCK * 60_000L, null, ids))
    }

    fun surprises(now: Long) = automatic.filter { it.random && it.on(now) }.map { mode(it.mode) }.distinct()
    fun deviceModes(now: Long) = if (keys.isEmpty() || autoOff) emptyList() else otherCars.filter { it.on(now) }.map { mode(it.mode) }.filter { it.filled }

    /** The next lock at a set time, and the mode it uses. Surprise ones are never given away. */
    fun nextFixed(now: Long, zone: ZoneId, of: Mode? = null) = nextOf(now, zone) { of == null || mode(it.mode).id == of.id }

    /** The same without what lies underneath, as that waits for the others. */
    fun nextTimed(now: Long, zone: ZoneId) = nextOf(now, zone) { !isBase(it) }

    private fun nextOf(now: Long, zone: ZoneId, which: (Schedule) -> Boolean): Pair<Mode, Long>? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return automatic.filter { !it.random && which(it) }.outingsFirst().flatMap { s ->
            // One switched off can come back in the middle of its hours.
            (s.once?.let(::listOf) ?: (-1L..MAX_DAYS_OFF + 7L).map(today::plusDays)).flatMap { s.blocksOn(it, zone) }.filter { it.end > s.offUntil }
                .map { maxOf(it.start, s.offUntil) }.filter { it > now }.map { mode(s.mode) to it }
        }.minByOrNull { it.second }
    }

    /**
     * Which modes lock the phone, in the order they end: "Work mode until 5:00 PM, then Sleep mode until 8:00 AM". A surprise
     * lock that interrupts a mode's own hours is named alone: it is in charge, and the other goes on after it. So is
     * one that outlasts a lock by hand. Driving is
     * named alone too, as it replaces everything else. An outing does the same, except that what goes on after it is named. Headphones only add apps: "Work mode until 5:00 PM, with Headphones".
     */
    fun lockedWith(): String = (named + next())
        .groupBy { mode(it.mode).name }
        .mapValues { (_, r) -> if (r.any { it.connected } && r.none { it.byHand }) 0L else if (r.any { it.always }) (if (r.any { it in main }) 0L else LAST) else if (r.any { it in main && isBase(it) && it.chosen != null }) 0L else r.maxOf { it.until ?: OPEN } }
        .entries.groupBy({ it.value }, { it.key }).toSortedMap()
        .map { (end, names) -> names.joinToString(" and ", transform = ::modeName) + when (end) {
            0L, LAST -> ""
            // Said in full, or Hideaway locked by hand looks like a surprise lock that forgot its end.
            OPEN -> NO_END
            else -> " until ${named.find { it.until == end || mode(it.mode).name in names }?.let(::since)?.takeIf { end - it > LONG }?.let { dayAndTime(it, end) } ?: clock(end)}"
        } }.joinToString(", then ") + comingUp() + (adding.map { mode(it.mode).name } - main.map { mode(it.mode).name }.toSet()).distinct().let { if (it.isEmpty()) "" else ", with " + it.joinToString(" and ") }

    /** What takes over from the mode that lies underneath, instead of its end. */
    private fun comingUp() = named.takeIf { n -> adding.isEmpty() && n.all { it.mode == n[0].mode } }?.find(::isBase)?.chosen?.let { time -> at(time)?.let { ", then ${it.first.spoken} at ${clock(time)}" } }.orEmpty()

    /** When it began. A schedule's name holds that, as the phone may have been locked before in another mode. */
    private fun since(r: Reason) = if (r.id.startsWith("schedule:")) r.id.substringAfterLast(':').toLongOrNull() else lockedAt.takeIf { it > 0 }

    private val named get() = main.filter { r -> r.label != SCHEDULED || reasons.none { it.label == SURPRISE } || reasons.any { it.label == SURPRISE && it.mode == r.mode } }
        .filter { r -> !r.byHand || r.until == null || reasons.none { it.label == SURPRISE && it.until!! >= r.until } }

    /** Whether a surprise lock changes anything. In the same mode as a longer lock it doesn't, and saying so would only confuse and give it away. */
    private val surprise get() = main.any { s -> s.label == SURPRISE && main.none { it.label != SURPRISE && it.mode == s.mode && (it.until == null || it.until >= s.until!!) } }

    /** The names of the modes the phone says it is locked in right now, for [modeChange]. */
    val lockedIn get() = named.map { mode(it.mode).name }.distinct().sorted()

    /** When the modes in [lockedIn] that [next] no longer has came to their end. A phone that slept through it only notices later. */
    fun leftAt(next: State, now: Long) = named.filter { r -> next.named.none { it.id == r.id } }.maxOfOrNull { it.until ?: now }?.coerceAtMost(now) ?: now

    /** What comes after an outing or a lock by hand, unless a surprise lock or headphones make the line long enough. During an outing, a surprise lock changes nothing here: that would give it away. */
    private fun next() = if (isDriving || adding.isNotEmpty()) emptyList() else outing(reasons).maxOfOrNull { it.until!! }?.let { end -> reasons.filter { it.label == SCHEDULED && !isBase(it) && it.until!! > end }.ifEmpty { underneath(end) } } ?: if (surprise) emptyList()
        else reasons.mapNotNull(::after).map { (mode, end) -> Reason("", SCHEDULED, end, mode.id) }.ifEmpty { if (main.any { it.until == null }) emptyList() else underneath(main.maxOfOrNull { it.until!! } ?: 0) }.ifEmpty(::following)

    /** The mode that starts at the very moment the one that's on ends, so that its end doesn't look like the end of the lock. */
    private fun following() = main.singleOrNull()?.takeIf { it.label == SCHEDULED && it.until != null && it.chosen == null }?.let { r -> at(r.until!!)?.takeIf { it.first.id != r.mode } }?.let { (mode, end) -> listOf(Reason("", SCHEDULED, end, mode.id)) }.orEmpty()

    /** What comes back once the others are over at [end], and until when. */
    private fun underneath(end: Long) = reasons.filter { isBase(it) && it !in main }.map { if (it.always) it else it.copy(until = it.chosen ?: it.until) }.filter { (it.until ?: LAST) > end }

    /** The same as a sentence of its own. It never says how to unlock, as that would invite it: Help does. */
    val lockLine get() = "Locked in ${lockedWith()}."

    /** The same for under a title that says "Locked", with what comes next on a line of its own. */
    val lockLines get() = lockedWith().replace(", then ", ",\nthen ") + "."

    /** Under [lockLine] on the island: why the phone locked, if you didn't see it coming. It says nothing about the next one. */
    val islandNote get() = listOfNotNull(
        "A surprise lock.".takeIf { surprise },
        "Enjoy the quiet. Calls still come through.".takeIf { hideaway },
    ).joinToString(" ").ifEmpty { null }

    /** Whether no app is allowed right now, as in Hideaway. */
    val hideaway get() = main.any { mode(it.mode).everything }

    /** What would lock the phone the moment this first key is added, from devices set up before it. */
    fun waitingFor(key: Key, now: Long, zone: ZoneId) = if (keys.isEmpty()) addKey(key, now, zone).reconcile(now, zone).reasons else emptyList()

    /** Ends a timed unlock early. */
    fun resumeNow(now: Long, zone: ZoneId) = resume(now).copy(lockedAt = now).reconcile(now, zone)

    fun emergencyUnlock(month: String): State {
        val left = emergencyLeft(month)
        if (!locked || left == 0) return this
        return unlock().copy(emergencyMonth = month, emergencyUsed = EMERGENCY_PER_MONTH - left + 1)
    }

    /** Only once the emergency unlocks are gone. Unlocking any other way, or [cancelWait], stops it. */
    fun startWait(now: Long, month: String) =
        if (!locked || waitUntil != 0L || emergencyLeft(month) > 0) this else copy(waitUntil = now + WAIT_HOURS * 3_600_000L)

    fun cancelWait() = copy(waitUntil = 0)

    private val inCar get() = ANDROID_AUTO in connected || drivingCars.any { it.address in connected }

    /**
     * Notes which devices are connected now. Getting in the car ends a timed unlock, so that driving starts locked.
     * One made after the car connected holds, for a passenger, also when Android Auto joins the car's Bluetooth.
     */
    fun connect(devices: Set<String>, now: Long, zone: ZoneId): State {
        val next = copy(connected = devices)
        return if (pause != null && !inCar && next.inCar && !autoOff && drivingOn(now) && driving.filled) next.resumeNow(now, zone) else next
    }

    /** Unlocks for good. Without a key the next schedule would only lock you out again, so those go off too. */
    private fun endWait() = copy(reasons = emptyList(), dismissed = emptySet(), ended = emptySet(), pause = null, lockedAt = 0, waitUntil = 0, autoOff = true)

    /** Brings the lock in line with the clock and the connected cars. */
    fun reconcile(now: Long, zone: ZoneId): State {
        // The one rule behind every way of locking: without a key there would be no way out, so there is no lock.
        if (keys.isEmpty()) return copy(reasons = emptyList(), dismissed = emptySet(), ended = emptySet(), pause = null, lockedAt = 0, waitUntil = 0)
        if (waitUntil != 0L && now >= waitUntil) return endWait()
        if (schedules.any { it.over(now, zone) }) return copy(schedules = schedules.filter { !it.over(now, zone) }).reconcile(now, zone)
        val end = pause?.manual?.let { handOver(it, now, zone) }
        if (end != pause?.manual) return copy(pause = pause?.copy(manual = end)).reconcile(now, zone)
        if (pause != null && now >= pause.until) return resumeNow(now, zone)
        // Without any apps to block, locking by itself would only be a trap.
        val wanted = if (autoOff) emptyList() else automatic.filter { it.on(now) }.mapNotNull { s ->
            blockAt(s, now, zone)?.let { Reason(s.reasonId(it), if (s.once != null) OUTING else if (s.random) SURPRISE else SCHEDULED, it.end.takeIf { !s.always }, s.mode, if (isBase(s)) nextTimed(now, zone)?.second?.takeIf { at -> at < if (s.always) now + DAY else it.end } else null) }
        } + otherCars.filter { it.on(now) && it.address in connected && mode(it.mode).filled }.map { Reason("car:${it.address}", "Connected to ${it.name}", null, it.mode) } +
            // One reason for the whole drive: Android Auto joining after the car's Bluetooth must not lock a passenger out again.
            listOfNotNull(Reason(DRIVING_REASON, "Driving", null, DRIVING).takeIf { drivingOn(now) && driving.filled && inCar })
        // A schedule whose mode has no apps yet still counts here: see [saveSchedule].
        val still = dismissed intersect (wanted.map { it.id } + schedules.mapNotNull { s -> blockAt(s, now, zone)?.let(s::reasonId) }).toSet()
        // During a timed unlock nothing new locks the phone either; it all applies when the time is up. Only the car ends it: see [connect].
        val due = wanted.filter { it.id !in still }
        val byHand = reasons.filter { it.id == MANUAL && (it.until == null || it.until > now) && !(it.byHand && due.any { d -> d.label == SCHEDULED && !isBase(d) || d.label == OUTING }) }
        val next = if (pause != null) emptyList() else byHand.map { handOver(it, now, zone) } + due
        return copy(reasons = next, dismissed = still, ended = ended intersect still, lockedAt = if (next.isEmpty()) 0 else if (locked) lockedAt else now)
    }

    fun toJson(): String = JSONObject()
        .put("lockedAt", lockedAt)
        .put("reasons", JSONArray(reasons.map(::json)))
        .put("dismissed", JSONArray(dismissed.sorted())).put("ended", JSONArray(ended.sorted()))
        .put("pause", pause?.let { JSONObject().put("until", it.until).put("manual", it.manual?.let(::json)).put("ids", JSONArray(it.ids.sorted())) })
        .put("modes", JSONArray(modes.map(::json)))
        .put("driving", json(driving)).put("drivingOffUntil", drivingOffUntil).put("drivingFilled", drivingFilled)
        .put("listening", json(listening)).put("listeningFilled", listeningFilled)
        .put("selected", selected)
        .put("connected", JSONArray(connected.sorted()))
        .put("schedules", JSONArray(schedules.map { it.toJson() }))
        .put("cars", JSONArray(cars.map { JSONObject().put("address", it.address).put("name", it.name).put("mode", it.mode).put("offUntil", it.offUntil) }))
        .put("waitUntil", waitUntil).put("autoOff", autoOff).put("nightCalls", nightCalls.name).put("known", JSONArray(known.sorted())).put("zone", zone).put("islandHome", islandHome).put("pauseApps", JSONArray(pauseApps.sorted())).put("toDo", JSONArray(toDo))
        .put("limits", JSONArray(limits.map { JSONObject().put("app", it.app).put("minutes", it.minutes).put("next", it.next ?: -1).put("from", it.from).put("added", it.added) })).put("extraTime", JSONObject(extraTime)).put("limitsOffUntil", limitsOffUntil).put("alwaysOn", JSONArray(alwaysOn.sorted()))
        .put("emergencyMonth", emergencyMonth).put("emergencyUsed", emergencyUsed)
        .put("keys", JSONArray(keys.map {
            JSONObject().put("id", it.id).put("name", it.name).put("details", it.details)
        })).toString()

    companion object {
        private fun json(m: Mode) = JSONObject().put("id", m.id).put("name", m.name).put("allowOnly", m.oldBlocked == null)
            .put("allowed", JSONArray(m.allowed.sorted())).put("suggestion", m.suggestion).put("mostOpen", m.mostOpen).put("draft", m.draft).put("quiet", m.quiet).put("dark", m.dark).put("gray", m.gray)
            .put("blocked", m.oldBlocked?.let { JSONArray(it.sorted()) })
        private fun json(r: Reason) = JSONObject().put("id", r.id).put("label", r.label).put("until", r.until ?: 0L).put("mode", r.mode).put("chosen", r.chosen ?: 0L)
        private fun reason(o: JSONObject) =
            Reason(o.getString("id"), o.getString("label"), o.getLong("until").takeIf { it != 0L }, o.optString("mode", FIRST_MODE), o.optLong("chosen").takeIf { it != 0L })

        private fun <T> JSONObject.list(name: String, read: (JSONArray, Int) -> T) =
            (optJSONArray(name) ?: JSONArray()).let { a -> (0 until a.length()).map { read(a, it) } }
        private fun <T> JSONObject.objects(name: String, read: (JSONObject) -> T) = list(name) { a, i -> read(a.getJSONObject(i)) }
        private fun JSONObject.strings(name: String) = list(name) { a, i -> a.getString(i) }.toSet()

        private fun read(m: JSONObject, id: String, name: String): Mode {
            // Sleep has to be known as such, also once you rename it. Older ones only went by name.
            val made = m.optString("suggestion").ifEmpty { if (name == Suggestion.SLEEP.title) Suggestion.SLEEP.name else "" }
            if (m.optBoolean("allowOnly")) return Mode(id, name, m.strings("allowed"), made, m.optBoolean("mostOpen"), m.optBoolean("draft"))
            // Up to 0.11 a mode could list what it blocks. With nothing ticked there, it did nothing.
            val blocked = m.strings("blocked")
            return when {
                blocked.isNotEmpty() -> Mode(id, name, suggestion = made, oldBlocked = blocked)
                name.isEmpty() -> FIRST
                // In 0.10 one tap turned Stranded, now Hideaway, into a mode that blocks nothing.
                made == "STRANDED" && name == "Stranded" && m.strings("allowed").isEmpty() -> Mode(id, name, suggestion = made)
                else -> Mode(id, name, suggestion = made, draft = true)
            }
        }

        /** Anything missing gets a default, so settings saved by older versions still load. */
        fun fromJson(s: String): State {
            val o = JSONObject(s)
            fun mode(m: JSONObject, id: String, name: String) = read(m, id, name).let { made ->
                // Up to 0.32 they were for Sleep alone. For the dark screen, see [Repo.init].
                if (m.has("quiet")) made.copy(quiet = m.optBoolean("quiet"), dark = m.optBoolean("dark"), gray = m.optBoolean("gray"))
                else if (made.isSleep) made.copy(quiet = o.optBoolean("night"), gray = o.optBoolean("gray")) else made
            }
            return State(
                reasons = o.objects("reasons", ::reason),
                dismissed = o.strings("dismissed"), ended = o.strings("ended"),
                pause = o.optJSONObject("pause")?.let { Pause(it.getLong("until"), it.optJSONObject("manual")?.let(::reason), it.strings("ids")) },
                lockedAt = o.getLong("lockedAt"),
                // Up to 0.10 a tag was called a key.
                keys = o.objects("keys") { Key(it.getString("id"), it.getString("name").replace(Regex("^Key (?=\\d+$)"), "Tag "), it.getString("details")) },
                // 0.2 had a single unnamed list at the top level.
                modes = o.objects("modes") { mode(it, it.getString("id"), it.getString("name")) }.ifEmpty { listOf(mode(o, FIRST_MODE, "Everyday")) }.dropEveryday().nameHideaway().nameDaytime().map { it.copy(name = capital(it.name)) },
                selected = o.optString("selected", FIRST_MODE),
                schedules = o.objects("schedules", Schedule::fromJson),
                cars = o.objects("cars") { Car(it.getString("address"), it.getString("name"), it.optString("mode", FIRST_MODE), it.optLong("offUntil")) },
                connected = o.strings("connected"),
                emergencyMonth = o.getString("emergencyMonth"),
                emergencyUsed = o.getInt("emergencyUsed"),
                waitUntil = o.optLong("waitUntil"), autoOff = o.optBoolean("autoOff"), known = o.strings("known"), zone = o.optString("zone"),
                alwaysOn = o.strings("alwaysOn"),
                driving = o.optJSONObject("driving")?.let { mode(it, DRIVING, "Driving") } ?: Mode(DRIVING, "Driving"),
                drivingOffUntil = o.optLong("drivingOffUntil"), drivingFilled = o.optBoolean("drivingFilled"),
                listening = o.optJSONObject("listening")?.let { mode(it, LISTENING, "Headphones") } ?: Mode(LISTENING, "Headphones"),
                listeningFilled = o.optBoolean("listeningFilled"),
                // In 0.7 each mode had its own switch, called "calm".
                islandHome = o.optBoolean("islandHome", o.objects("modes") { it.optBoolean("calm") }.any { it }),
                pauseApps = o.strings("pauseApps"), toDo = o.optJSONArray("toDo")?.let { a -> List(a.length(), a::getString) }.orEmpty(), nightCalls = Callers.entries.find { it.name == o.optString("nightCalls") } ?: Callers.FAVORITES,
                limits = o.objects("limits") { Limit(it.getString("app"), it.getInt("minutes"), it.getInt("next").takeIf { n -> n >= 0 }, it.getLong("from"), it.optLong("added")) },
                extraTime = o.optJSONObject("extraTime")?.let { e -> e.keys().asSequence().associateWith(e::getLong) }.orEmpty(), limitsOffUntil = o.optLong("limitsOffUntil"),
            ).let { if (o.has("driving")) it else it.buildInDriving() }.let { if (o.has("listening")) it else it.buildInHeadphones() }
        }

        /** Up to 0.15 Hideaway was called Stranded. One you renamed keeps your name, and so does any other mode called Hideaway. */
        private fun List<Mode>.nameHideaway(): List<Mode> {
            val old = filter { it.suggestion == "STRANDED" || it.suggestion.isEmpty() && it.name == "Stranded" }
            val renamed = old.find { it.name == "Stranded" }.takeIf { none { m -> m.name.equals(Suggestion.HIDEAWAY.title, true) } }
            return map { if (it in old) it.copy(name = if (it == renamed) Suggestion.HIDEAWAY.title else it.name, suggestion = Suggestion.HIDEAWAY.name) else it }
        }

        /** In the first test versions of 0.32 the day had the name of the whole idea. One you named yourself keeps its name. */
        private fun List<Mode>.nameDaytime() = map { if (it.suggestion == Suggestion.SIMPLE.name && it.name == "Simple Phone" && nameless(Suggestion.SIMPLE.title)) it.copy(name = Suggestion.SIMPLE.title) else it }
        private fun List<Mode>.nameless(name: String) = none { it.name.equals(name, true) }

        /** Up to 0.9 the first mode was called Everyday. It goes if nobody has filled it in. */
        private fun List<Mode>.dropEveryday() = if (singleOrNull()?.let { it.name == "Everyday" && it.draft } == true) listOf(FIRST) else this

        /** Up to 0.9 Driving was a mode you added yourself. It keeps its apps, cars and any schedule. */
        private fun State.buildInDriving(): State {
            val old = modes.find { it.name.equals("Driving", true) || it.suggestion == "DRIVING" } ?: return this
            return moveOut(old, DRIVING).copy(
                driving = old.copy(id = DRIVING, name = "Driving", suggestion = ""), drivingFilled = old.filled && old.allowed.isNotEmpty() || old.oldBlocked != null,
            )
        }

        /**
         * Up to 0.17 Headphones was a mode you added yourself. It keeps its apps, devices and any times. A device you
         * gave another mode stays with that one. One never finished locked nothing, so its devices are let go.
         */
        private fun State.buildInHeadphones(): State {
            val made = modes.filter { it.suggestion == "HEADPHONES" || it.suggestion.isEmpty() && it.name == "Headphones" }
            val old = made.sortedBy { it.draft }.firstOrNull() ?: return this
            // Any second one goes on as a mode of your own.
            val own = copy(modes = modes.map { if (it in made && it != old) it.copy(suggestion = OWN) else it }, cars = if (old.draft) cars.filter { it.mode != old.id } else cars)
            return own.moveOut(old, LISTENING).copy(
                listening = old.copy(id = LISTENING, name = "Headphones", suggestion = "", draft = false), listeningFilled = old.filled || old.allowed.isNotEmpty(),
            )
        }

        /** Takes [old] out of the modes. Whatever used it now uses [to], also in the middle of a lock. */
        private fun State.moveOut(old: Mode, to: String): State {
            fun moved(id: String) = if (id == old.id) to else id
            val left = modes.filter { it.id != old.id }.ifEmpty { listOf(FIRST) }
            return copy(
                modes = left, selected = if (selected == old.id) left.first().id else selected,
                cars = cars.map { it.copy(mode = moved(it.mode)) }, schedules = schedules.map { it.copy(mode = moved(it.mode)) },
                reasons = reasons.map { it.copy(mode = moved(it.mode)) }, pause = pause?.let { p -> p.copy(manual = p.manual?.let { it.copy(mode = moved(it.mode)) }) },
            )
        }
    }
}

/**
 * One history line, "start,end,what locked it", when a lock has just ended. Kept from 0.2 on for a
 * future activity screen. A lock that ran out while the phone slept ended when it was due, not now.
 */
fun endedSession(before: State, after: State, now: Long): String? {
    if (!before.locked || after.locked) return null
    val due = before.reasons.map { it.until ?: Long.MAX_VALUE }.max()
    return "${before.lockedAt},${minOf(now, due)},${before.reasons.joinToString("+") { it.id.substringBefore(':') }}"
}

/**
 * One line, "time,mode" with a tab between two modes at once, whenever the phone goes to another mode or locks or unlocks.
 * No mode means unlocked. It holds names, so that a mode deleted later still counts for the days it was used.
 */
fun modeChange(before: State, after: State, now: Long): String? =
    if (before.lockedIn == after.lockedIn) null else modeLine(after, before.leftAt(after, now))
fun modeLine(state: State, at: Long) = "$at,${state.lockedIn.joinToString("\t") { it.replace(Regex("\\s"), " ") }}"

/**
 * One line, "time,what,modes", for every lock, break and early end. It's for the history in [Report], and for a fuller
 * Activity tab later. Null if nothing happened that is worth a line.
 */
fun lockEvent(before: State, after: State, now: Long): String? {
    val what = when {
        !before.locked && after.locked -> if (before.pause != null) "Locked again" else "Locked: " + after.reasons.map { it.label }.distinct().joinToString(" + ") { if (it.startsWith("Connected to ")) "Connected device" else it }
        before.locked && !after.locked -> when {
            after.pause != null -> "Break"
            before.emergencyUsed != after.emergencyUsed || before.emergencyMonth != after.emergencyMonth -> "Emergency unlock"
            before.waitUntil != 0L && after.autoOff -> "Unlocked after the wait"
            else -> "Lock was over"
        }
        before.locked -> return if (before.lockedIn == after.lockedIn) null else "$now,Now in,${after.lockedIn.joinToString("\t")}"
        before.pause != null && after.pause == null -> if (before.pause.until <= now) "Lock was over during a break" else "Ended early"
        before.pause != null && after.pause != null && before.pause.until != after.pause.until -> "Break until ${after.pause.until}"
        else -> return null
    }
    return "$now,$what,${(if (after.locked) after else before).lockedIn.joinToString("\t")}"
}

enum class Tap { LOCKED, UNLOCKED, UNKNOWN_KEY, NO_KEY, NO_APPS, BLOCKER_OFF, PICK_MODE }

/** What tapping a tag does. Unlocking is never refused for a paired key, so nobody gets stuck. */
fun State.tap(keyId: String?, blockerOn: Boolean, now: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<State, Tap> = when {
    keyId == null || keys.none { it.id == keyId } -> this to Tap.UNKNOWN_KEY
    locked -> unlockForNow(now) to Tap.UNLOCKED
    else -> tryLock(blockerOn, now, zone)
}

/** With no schedule to go by, [Tap.PICK_MODE] asks for a [mode] and how long, up to [until]. It says nothing about surprise locks: they give the same answer. */
fun State.tryLock(blockerOn: Boolean, now: Long, zone: ZoneId = ZoneId.systemDefault(), mode: String? = null, until: Long? = null): Pair<State, Tap> {
    if (keys.isEmpty()) return this to Tap.NO_KEY
    if (byHand(now, zone).first.none { it.filled }) return this to Tap.NO_APPS
    if (!blockerOn) return this to Tap.BLOCKER_OFF
    // Locking during a timed unlock brings back what it paused, or starts a fresh lock if that has ended or it's time to ask.
    val again = asksAgain(now, zone)
    val base = if (again) copy(pause = pause?.copy(manual = null)).resumeNow(now, zone) else if (pause != null) resumeNow(now, zone) else this
    val scheduled = if (base.locked) base else base.startReady(now, zone)
    if (scheduled.locked && !again) return scheduled to Tap.LOCKED
    val pick = usable.find { it.id == mode } ?: return this to if (usable.isEmpty()) Tap.NO_APPS else Tap.PICK_MODE
    return base.lock(now, pick.id, until) to Tap.LOCKED
}

/** Which kind of content a paired tag holds, judged from its saved details. */
enum class TagKind { WEB, TEXT, DATA, CUSTOM, NONE }

fun tagKind(details: String): TagKind {
    val content = details.substringAfter("Content: ", "")
    return when {
        content.startsWith("http://") || content.startsWith("https://") -> TagKind.WEB
        content.startsWith("vnd.android.nfc://ext/") -> TagKind.CUSTOM
        content.startsWith("T: ") -> TagKind.TEXT
        content.substringBefore(": ").contains('/') && !content.contains("://") -> TagKind.DATA
        else -> TagKind.NONE
    }
}

/**
 * A stable identity for a tag. Normally its factory serial number, which any tag has and which
 * needs nothing written to it. Some privacy tags invent a new 4-byte serial starting 08 on every
 * tap; for those, fall back to the content stored on the tag.
 */
fun tagKeyId(uid: ByteArray, content: ByteArray?): String? {
    val randomUid = uid.isEmpty() || (uid.size == 4 && uid[0] == 0x08.toByte())
    val basis = when {
        !randomUid -> "uid:".toByteArray() + uid
        content != null && content.isNotEmpty() -> "ndef:".toByteArray() + content
        else -> return null
    }
    return MessageDigest.getInstance("SHA-256").digest(basis).hex()
}

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

/**
 * One physical tap can be reported more than once: when the tag opens the app, the app then sees
 * the same tag again. Without this, a single tap would lock and instantly unlock.
 */
class Debounce(private val quietMs: Long) {
    private var lastKey: String? = null
    private var lastSeen = 0L

    @Synchronized
    fun isRepeat(key: String?, now: Long): Boolean {
        val repeat = key == lastKey && lastSeen != 0L && now - lastSeen < quietMs
        lastKey = key
        lastSeen = now
        return repeat
    }
}
