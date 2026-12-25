package dev.nfckey.applock

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Decides when an app you chose under Labs waits a moment before it opens. Kept in memory only, so there is nothing to count. */
object Breather {
    /** Going back to an app within this time is still the same visit. */
    const val VISIT = 5 * 60_000L

    /** When each of these apps was last seen in front. */
    private val seen = mutableMapOf<String, Long>()

    /** Called whenever a screen comes to the front, and every few seconds while it stays there. */
    fun check(context: Context, source: ComponentName) {
        val pkg = source.packageName
        val state = Repo.state.value
        if (pkg !in state.pauseApps) return
        // Blocked, so not a visit.
        if (state.locked && Repo.blocks(pkg)) return
        val now = SystemClock.elapsedRealtime()
        if (state.waitsFor(pkg) && !visiting(pkg, now) && !inCall(context) && !Repo.isVoiceTyping(source))
            context.startActivity(Intent(context, PauseActivity::class.java).putExtra(PauseActivity.PACKAGE, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        else opened(pkg, now)
    }

    fun opened(pkg: String, now: Long = SystemClock.elapsedRealtime()) { seen[pkg] = now }

    fun visiting(pkg: String, now: Long) = seen[pkg]?.let { now - it < VISIT } == true

    /** A call through an app like WhatsApp, ringing or going on, must never have to wait. */
    private fun inCall(context: Context) = context.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL
}

/** A quiet moment before an app opens. Then it's up to you: unlocked time is your own. */
class PauseActivity : ComponentActivity() {
    private var pkg by mutableStateOf("")
    private var idea by mutableStateOf<String?>(null)
    /** Goes up with each new visit, which starts the moment again. */
    private var visit by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(intent, savedInstanceState?.getString(IDEA))
        setContent {
            LockTheme {
                val state by Repo.state.collectAsState()
                // The lock has its own screen for this app, and in the car it just opens.
                LaunchedEffect(state) { if (!state.waitsFor(pkg)) finish() }
                BackHandler { goHome() }
                val name = remember(pkg) { runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault("This app") }
                var left by rememberSaveable(visit) { mutableIntStateOf(MOMENT) }
                // Only while it can be seen: Compose stops its clock when the screen is off or covered.
                LaunchedEffect(visit) { while (left > 0) { withFrameNanos {}; delay(1_000); left-- } }
                Moment(name, idea, left, ::goHome) { Breather.opened(pkg); finish() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        visit++
        show(intent, null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(IDEA, idea)
    }

    private fun show(intent: Intent, before: String?) {
        pkg = intent.getStringExtra(PACKAGE).orEmpty()
        idea = before ?: Repo.state.value.toDo.let { all -> (all - listOfNotNull(last).toSet()).ifEmpty { all }.randomOrNull() }
        last = idea
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        const val PACKAGE = "package"
        private const val IDEA = "idea"
        /** Seconds. */
        const val MOMENT = 10
        /** So that the same idea doesn't come twice in a row. */
        private var last: String? = null
    }
}

@Composable
private fun Moment(app: String, idea: String?, left: Int, onLeave: () -> Unit, onOpen: () -> Unit) {
    Waves(Modifier.fillMaxSize())
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp).padding(top = 32.dp, bottom = SEA + 32.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Text("Take a breath", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(if (left > 0) "You can open $app in a moment." else "$app is ready when you are.", color = Muted, textAlign = TextAlign.Center)
        if (idea != null) {
            Spacer(Modifier.height(40.dp))
            Text("Or from your own list:", color = Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(idea, color = Accent, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(48.dp))
        // As tall as the buttons, so nothing moves when they appear.
        Column(Modifier.widthIn(max = 280.dp).heightIn(min = 104.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            if (left > 0) LinearProgressIndicator({ 1f - left.toFloat() / PauseActivity.MOMENT }, Modifier.width(160.dp), color = Accent, trackColor = Panel, drawStopIndicator = {})
            else {
                Button(onLeave, Modifier.fillMaxWidth()) { Text("Not now") }
                OutlinedButton(onOpen, Modifier.fillMaxWidth()) { Text("Open") }
            }
        }
    }
}
