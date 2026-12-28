package dev.nfckey.applock

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Entry(val pkg: String, val label: String, val icon: ImageBitmap, val system: Boolean, val forDriving: Boolean, val background: Boolean, val audio: Boolean, val spoken: Boolean, val headphones: Boolean, val outdoors: Boolean = false, val trail: Boolean = false, /** Easy to open without thinking. */ val tempting: Boolean = false, /** What people need during the day: passwords, notes, texting and calling. */ val daily: Boolean = false)

fun countLabel(apps: Int) = when (apps) { 0 -> "None"; 1 -> "1 app"; else -> "$apps apps" }

/** Every app you can choose, except [skip]. Those for which [last] is false come first. Read again when [refresh] changes. */
@Composable
fun rememberApps(skip: Set<String> = emptySet(), refresh: Int = 0, last: (Entry) -> Boolean): List<Entry> {
    val context = LocalContext.current
    val all by produceState(emptyList<Entry>(), refresh) {
        value = withContext(Dispatchers.IO) { readApps(context, Repo.neverBlock() + skip).sortedWith(compareBy({ last(it) }, { it.label.lowercase() })) }
    }
    return all
}

/** The apps on this phone and what kinds they are. Slow, so not for the main thread. */
fun readApps(context: Context, skip: Set<String>): List<Entry> {
    val pm = context.packageManager
    val kinds = AppKinds(context)
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.filter { it.packageName !in skip }
        .map { app ->
            val label = app.loadLabel(pm).toString()
            Entry(app.packageName, label, app.loadIcon(pm).toBitmap(96, 96).asImageBitmap(), kinds.system(app), kinds.forDriving(app), kinds.background(app, label), kinds.audio(app), kinds.spoken(app, label), kinds.headphones(app, label) || kinds.alsoPlays(app), kinds.outdoors(app, label), kinds.trail(app, label), kinds.tempting(app), kinds.tool(app) || kinds.passwords(app) || kinds.notes(app, label) || kinds.calling(app))
        }
}

/** The [first] apps are suggestions. Nothing ticks everything at once, since that would undo the point of a mode. */
fun LazyListScope.appRows(apps: List<Entry>, query: String, ticked: (Entry) -> Boolean, first: (Entry) -> Boolean = { false }, /** A small line under its name. */ note: (Entry) -> String? = { null }, onUntickAll: ((List<Entry>) -> Unit)? = null, onFlip: (Entry) -> Unit) {
    val (top, rest) = apps.filter { it.label.contains(query.trim(), true) }.partition(first)
    val (system, own) = rest.partition { it.system }
    for ((title, group) in listOf("Suggested" to top, "Your apps" to own, "System apps" to system)) {
        if (group.isEmpty()) continue
        item(key = title) {
            Row(Modifier.padding(top = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = Accent, fontWeight = FontWeight.SemiBold)
                if (onUntickAll != null && group.any(ticked)) TextButton(onClick = { onUntickAll(group) }) { Text("Untick all") }
            }
        }
        items(group, key = { it.pkg }) { e ->
            Row(Modifier.fillMaxWidth().clickable { onFlip(e) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(e.icon, null, Modifier.size(40.dp))
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    Text(e.label)
                    note(e)?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
                }
                Checkbox(ticked(e), { onFlip(e) })
            }
        }
    }
}

@Composable
fun AlwaysOn(state: State, intro: (@Composable () -> Unit)? = null) {
    var query by remember { mutableStateOf("") }
    val apps = rememberApps { it.pkg !in state.alwaysOn }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            if (intro != null) intro() else Text("Always On", Modifier.padding(top = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
            if (intro == null) Text(
                "$ON_ALWAYS Think of a smoke alarm or a security camera.\n\n$CALLS", color = Muted,
            )
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Search") }, singleLine = true)
        }
        appRows(apps, query, ticked = { it.pkg in state.alwaysOn }, first = { it.background }) { e ->
            Repo.edit { it.setAlwaysOn(e.pkg, e.pkg !in it.alwaysOn) }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

/** Under an app in a mode's list. Ticking it there moves it from "Always On" on the home screen to the main list. */
fun State.alwaysNote(app: Entry, ticked: Boolean) = if (app.pkg !in alwaysOn) null else if (ticked) "Also in Always On" else "Already in Always On"

/** Two questions of the setup: the apps for the day, and for the night. */
@Composable
fun ModeApps(state: State, mode: Mode, intro: @Composable () -> Unit) {
    var query by remember { mutableStateOf("") }
    val apps = rememberApps { it.pkg !in mode.allowed }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            intro()
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Search") }, singleLine = true)
        }
        appRows(apps, query, ticked = { it.pkg in mode.allowed }, first = { mode.suggests(it) }, note = { state.alwaysNote(it, it.pkg in mode.allowed) }) { e ->
            Repo.edit { s -> s.editMode(mode.id) { it.pick(if (e.pkg in it.allowed) it.allowed - e.pkg else it.allowed + e.pkg) } }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

/** Daytime or Sleep, if you deleted it, and a mode of your own. Tapping one never locks anything: it's set up first. */
@Composable
fun MoreModes(a: MainActivity, state: State) {
    val all = remember(state.modes, state.schedules) { state.suggestions().map { it to state.suggested(it, "") } }
    all.forEach { (s, times) -> ModeRow(s.title, s.about, times.title(), "Add") { a.addMode(s) } }
    Heading("Add more, if you like")
    Row2("Your own mode", "Add", "Such as workdays, weekends or a run.") { a.ownName = ""; a.screen = Screen.NAME }
}

@Composable
fun ModeRow(name: String, about: String?, times: String, action: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(name)
        if (!about.isNullOrEmpty()) Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium)
        Text(times.wholeTimes(), color = Accent, style = MaterialTheme.typography.bodyMedium)
    }
    if (action.isNotEmpty()) Text(action, Modifier.padding(start = 12.dp), color = Accent)
}

/** A mode of your own starts with its name, so that every page after this one can use it. */
@Composable
fun NameMode(a: MainActivity, state: State) = Page("What should this mode be called?", "Such as Family time or Weekend mornings. Or Quiet time, with no apps ticked, so only your Always On apps open.") {
    val focus = remember { FocusRequester() }
    val taken = a.ownName.isNotBlank() && !state.nameFree(a.ownName)
    fun next() { if (state.nameFree(a.ownName)) a.addMode(null, a.ownName) }
    OutlinedTextField(
        a.ownName, { a.ownName = capital(it.take(24)) }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Mode name") }, singleLine = true, isError = taken,
        supportingText = if (taken) ({ Text("You already have a mode with this name.") }) else null,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next), keyboardActions = KeyboardActions(onNext = { next() }),
    )
    Button(::next, enabled = state.nameFree(a.ownName)) { Text("Next") }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
