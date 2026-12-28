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

/** Whose calls still ring at night. */
enum class Callers(val title: String, val people: Int) {
    FAVORITES("Favorite contacts", ZenPolicy.PEOPLE_TYPE_STARRED),
    CONTACTS("All contacts", ZenPolicy.PEOPLE_TYPE_CONTACTS),
    ANYONE("Anyone", ZenPolicy.PEOPLE_TYPE_ANYONE),
    NOBODY("Nobody", ZenPolicy.PEOPLE_TYPE_NONE),
}

/** Do Not Disturb while Sleep is on, through a rule of this app's own. Your phone's own Do Not Disturb settings stay as they are. */
object Night {
    private const val ABOUT = "night"
    /** The last thing Android was told, since this is called often. Null when that didn't work, or after a restart. */
    private var now: Boolean? = null

    fun set(context: Context, state: State) {
        val on = state.night && state.asleep(SteadyClock.now(), Repo.zone()) != null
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
            "${BuildConfig.APP_NAME}: Sleep", null, ComponentName(context, MainActivity::class.java), Gray.about(context, ABOUT), policy(who), NotificationManager.INTERRUPTION_FILTER_PRIORITY, true,
        )
    )

    /** Podcasts keep playing. Someone who calls twice within 15 minutes gets through, as that may be an emergency. */
    fun policy(who: Callers): ZenPolicy = ZenPolicy.Builder().disallowAllSounds().allowAlarms(true).allowMedia(true).allowCalls(who.people).allowRepeatCallers(who != Callers.NOBODY).build()
}

val NIGHT_ASK = "Android asks you to allow this once. Find ${BuildConfig.APP_NAME} in the list and switch it on. ${BuildConfig.APP_NAME} doesn't see who calls you."

/** On the page of Sleep, and in the [setup], which asks for Android's permission on the way to its next page. */
@Composable
fun NightRows(a: MainActivity, state: State, setup: Boolean = false) {
    val allowed = remember(a.refresh) { Gray.allowed(a) }
    var ask by remember { mutableStateOf(false) }
    var who by remember { mutableStateOf(false) }
    fun change(edit: (State) -> State) { Night.forget(a); Repo.edit(edit); Night.set(a, Repo.state.value) }
    SwitchRow("Do Not Disturb", if (setup) "Your favorite contacts can still call. Alarms still ring." else "No sounds from calls or messages. Alarms still ring.", state.night && (allowed || setup)) { on ->
        change { it.copy(night = on) }
        if (on && !allowed && !setup) ask = true
    }
    if (state.night && allowed && !setup) Row2("Who can still call", state.nightCalls.title) { who = true }
    var dark by remember { mutableStateOf(Repo.darkSleep) }
    SwitchRow("Dark screen", "Easier on your eyes at night.", dark) { dark = it; Repo.darkSleep = it }
    if (Gray.possible && setup) SwitchRow(GRAY, "No colors on your whole phone.", state.gray) { on -> Repo.edit { it.copy(gray = on) } }
    else if (Gray.possible) GrayRow(a, state)
    if (ask) Window("Do Not Disturb", NIGHT_ASK, { ask = false }) {
        Button({ ask = false; Gray.openAccess(a) }, Modifier.fillMaxWidth()) { Text("Open settings") }
        OutlinedButton({ ask = false }, Modifier.fillMaxWidth()) { Text("Not now") }
    }
    if (who) AlertDialog(
        onDismissRequest = { who = false },
        title = { Text("Who can still call?") },
        text = {
            Column {
                Callers.entries.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { change { it.copy(nightCalls = c) } }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(c == state.nightCalls, { change { it.copy(nightCalls = c) } })
                        Text(c.title)
                    }
                }
                Text(if (state.nightCalls == Callers.NOBODY) "Not even in an emergency." else "Someone who calls twice within 15 minutes also gets through.", Modifier.padding(top = 8.dp), color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton({ who = false }) { Text("OK") } },
    )
}
