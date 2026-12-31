package dev.nfckey.applock

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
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
import java.io.File
import kotlin.math.abs

/** Decides when an app you chose under Labs waits a moment before it opens. What you chose then is written down on this phone, for a fuller Activity tab later and for [Report]. */
object Breather {
    /** Going back to an app within this time is still the same visit. */
    const val VISIT = 5 * 60_000L

    /** The app that was just opened from the pause. Android doesn't always say that it's in front then. */
    var through: String? = null

    /** The app that is open now and was let through, for [left]. */
    private var inside: String? = null

    /** The 5 minutes count from the moment you leave an app, however long you were in it. */
    fun left() {
        inside?.let { Repo.seen(it, SteadyClock.now()) }
        inside = null
    }

    /** Called whenever a screen comes to the front, and every few seconds while it stays there. */
    fun check(context: Context, source: ComponentName) {
        val pkg = source.packageName
        val state = Repo.state.value
        if (pkg !in state.pauseApps) return
        // Blocked, so not a visit.
        if (state.locked && Repo.blocks(pkg)) { inside = null; return }
        val now = SteadyClock.now()
        if (state.waitsFor(pkg) && !visiting(pkg, now) && !inCall(context) && !Repo.isVoiceTyping(source)) {
            inside = null
            context.startActivity(Intent(context, PauseActivity::class.java).putExtra(PauseActivity.PACKAGE, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } else opened(pkg, now)
    }

    /** "time,app,what", such as "Not now". */
    fun note(context: Context, pkg: String, what: String) { runCatching { File(context.filesDir, Usage.PAUSES).appendText("${System.currentTimeMillis()},$pkg,$what\n") } }

    /** Saved, so that a restart of this app doesn't make you wait again. */
    fun opened(pkg: String, now: Long = SteadyClock.now()) { inside = pkg; Repo.seen(pkg, now) }

    /** Either way around, as the phone's clock can also be set back a little. */
    fun visiting(pkg: String, now: Long) = Repo.lastSeen(pkg)?.let { abs(now - it) < VISIT } == true

    /** A call through an app like WhatsApp, ringing or going on, must never have to wait. */
    fun inCall(context: Context) = context.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL
}

/** A quiet moment before an app opens. Then it's up to you: unlocked time is your own. */
class PauseActivity : ComponentActivity() {
    private var pkg by mutableStateOf("")
    private var idea by mutableStateOf<String?>(null)
    /** Goes up with each new visit, which starts the moment again. */
    private var visit by mutableIntStateOf(0)
    /** The moment is over, and nothing was chosen yet. */
    private var waited = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(intent, savedInstanceState?.getString(IDEA))
        setContent {
            LockTheme {
                val state by Repo.state.collectAsState()
                // The lock has its own screen for this app, and in the car it just opens.
                LaunchedEffect(state) { if (!state.waitsFor(pkg)) finish() }
                BackHandler { notNow() }
                val name = remember(pkg) { runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault("This app") }
                var left by rememberSaveable(visit) { mutableIntStateOf(MOMENT) }
                // Only while it can be seen: Compose stops its clock when the screen is off or covered.
                LaunchedEffect(visit) { while (left > 0) { withFrameNanos {}; delay(1_000); left-- }; waited = true }
                Moment(name, idea, idea in state.toDo, left, ::notNow) { Breather.note(this, pkg, "Opened"); Breather.opened(pkg); Breather.through = pkg; finish() }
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

    /** You waited for it, so leaving some other way, such as to answer a message, doesn't make you wait again. */
    override fun onStop() {
        super.onStop()
        if (waited) Repo.seen(pkg, SteadyClock.now())
        waited = false
    }

    private fun show(intent: Intent, before: String?) {
        waited = false
        pkg = intent.getStringExtra(PACKAGE).orEmpty()
        Breather.through = null
        idea = before ?: Repo.state.value.toDo.let { own -> ideas.next(own, own - Repo.ideasShown).also { if (it in own) Repo.ideasShown = Repo.ideasShown.intersect(own.toSet()) + it } }.also { Breather.note(this, pkg, "Shown") }
    }

    private fun notNow() {
        waited = false
        Breather.note(this, pkg, "Not now")
        goHome()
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
        private val ideas = Ideas()
    }
}

@Composable
private fun Moment(app: String, idea: String?, yours: Boolean, left: Int, onLeave: () -> Unit, onOpen: () -> Unit) {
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
            Text(if (yours) "Your idea:" else "How about this?", color = Muted, style = MaterialTheme.typography.bodyMedium)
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
