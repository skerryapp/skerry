package dev.nfckey.applock

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Whose calls still ring during Do Not Disturb. */
enum class Callers(val title: String, val people: Int) {
    FAVORITES("Favorite contacts", ZenPolicy.PEOPLE_TYPE_STARRED),
    CONTACTS("All contacts", ZenPolicy.PEOPLE_TYPE_CONTACTS),
    ANYONE("Anyone", ZenPolicy.PEOPLE_TYPE_ANYONE),
    NOBODY("Nobody", ZenPolicy.PEOPLE_TYPE_NONE),
}

/** Do Not Disturb while a mode with it is on, through a rule of this app's own. Your phone's own Do Not Disturb settings stay as they are. */
object Night {
    private const val ABOUT = "night"
    /** The last thing Android was told, since this is called often. Null when that didn't work, or after a restart. */
    private var now: Boolean? = null

    fun set(context: Context, state: State) {
        val on = state.quietNow(SteadyClock.now(), Repo.zone())
        if (now == on || !Gray.allowed(context)) return
        val id = Gray.rule(context, ABOUT)
        // Never used, so there is nothing to switch off.
        if (!on && id == null) { now = false; return }
        now = runCatching { Gray.tell(context, id ?: add(context, state.nightCalls), ABOUT, on); on }.getOrNull()
    }

    /** Made anew the next time it's needed, or gone for good if it's switched off. */
    fun forget(context: Context) {
        Gray.rule(context, ABOUT)?.let { runCatching { Gray.manager(context).removeAutomaticZenRule(it) } }
        now = null
    }

    private fun add(context: Context, who: Callers) = Gray.manager(context).addAutomaticZenRule(
        AutomaticZenRule(
            "${BuildConfig.APP_NAME}: Do Not Disturb", null, ComponentName(context, MainActivity::class.java), Gray.about(context, ABOUT), policy(who), NotificationManager.INTERRUPTION_FILTER_PRIORITY, true,
        )
    )

    /** Podcasts keep playing. Someone who calls twice within 15 minutes gets through, as that may be an emergency. */
    fun policy(who: Callers): ZenPolicy = ZenPolicy.Builder().disallowAllSounds().allowAlarms(true).allowMedia(true).allowCalls(who.people).allowRepeatCallers(who != Callers.NOBODY).build()
}

val NIGHT_ASK = "Android asks you to allow this once. Find ${BuildConfig.APP_NAME} in the list and switch it on. ${BuildConfig.APP_NAME} doesn't see who calls you."

/** Whether something of this mode waits for Do Not Disturb access. */
val Mode.asksAndroid get() = quiet || gray && Gray.possible

/** What else a mode does: on its own page, and for Sleep also in the [setup], which asks for Android's permission on the way to its next page. */
@Composable
fun WhileOn(a: MainActivity, state: State, mode: Mode, setup: Boolean = false) {
    val allowed = remember(a.refresh) { Gray.allowed(a) }
    val routines = remember(a.refresh) { Samsung.works }
    var ask by remember { mutableStateOf<String?>(null) }
    var who by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf<Samsung.Effect?>(null) }
    fun change(edit: (Mode) -> Mode) = Repo.edit { it.editMode(mode.id, edit) }
    SwitchRow(QUIET, if (state.nightCalls == Callers.NOBODY) "Nobody can call. Alarms still ring." else "${state.nightCalls.title} can still call.", mode.quiet && (allowed || setup)) { on ->
        change { it.copy(quiet = on) }
        if (on && !allowed && !setup) ask = QUIET
    }
    if (mode.quiet && allowed && !setup) Row2("Who can still call", state.nightCalls.title) { who = true }
    SwitchRow(DARK, "Easier on your eyes.", mode.dark) { on ->
        change { it.copy(dark = on) }
        if (on && routines && !setup && !Samsung.has(Samsung.Effect.DARK)) step = Samsung.Effect.DARK
    }
    // Until then only this app and its home screen go dark.
    if (mode.dark && routines && !setup && !Samsung.has(Samsung.Effect.DARK)) Row2("Dark in all your apps", "One step left", "One step in Samsung's settings.", mark = WORTH) { step = Samsung.Effect.DARK }
    if (Gray.possible || routines && !setup) {
        val ready = if (routines) Samsung.has(Samsung.Effect.GRAY) else allowed || setup
        SwitchRow(GRAY, "No colors on your whole phone.", mode.gray && ready) { on ->
            if (on && routines && !ready) step = Samsung.Effect.GRAY
            else { change { it.copy(gray = on) }; if (on && !ready) ask = GRAY }
        }
        if (mode.gray && ready && !setup) TryGray(a)
    }
    step?.let { SamsungStep(a, mode, it) { step = null } }
    ask?.let { what ->
        Window(what, NIGHT_ASK, { ask = null }) {
            Button({ ask = null; Gray.openAccess(a) }, Modifier.fillMaxWidth()) { Text("Open settings") }
            OutlinedButton({ ask = null }, Modifier.fillMaxWidth()) { Text("Not now") }
        }
    }
    fun pick(c: Callers) { Night.forget(a); Repo.edit { it.copy(nightCalls = c) }; Night.set(a, Repo.state.value) }
    if (who) AlertDialog(
        onDismissRequest = { who = false },
        title = { Text("Who can still call?") },
        text = {
            Column {
                Callers.entries.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { pick(c) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(c == state.nightCalls, { pick(c) })
                        Text(c.title)
                    }
                }
                Text((if (state.nightCalls == Callers.NOBODY) "Not even in an emergency." else "Someone who calls twice within 15 minutes also gets through.") + " This counts for all your modes.", Modifier.padding(top = 8.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton({ who = false }) { Text("OK") } },
    )
}
