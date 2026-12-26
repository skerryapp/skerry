package dev.nfckey.applock

import android.content.Intent
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

const val INVITES = "Invite someone"

/**
 * A link that asks someone to put their phone away at the same time. It holds a start and a length, and nothing
 * else: no names, no modes and no apps. They come after the "#", which a browser never sends to a website. What comes
 * in is only ever an offer: it fills in a page, and nothing is planned until that is saved.
 */
object Invite {
    /** Opens [BuildConfig.APP_NAME], or says how to get it. It reads the same code, so change both together. */
    val PAGE = if (BuildConfig.PLAY) "https://skerryapp.github.io/fdroid/play/together/" else "https://skerryapp.github.io/fdroid/together/"
    private const val SCHEME = "skerry"
    private const val MINUTE = 60_000L
    private const val SHORTEST = 5
    private const val LONGEST = 24 * 60 - 1
    private const val AHEAD = 366 * 24 * 60 * MINUTE
    private val FORM = Regex("1\\.([0-9a-z]{1,8})\\.([1-9][0-9]{0,3})")

    fun code(s: Schedule, zone: ZoneId) = s.window(s.once!!, zone).let { "1.${(it.start / MINUTE).toString(36)}.${it.length / MINUTE}" }

    /** The same moment on this phone's clock, or null for anything that isn't a time still to come. */
    fun read(code: String?, now: Long, zone: ZoneId, mode: String = FIRST_MODE): Schedule? {
        val (start, minutes) = FORM.matchEntire(code ?: return null)?.destructured ?: return null
        val from = start.toLong(36) * MINUTE; val length = minutes.toInt()
        if (length !in SHORTEST..LONGEST || from > now + AHEAD || from + length * MINUTE <= now) return null
        val at = Instant.ofEpochMilli(from).atZone(zone)
        val minute = at.hour * 60 + at.minute
        return Schedule(UUID.randomUUID().toString(), setOf(at.dayOfWeek), minute, (minute + length) % (24 * 60), mode = mode, once = at.toLocalDate())
    }

    /** The code in a link that opened the app, whether through [PAGE] or straight from Android. Null if it isn't an invite. */
    fun from(intent: Intent): String? {
        val link = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW } ?: return null
        return if (link.scheme == SCHEME) link.lastPathSegment.orEmpty() else link.fragment.orEmpty()
    }

    fun text(s: Schedule, zone: ZoneId) =
        "Phones away with me? ${s.title()}.\n\nThis link opens the invite in ${BuildConfig.APP_NAME}, or shows you how to get it (Android only):\n$PAGE#${code(s, zone)}"
}
