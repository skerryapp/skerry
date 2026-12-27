package dev.nfckey.applock

import android.content.Context
import android.net.Uri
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
fun AppListCard(a: MainActivity) = Card(
    "Save app list", "Is an app suggested in the wrong place, or missing? This file shows how ${BuildConfig.APP_NAME} sorts the apps on this phone, and the modes you ticked them in. Not your tags, times, devices or how you use your phone. It goes nowhere unless you share it.",
    "Save to a file", a::saveAppList,
)
