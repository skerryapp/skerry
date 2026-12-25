package dev.nfckey.applock

import android.content.Context
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/** How the apps on this phone are sorted, as a text to read or send. It leaves out tags, times and devices on purpose. */
fun State.appList(apps: List<Entry>, never: Set<String>): String {
    fun line(e: Entry): String {
        val ticked = (modes + builtIn).filter { e.pkg in it.allowed }.map { it.name } + listOfNotNull("Always On".takeIf { e.pkg in alwaysOn })
        return "${e.label} (${e.pkg}) | suggested: ${suggestedIn(e).joinToString().ifEmpty { "-" }} | ticked: ${ticked.joinToString().ifEmpty { "-" }}"
    }
    val (fixed, rest) = apps.sortedBy { it.label.lowercase() }.partition { it.pkg in never }
    val (system, own) = rest.partition { it.system }
    val groups = listOf("Your apps" to own.map(::line), "System apps" to system.map(::line), "Not in the lists, because no mode blocks them" to fixed.map { "${it.label} (${it.pkg})" })
    return "${BuildConfig.APP_NAME} ${BuildConfig.VERSION_NAME}, app list\n" + groups.joinToString("") { (title, lines) -> "\n$title: ${lines.size}\n" + lines.joinToString("") { "$it\n" } }
}

object AppListFile {
    const val NAME = "skerry-apps.txt"

    fun save(context: Context, to: Uri) = runCatching {
        val text = Repo.state.value.appList(readApps(context, emptySet()), Repo.neverBlock())
        context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) }
    }.isSuccess
}

@Composable
fun AppListScreen(a: MainActivity) = Page(
    "Save app list", "If an app is suggested in the wrong place, or missing where you'd expect it, this file shows how ${BuildConfig.APP_NAME} sorts the apps on this phone.",
) {
    a.message?.let { Text(it, color = Accent) }
    Card(
        "What's in it", "The names of your apps, whether they're under \"Your apps\" or \"System apps\", where they're suggested, and the names of the modes you ticked them in. Not your tags, times, devices or how you use your phone.",
        "Save to a file", a::saveAppList,
    )
    Text("The file stays where you put it. ${BuildConfig.APP_NAME} sends it nowhere, so nobody sees it unless you share it.", color = Muted)
}
