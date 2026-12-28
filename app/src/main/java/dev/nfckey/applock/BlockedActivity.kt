package dev.nfckey.applock

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class BlockedActivity : NfcActivity() {
    private var title by mutableStateOf("")
    private var unlocked by mutableStateOf(false)
    private var note by mutableStateOf<String?>(null)
    private var name by mutableStateOf("")
    /** The app that had its time for today, if that is what this is about. */
    private var limited by mutableStateOf<String?>(null)
    private var more by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(intent)
        setContent {
            LockTheme {
                val state by Repo.state.collectAsState()
                LaunchedEffect(state.locked) {
                    if (state.locked) unlocked = false else if (!unlocked && limited == null) finish()
                }
                BackHandler { goHome() }
                Column(
                    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val pause = state.pause
                    if (unlocked && pause != null) {
                        RelockChoice(state) { finish() }
                        return@Column
                    }
                    limited?.let { app ->
                        val scan = { startActivity(MainActivity.scanFor(this@BlockedActivity, app)); finish() }
                        UsedUp(name, state.limits.find { it.app == app }?.minutes ?: 0, more, note, scan.takeIf { state.keys.any { it.printed } }, ::goHome, ::finish)
                        return@Column
                    }
                    Dial(locked = true)
                    Spacer(Modifier.height(32.dp))
                    Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(note ?: state.lockLine.wholeTimes(), color = Muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(32.dp))
                    Button(onClick = ::goHome) { Text(if (state.islandHome) "Go to your island" else "Go to home screen") }
                    // Only this way around: turning it off during a lock would be a step back.
                    if (!state.islandHome) TextButton({ Repo.edit { it.copy(islandHome = true) } }) { Text("Turn on the island home screen") }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        show(intent)
    }

    override fun onResume() {
        super.onResume()
        if (limited.let { if (it == null) !Repo.state.value.locked && !unlocked else !more && !Limits.over(it) }) finish()
    }

    private fun show(intent: Intent) {
        note = null
        unlocked = false
        val pkg = intent.getStringExtra(PACKAGE)
        limited = pkg?.takeIf { intent.getBooleanExtra(LIMIT, false) }
        more = false
        name = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg!!, 0)).toString()
        }.getOrDefault("This app")
        title = "$name is blocked"
        if (pkg != null && Repo.isNew(pkg)) note = "It was installed after you locked your phone, so it stays blocked until this lock is over."
    }

    override fun onTag(tag: ScannedTag) {
        limited?.let { app ->
            if (more || repeats(tag)) return
            more = Repo.moreTime(tag.keyId, app)
            if (!more) note = "That tag isn't one of yours."
            return buzz(more)
        }
        when (toggle(tag)) {
            Tap.UNLOCKED -> unlocked = true
            Tap.LOCKED -> unlocked = false
            // Nothing else is on, so this is a new lock.
            Tap.PICK_MODE -> { startActivity(MainActivity.open(this, true)); finish() }
            Tap.UNKNOWN_KEY -> note = "That tag isn't one of yours."
            else -> {}
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        const val PACKAGE = "package"
        /** It isn't the lock that blocks the app, but its [Limit]. */
        const val LIMIT = "limit"
    }
}
