package dev.nfckey.applock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

const val PAUSE = "Pause while unlocked"

/** Extras that not everyone needs. Nothing here does anything until it's turned on. */
@Composable
fun LabsScreen(a: MainActivity, state: State) = Page(EXTRAS, "Things to try, some of them new and still being tried out. All of them are off until you turn them on.") {
    a.message?.let { Text(it, color = Accent) }
    Row2(PAUSE, if (state.pauseApps.isEmpty()) "Off" else countLabel(state.pauseApps.size), "A quiet moment before an app opens.") { a.message = null; a.screen = Screen.PAUSE_APPS }
    Row2(LIMITS, if (state.limits.isEmpty()) "Off" else countLabel(state.limits.size), "A set time each day for an app.") { a.message = null; a.screen = Screen.LIMITS }
    // Only a reminder of an idea, for whoever makes this app.
    Later(PLAN, "Not ready yet.")
    // Where it does work, it's on the page of each mode.
    if (Samsung.phone && !remember(a.refresh) { Samsung.works }) Later(GRAY, "Your phone doesn't let apps do this.")
}

@Composable
private fun Later(title: String, why: String) = Column(Modifier.fillMaxWidth().alpha(0.5f).clip(RoundedCornerShape(18.dp)).background(Panel).padding(horizontal = 18.dp, vertical = 11.dp)) {
    Text(title)
    Text(why, color = Muted, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun PauseApps(state: State) {
    var query by remember { mutableStateOf("") }
    val apps = rememberApps(state.alwaysOn) { it.pkg !in state.pauseApps }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            Text(PAUSE, Modifier.padding(top = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Text(
                "Tick the apps you open without thinking. Before one opens, you'll get a ${PauseActivity.MOMENT}-second pause and an idea for something else to do. ${Ideas.ALL.size} ideas are built in, and you can add your own.", color = Muted,
            )
            ToDo(state.toDo)
            Text("Apps", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), placeholder = { Text("Search") }, singleLine = true)
        }
        appRows(apps, query, ticked = { it.pkg in state.pauseApps }, first = { it.tempting }, onUntickAll = { group -> Repo.edit { s -> s.copy(pauseApps = s.pauseApps - group.map { it.pkg }.toSet()) } }) { e ->
            Repo.edit { it.copy(pauseApps = if (e.pkg in it.pauseApps) it.pauseApps - e.pkg else it.pauseApps + e.pkg) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Your own list, shown one at a time on the quiet screen. */
@Composable
private fun ToDo(all: List<String>) = Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(18.dp)).background(Panel).padding(18.dp)) {
    var typed by remember { mutableStateOf("") }
    fun add() { if (typed.isNotBlank()) Repo.edit { it.withIdea(typed) }; typed = "" }
    Text("Your own ideas")
    all.forEach { idea ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(idea, Modifier.weight(1f))
            IconButton({ Repo.edit { it.copy(toDo = it.toDo - idea) } }) { Icon(painterResource(R.drawable.ic_trash), "Remove $idea", tint = Muted) }
        }
    }
    OutlinedTextField(
        typed, { typed = it.take(60) }, Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text(if (all.isEmpty()) "Such as: Go for a walk" else "Add another") }, singleLine = true,
        trailingIcon = { TextButton(::add, enabled = typed.isNotBlank()) { Text("Add") } },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
    )
}
