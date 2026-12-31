package dev.nfckey.applock

import android.content.ClipData
import androidx.compose.material3.OutlinedButton
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import java.io.File
import java.time.ZoneId

private const val APP = BuildConfig.APP_NAME

/** Goes along when someone reports a problem. It never holds what notifications say, tag or code ids, names of devices, or surprise locks still to come. */
object Report {
    const val FILE = "skerry-report.txt"
    private const val WEEKS = 14 * 24 * 3_600_000L

    /** Names people typed, and the apps they use, are only in it if they want that. */
    class Names(state: State, private val shown: Boolean, private val label: (String) -> String) {
        private val own = state.modes.filter { it.own }.map { it.name }
        private val readyMade = (Suggestion.entries.map { it.title } + state.builtIn.map { it.name }).toSet()
        private val apps = mutableListOf<String>()

        fun mode(name: String) = when {
            shown || name in readyMade && name !in own -> name
            name in own -> "Own mode ${own.indexOf(name) + 1}"
            else -> "An earlier mode"
        }
        fun app(pkg: String) = if (shown) label(pkg) else { if (pkg !in apps) apps += pkg; "App ${apps.indexOf(pkg) + 1}" }
        fun apps(all: Collection<String>) = if (shown && all.isNotEmpty()) all.map(label).sorted().joinToString(", ") else "${all.size}"
    }

    /** The part about your setup and your locks. [events] and [pauses] are the lines of those files. */
    fun setup(state: State, names: Names, events: List<String>, pauses: List<String>, now: Long, zone: ZoneId): List<Pair<String, List<String>>> {
        fun times(s: Schedule) = s.title() + (if (s.random) ", by surprise, ${minutesLabel(s.total)} a day, ${minutesLabel(s.longest)} at a time" else "") +
            (if (s.on(now)) "" else ", paused") + if (s.id in state.dismissed) ", not locking now" else ""
        fun recent(line: String) = line.substringBefore(',').toLongOrNull()?.takeIf { it >= now - WEEKS }
        return listOf(
            "Setup" to listOf(
                "Tags: ${state.keys.count { !it.printed }}, printed codes: ${state.keys.count { it.printed }}",
                "Always On apps: ${names.apps(state.alwaysOn)}",
                "$ISLAND: ${yes(state.islandHome)}",
                "Apps with a pause: ${names.apps(state.pauseApps)}", "Apps with a daily limit: ${names.apps(state.limits.map { it.app })}",
                "Emergency unlocks used: ${state.emergencyUsed}, automatic locks off: ${yes(state.autoOff)}",
            ),
            "Modes" to (if (state.noMode) emptyList() else state.modes).flatMap { m ->
                listOf(names.mode(m.name) + (if (m.draft) ", not finished" else "") + listOfNotNull(QUIET.takeIf { m.quiet }, DARK.takeIf { m.dark }, GRAY.takeIf { m.gray }).joinToString("") { ", $it" } + ", extra apps: ${names.apps(m.allowed)}") + state.schedules.filter { state.mode(it.mode).id == m.id }.map { "    ${times(it)}" }
            } + state.builtIn.map { "${it.name}: ${state.cars.count { c -> state.mode(c.mode).id == it.id }} devices, apps: ${names.apps(it.allowed)}" },
            "Now" to listOf(
                if (state.locked) "Locked in ${state.lockedIn.joinToString(" and ") { names.mode(it) }}" else if (state.pause != null) "On a break until ${Trouble.stamp(state.pause.until, zone)}" else "Not locked",
            ) + state.reasons.map { r -> "    " + (if (r.connected) "Connected device" else r.label) + (r.until?.let { ", until ${Trouble.stamp(it, zone)}" } ?: ", without an end") },
            "Locks of the last two weeks" to events.mapNotNull { l ->
                val (_, what, modes) = l.split(',', limit = 3).takeIf { it.size == 3 } ?: return@mapNotNull null
                val at = recent(l) ?: return@mapNotNull null
                val says = Regex("^Break until (\\d+)$").find(what)?.let { "Break until ${Trouble.stamp(it.groupValues[1].toLong(), zone)}" } ?: what
                "${Trouble.stamp(at, zone)}  $says" + modes.split('\t').filter { it.isNotEmpty() }.joinToString(" and ") { names.mode(it) }.let { if (it.isEmpty()) "" else ", $it" }
            },
            "Pauses before apps" to pauses.mapNotNull { l ->
                val at = recent(l) ?: return@mapNotNull null
                l.split(',').takeIf { it.size == 3 }?.let { (_, pkg, what) -> "${Trouble.stamp(at, zone)}  ${names.app(pkg)}: $what" }
            },
        )
    }

    private fun yes(on: Boolean) = if (on) "on" else "off"

    fun text(context: Context, withNames: Boolean): String {
        val pm = context.packageManager
        fun label(pkg: String) = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val state = Repo.state.value
        val phone = "Phone" to listOf(
            "$APP ${BuildConfig.VERSION_NAME}" + if (BuildConfig.PLAY) " from Google Play" else "",
            "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}, ${Build.DISPLAY}",
            "Clock: ${Trouble.stamp(SteadyClock.now())}, phone says ${Trouble.stamp(System.currentTimeMillis())}",
        )
        val access = "Working" to listOf(
            "App blocking: ${yes(Repo.blockerOn())}, really running: ${if (BlockerService.running) "yes" else "NO"}",
            "Backup: ${yes(Backup.ready(context))}, running now: ${if (BackupService.running) "yes" else "no"}",
            "Uninstall protection: ${yes(Repo.adminOn())}", "Hide notifications: ${yes(Repo.quietOn())}", "Usage access: ${yes(Usage.allowed(context))}", "Lock button: ${yes(Repo.tileAdded)}",
        )
        val all = listOf(phone, access) + setup(state, Names(state, withNames, ::label), Usage.read(context, Usage.EVENTS), Usage.read(context, Usage.PAUSES), SteadyClock.now(), Repo.zone()) +
            listOf("Errors and restarts" to Trouble.lines(), "Why Android ended $APP" to Trouble.endings(context))
        return all.joinToString("\n\n") { (title, lines) -> "$title\n" + lines.ifEmpty { listOf("Nothing") }.joinToString("\n") }
    }

