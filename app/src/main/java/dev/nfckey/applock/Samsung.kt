package dev.nfckey.applock

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Samsung phones ignore what [Gray] and [Dark] ask of Android. Their own Modes and Routines app can do it, and lets other
 * apps start and end a routine that you saved there. So this app hands Samsung's editor a routine that has only the effect
 * in it, you tap Save once, and from then on [Repo] starts and ends it. It holds no times, so it can't lag behind yours.
 * Samsung doesn't document any of this, so everything here takes no for an answer.
 */
object Samsung {
    /** [action] and [settings] are Samsung's own names for it: each setting with its kind and value. */
    enum class Effect(val title: String, val action: String, val settings: List<Triple<String, String, String>>) {
        GRAY("Black and white", "gray_scale", listOf(Triple("toggle_value", "BOOLEAN", "true"))),
        // A 2 is Android's number for "always dark".
        DARK("Dark screen", "dark_mode_v3", listOf(Triple("enable_dark_mode", "STRING", "2"), Triple("enable_dark_theme", "BOOLEAN", "true"))),
        ;
        /** What the routine is called in Samsung's list, and how it's found there. */
        val routine get() = "${BuildConfig.APP_NAME}: ${title.lowercase()}"
    }

    val phone get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    private const val PACKAGE = "com.samsung.android.app.routines"
    private val PROVIDER = "content://$PACKAGE.externalprovider".toUri()
    private val LIST = "$PROVIDER/routine_list?condition_type=manual&only_enabled=0".toUri()
    private const val KIND = "application/vnd.samsung.routines"
    private const val HEAD = 512

    /** Whether this phone's Modes and Routines answers at all. Older ones don't. */
    var works = false
        private set
    private var saved = emptyMap<Effect, Long>()
    fun has(e: Effect) = e in saved

    /** Reads which routines are there: they can be saved or deleted only in Samsung's app. */
    fun look(context: Context) {
        if (!phone) return
        val found = runCatching {
            context.contentResolver.query(LIST, null, null, null, null)?.use { c ->
                val (id, name) = c.getColumnIndexOrThrow("uuid") to c.getColumnIndexOrThrow("name")
                generateSequence { if (c.moveToNext()) c.getString(name) to c.getLong(id) else null }.toList()
            }
        }.getOrNull()
        works = found != null
        saved = Effect.entries.mapNotNull { e -> found?.find { it.first == e.routine }?.let { e to it.second } }.toMap()
    }

    /** Starts or ends the routine. False if that didn't work, so that it's tried again. Only what this app started is ended. */
    fun run(context: Context, e: Effect, on: Boolean): Boolean {
        val id = saved[e] ?: return true
        if (!on && !started(context, e)) return true
        val error = runCatching {
            val answer = context.contentResolver.call(PROVIDER, if (on) "start_manual_routine" else "end_manual_routine", null, Bundle().apply { putLong("uuid", id) })
            if (answer?.getBoolean("success") == true) null else answer?.getString("error") ?: "no answer"
        }.getOrElse { it.javaClass.name }
        if (error == null) prefs(context).edit().putBoolean(e.name, on).apply()
        else Trouble.note("Samsung didn't ${if (on) "start" else "end"} \"${e.title}\": $error")
        return error == null
    }

    private fun prefs(context: Context) = context.getSharedPreferences("samsung", Context.MODE_PRIVATE)
    private fun started(context: Context, e: Effect) = prefs(context).getBoolean(e.name, false)

    /** Opens Samsung's editor with everything filled in. False if this phone has none. */
    fun offer(a: MainActivity, e: Effect): Boolean = runCatching {
        val file = File(a.cacheDir, "routine/${e.name.lowercase()}.rtn").apply { parentFile!!.mkdirs(); writeBytes(file(e)) }
        val uri: Uri = FileProvider.getUriForFile(a, "${a.packageName}.shared", file)
        // Without a task of its own, so that Save leads back here.
        a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, KIND).setPackage(PACKAGE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.isSuccess

    /** A routine the way Samsung shares one: a header filled up to [HEAD] bytes, the routine itself, and an empty list of pictures. */
    fun file(e: Effect): ByteArray {
        val routine = JSONObject().put("version", "1.0.0").put("name", e.routine)
            .put("conditions", JSONArray().put(part("manual_execute")))
            .put("actions", JSONArray().put(part(e.action).put("intent_param", JSONArray(e.settings.map { (key, kind, value) -> JSONObject().put("KEY", key).put("TYPE", kind).put("VALUE", value) }))))
            .toString().toByteArray()
        val end = JSONObject().put("resource_table", JSONArray()).toString().toByteArray()
        val head = JSONObject().put("version", "1.0").put("valid_state", "").put("body_size", routine.size).put("footer_size", end.size).put("description", e.routine).toString().toByteArray()
        return head.copyOf(HEAD) + routine + end
    }

    private fun part(tag: String) = JSONObject().put("package", PACKAGE).put("tag", tag).put("version", 1)
}

/** Says what is about to open, as Samsung's screen looks like none of this app's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamsungStep(a: MainActivity, mode: Mode, effect: Samsung.Effect, onClose: () -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text("One step in Samsung's settings", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text("Samsung needs your OK for this, once. Its own screen opens with everything filled in. Tap Save there, and you're done.", Modifier.fillMaxWidth(), color = Muted)
        Button({ onClose(); a.openRoutine(mode.id, effect) }, Modifier.fillMaxWidth()) { Text("Open Samsung's screen") }
        TextButton(onClose) { Text("Not now") }
    }
}
