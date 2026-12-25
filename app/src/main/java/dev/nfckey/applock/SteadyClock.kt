package dev.nfckey.applock

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import kotlin.math.abs

/** A moment on the calendar tied to the phone's running time since it was started, which nobody can set. */
data class Anchor(val time: Long, val uptime: Long, val boot: Int)

/**
 * The true time, as well as it can be known, whatever the phone's clock has been set to. [network] is the time Android last got
 * from the internet or carrier, moved on to now. Without it, time only moves forward from [last]. The one
 * thing this can't notice is a clock set ahead across a restart with no connection.
 */
fun steadyTime(last: Anchor?, phone: Long, uptime: Long, boot: Int, network: Long?): Long = when {
    network != null -> network
    last == null -> phone
    last.boot == boot -> last.time + (uptime - last.uptime)
    else -> maxOf(phone, last.time)
}

/**
 * The time to go by: the [phone]'s own clock, since that's the one people see, unless it's further from the [steady]
 * time than any honest clock would be. The steady time never learns from it, so moving the clock again and again gains
 * no more than doing it once.
 */
fun shownTime(steady: Long, phone: Long) = if (abs(phone - steady) <= MOST_OFF) phone else steady

private const val MOST_OFF = 5 * 60_000L

/** Says so when the phone's clock isn't followed, since the times shown then don't match it. Offline, it may be the phone that's right. */
fun clockNote(steady: Long, phone: Long, online: Boolean): String? {
    val off = abs(phone - steady)
    if (off <= MOST_OFF) return null
    val min = off / 60_000
    val (n, unit) = if (min < 60) min to "minute" else if (min < 48 * 60) (min + 30) / 60 to "hour" else (min + 720) / 1440 to "day"
    val way = "$n $unit${if (n == 1L) "" else "s"} ${if (phone > steady) "ahead" else "behind"}"
    return if (online) "Your phone's clock is $way. ${BuildConfig.APP_NAME} goes by the real time."
    else "Your phone's clock is $way ${if (phone > steady) "of " else ""}the time ${BuildConfig.APP_NAME} kept. If the clock is right, go online once."
}

/** The clock for everything that locks or unlocks. */
object SteadyClock {
    private const val SAVE_EVERY = 5 * 60_000L
    private lateinit var prefs: SharedPreferences
    private var boot = 0
    private var last: Anchor? = null
    private var saved = 0L

    fun init(context: Context, prefs: SharedPreferences) {
        this.prefs = prefs
        boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        last = if (prefs.contains("clockTime")) Anchor(prefs.getLong("clockTime", 0), prefs.getLong("clockUptime", 0), prefs.getInt("clockBoot", 0)) else null
        saved = 0
    }

    @Synchronized
    fun now(): Long {
        val uptime = SystemClock.elapsedRealtime()
        val phone = System.currentTimeMillis()
        val time = steadyTime(last, phone, uptime, boot, network())
        last = Anchor(time, uptime, boot)
        if (saved == 0L || uptime - saved > SAVE_EVERY) {
            saved = uptime
            prefs.edit { putLong("clockTime", time); putLong("clockUptime", uptime); putInt("clockBoot", boot) }
        }
        return shownTime(time, phone)
    }

    /** See [clockNote]. */
    fun note(): String? {
        now()
        return clockNote(last!!.time, System.currentTimeMillis(), network() != null)
    }

    private fun network(): Long? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null
        else try { SystemClock.currentNetworkTimeClock().millis() } catch (_: Exception) { null } // none yet since the phone started
}