    private fun whole(context: Context, words: String, withNames: Boolean) = listOf(words.trim(), text(context, withNames)).filter { it.isNotEmpty() }.joinToString("\n\n")
    private val subject = "Problem with $APP ${BuildConfig.VERSION_NAME}"
    private fun mail() = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))

    /** The email apps on this phone. */
    fun mailApps(context: Context) = context.packageManager.queryIntentActivities(mail(), 0).map { it.activityInfo.packageName }.distinct()

    /**
     * An email in the app [pkg] with everything filled in and the report attached. Each app takes files in its own way. One that
     * takes none gets the report as text.
     */
    fun email(context: Context, pkg: String, words: String, withNames: Boolean): Intent {
        val file = File(File(context.cacheDir, "report").apply { mkdirs() }, FILE)
        file.writeText(whole(context, words, withNames))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.shared", file)
        val send = listOf("text/plain", "message/rfc822", "*/*").map { Intent(Intent.ACTION_SEND).setType(it).setPackage(pkg) }
            .find { context.packageManager.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY) != null }
            ?: return Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CONTACT?subject=${Uri.encode(subject)}&body=${Uri.encode(whole(context, words, withNames))}")).setPackage(pkg)
        return send.putExtra(Intent.EXTRA_EMAIL, arrayOf(CONTACT)).putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, words).putExtra(Intent.EXTRA_STREAM, uri)
            .apply { clipData = ClipData.newRawUri(null, uri) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Opens the one email app, or lets you pick from several. Null if it worked, or else what to do instead. */
    fun open(context: Context, words: String, withNames: Boolean): String? {
        val instead = "Copy the report or save it as a file instead, and send it to $CONTACT."
        val apps = mailApps(context)
        val allowed = apps.filter { !Repo.blocks(it) }
        if (apps.isEmpty()) return "There's no email app on this phone. $instead"
        if (allowed.isEmpty()) return "Your email app is blocked during this lock. What you wrote is kept here for when you're unlocked."
        val emails = allowed.map { email(context, it, words, withNames) }
        val all = if (emails.size == 1) emails[0] else Intent.createChooser(emails[0], null).putExtra(Intent.EXTRA_INITIAL_INTENTS, emails.drop(1).toTypedArray())
        return if (runCatching { context.startActivity(all) }.isSuccess) null else "Your email app didn't open. $instead"
    }

    fun copy(context: Context, words: String, withNames: Boolean) = context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(subject, whole(context, words, withNames)))

    fun save(context: Context, to: Uri, withNames: Boolean) = runCatching { context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(whole(context, Repo.trouble, withNames).toByteArray()) } }.isSuccess
}

@Composable
fun ReportPage(a: MainActivity, state: State) = Page(REPORT, null) {
    var words by remember { mutableStateOf(Repo.trouble) }
    var problem by remember(state.locked) { mutableStateOf<String?>(null) }
    val names = a.reportNames
    // Asked once you're back from your email, or the next time you open this page.
    var ask by remember(a.refresh) { mutableStateOf(Repo.reportOut) }
    var sent by remember { mutableLongStateOf(Repo.reportSent) }
    fun answer(yes: Boolean) {
        ask = false; Repo.reportOut = false; problem = null; a.message = null
        if (yes) { sent = SteadyClock.now(); Repo.reportSent = sent; words = ""; Repo.trouble = "" }
    }
    if (ask) Card("Did you send it?", "$APP can't see your email, so it asks.", if (words.isBlank()) "Yes" else "Yes, clear what I wrote", { answer(true) }, "Not yet", { answer(false) })
    else if (sent > 0) Text("You last sent one on ${day(sent, Repo.zone())}, ${clock(sent)}.".wholeTimes(), color = Accent)
    OutlinedTextField(words, { words = it; Repo.trouble = it }, Modifier.fillMaxWidth(), label = { Text("What went wrong?") }, minLines = 4)
    Text("A new report goes along each time, with everything up to now: how $APP is set up, your locks of the last two weeks, and any errors.", color = Muted)
    SwitchRow("Include app names", "Helps if the problem is with one app.", names) { a.reportNames = it }
    Foldout("See the report", remember(names, state, a.refresh) { Report.text(a, names) })
    Button({ a.message = null; problem = Report.open(a, words, names).also { if (it == null) Repo.reportOut = true } }, Modifier.fillMaxWidth()) { Text("Open my email") }
    Text(problem ?: "Nothing is sent until you press send there. Or send it your own way, to $CONTACT:", color = if (problem != null) Accent else Muted)
    OutlinedButton({ Report.copy(a, words, names); Repo.reportOut = true; problem = "Copied. Paste it into an email to $CONTACT." }, Modifier.fillMaxWidth()) { Text("Copy the report") }
    OutlinedButton({ problem = null; a.saveReport() }, Modifier.fillMaxWidth()) { Text("Save it as a file") }
}
