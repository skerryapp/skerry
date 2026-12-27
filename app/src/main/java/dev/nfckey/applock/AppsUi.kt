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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Entry(val pkg: String, val label: String, val icon: ImageBitmap, val system: Boolean, val forDriving: Boolean, val background: Boolean, val audio: Boolean, val spoken: Boolean, val headphones: Boolean, val outdoors: Boolean = false, val trail: Boolean = false)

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
            Entry(app.packageName, label, app.loadIcon(pm).toBitmap(96, 96).asImageBitmap(), kinds.system(app), kinds.forDriving(app), kinds.background(app, label) || kinds.tool(app) || kinds.notes(app, label) || kinds.calling(app), kinds.audio(app), kinds.spoken(app, label), kinds.headphones(app, label) || kinds.alsoPlays(app), kinds.outdoors(app, label), kinds.trail(app, label))
        }
}

/** The [first] apps are suggestions. Nothing ticks everything at once, since that would undo the point of a mode. */
fun LazyListScope.appRows(apps: List<Entry>, query: String, ticked: (Entry) -> Boolean, first: (Entry) -> Boolean = { false }, onUntickAll: ((List<Entry>) -> Unit)? = null, onFlip: (Entry) -> Unit) {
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
                Text(e.label, Modifier.weight(1f).padding(horizontal = 16.dp))
                Checkbox(ticked(e), { onFlip(e) })
            }
        }
    }
}

@Composable
fun AlwaysOn(state: State) {
    var query by remember { mutableStateOf("") }
    val apps = rememberApps { it.pkg !in state.alwaysOn }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            Text("Always On", Modifier.padding(top = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Text(
                "For apps that must keep working, like your child's school, your bank, a smoke alarm, a password manager or your texting app, and quick tools you may need at any moment, like the camera or your notes. They're never blocked, and their notifications never hidden, whatever locks your phone.\n\n$CALLS $OTHER_CALLS\n\n" +
                    "For each mode you set up, such as Work or Sleep, you can allow more apps, like Maps.", color = Muted,
            )
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Search") }, singleLine = true)
        }
        appRows(apps, query, ticked = { it.pkg in state.alwaysOn }, first = { it.background }) { e ->
            Repo.edit { it.setAlwaysOn(e.pkg, e.pkg !in it.alwaysOn) }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
fun Suggestions(a: MainActivity, state: State) = Page(if (state.noMode) WHEN else "Add a mode", "You can change everything later.") { FirstModes(a, state) }

/** The ready-made modes. Until there is one, they go by when they lock, as nobody knows what a mode is yet. */
@Composable
fun FirstModes(a: MainActivity, state: State) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val all = state.suggestions()
    val first = listOf(Suggestion.SLEEP, Suggestion.WORK).filter { it in all }
    var more by rememberSaveable { mutableStateOf(first.isEmpty()) }
    @Composable
    fun Offer(s: Suggestion, title: String = s.title) = Card(title, s.about, "Set up ${s.title} mode", { a.addMode(s) })
    first.forEach { Offer(it, if (!state.noMode) it.title else if (it == Suggestion.SLEEP) "At night" else "During work") }
    if (!more) TextButton(onClick = { more = true }) { Text(if (state.noMode) "Other times" else "More modes") }
    else {
        (all - first.toSet()).forEach { Offer(it) }
        Card("Your own", "Your own days and hours, with a name you choose.", "Set up your own mode", { a.ownName = ""; a.screen = Screen.NAME })
    }
}

/** A mode of your own starts with its name, so that every page after this one can use it. */
@Composable
fun NameMode(a: MainActivity, state: State) = Page("What should this mode be called?", "You can change the name later.") {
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
