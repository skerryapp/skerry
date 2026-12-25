package dev.nfckey.applock

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

const val ISLAND = "Island home screen"

/** Sits over the home screen while locked: the time and the apps you allowed, nothing else. The home app itself is not touched. */
class IslandActivity : NfcActivity() {
    private var unlocked by mutableStateOf(false)
    private var note by mutableStateOf<String?>(null)
    /** The list behind "Show all apps". Going home closes it. */
    private var all by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LockTheme {
                val state by Repo.state.collectAsState()
                LaunchedEffect(state.island) { if (state.island) unlocked = false else if (!unlocked) finish() }
                BackHandler { if (unlocked) finish() else all = false }
                val pause = state.pause
                if (unlocked && pause != null) Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center) {
                    RelockChoice(state) { finish() }
                }
                else Island(note, state, all, { all = it }, ::open)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        note = null
        unlocked = false
        all = false
    }

    override fun onResume() {
        super.onResume()
        Repo.tick()
        if (!Repo.state.value.island && !unlocked) finish()
    }

    override fun onTag(tag: ScannedTag) {
        when (toggle(tag)) {
            Tap.UNLOCKED -> unlocked = true
            Tap.LOCKED -> unlocked = false
            // What was on hold ended meanwhile, so this is a new lock.
            Tap.PICK_MODE -> { startActivity(MainActivity.open(this, true)); finish() }
            Tap.UNKNOWN_KEY -> note = "That tag isn't one of yours."
            else -> {}
        }
    }

    private fun open(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let(::startActivity)
    }
}

@Composable
private fun Island(note: String?, state: State, all: Boolean, onAll: (Boolean) -> Unit, onOpen: (String) -> Unit) {
    val pm = LocalContext.current.packageManager
    val now by produceState(LocalDateTime.now()) { while (true) { value = LocalDateTime.now(); delay(1_000) } }
    fun named(apps: List<String>) = apps.map { it to pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() }.sortedBy { it.second.lowercase() }
    // Read again at every change, as the car, headphones or another mode can come while this is open.
    val apps by produceState(emptyList<Pair<String, String>>(), state) { value = withContext(Dispatchers.IO) { named(Repo.openApps()) } }
    val always by produceState(emptyList<Pair<String, String>>(), state) { value = withContext(Dispatchers.IO) { named(Repo.alwaysOnApps()) } }
    var open by remember { mutableStateOf(false) }
    if (all) return AllApps((apps + always).sortedBy { it.second.lowercase() }, { onAll(false) }, onOpen)
    val phone = remember { Repo.phoneApp() }
    // How tall the top part is, once it has been drawn: the line about the lock can take two lines.
    var top by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val under = WindowInsets.safeDrawing.getBottom(density)
    val row = with(density) { MaterialTheme.typography.titleLarge.lineHeight.toPx() + 28.dp.toPx() }
    Waves(Modifier.fillMaxSize())
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val room = constraints.maxHeight + under - with(density) { (SEA + 7.dp).toPx() } - top
        val many = apps.size > 2 && (apps.size + if (always.isEmpty()) 0 else 1) * row > room
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 32.dp)) {
            item {
                Column(Modifier.onSizeChanged { top = it.height }) {
                    Spacer(Modifier.height(64.dp))
                    Text(clock(now.hour * 60 + now.minute), fontSize = 64.sp, lineHeight = 72.sp, fontWeight = FontWeight.Light)
                    Text(now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)), color = Muted)
                    Text(note ?: state.lockLine.wholeTimes(), Modifier.padding(top = 8.dp), color = Accent)
                    if (state.hideaway) Text("Enjoy the quiet. Calls still come through.", Modifier.padding(top = 4.dp), color = Muted)
                    Spacer(Modifier.height(32.dp))
                }
            }
            if (top > 0) items(if (many) apps.filter { it.first == phone } else apps, key = { it.first }) { (pkg, label) ->
                Text(label, Modifier.fillMaxWidth().clickable { onOpen(pkg) }.padding(vertical = 14.dp), style = MaterialTheme.typography.titleLarge)
            }
            if (top > 0 && always.isNotEmpty()) item {
                Text(
                    "Always On ${if (open) "▴" else "▾"}",
                    Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Show the apps") { open = !open }.padding(vertical = 14.dp),
                    color = Muted, style = MaterialTheme.typography.titleLarge,
                )
            }
            if (open) items(always, key = { "on:${it.first}" }) { (pkg, label) ->
                Text(label, Modifier.fillMaxWidth().clickable { onOpen(pkg) }.padding(start = 20.dp, top = 12.dp, bottom = 12.dp), style = MaterialTheme.typography.titleMedium)
            }
            if (many) item { Text("Show all apps", Modifier.fillMaxWidth().clickable { onAll(true) }.padding(vertical = 14.dp), color = Muted, style = MaterialTheme.typography.titleLarge) }
            item { Spacer(Modifier.height(SEA + 64.dp)) }
        }
    }
}

/** Every app that opens during this lock, for modes that allow many. */
@Composable
private fun AllApps(apps: List<Pair<String, String>>, onBack: () -> Unit, onOpen: (String) -> Unit) = LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 32.dp)) {
    item { BackArrow(onBack, Modifier.offset(x = (-20).dp)); Text("Open during this lock", Modifier.padding(top = 8.dp, bottom = 16.dp), color = Accent) }
    items(apps, key = { it.first }) { (pkg, label) ->
        Text(label, Modifier.fillMaxWidth().clickable { onOpen(pkg) }.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
    }
    item { Spacer(Modifier.height(32.dp)) }
}

/** A small picture of the island for the guided setup. */
@Composable
fun IslandPreview() = Box(Modifier.fillMaxWidth().height(236.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, Panel, RoundedCornerShape(18.dp)).clearAndSetSemantics {}) {
    Waves(Modifier.fillMaxSize())
    Column(Modifier.padding(20.dp)) {
        Text(clock(21 * 60), fontSize = 32.sp, fontWeight = FontWeight.Light)
        listOf("Calendar", "Phone").forEach { Text(it, Modifier.padding(top = 6.dp)) }
    }
}

val SEA = 120.dp

/** The sea along the bottom. It never moves. */
@Composable
fun Waves(modifier: Modifier) {
    val sea = colorResource(R.color.icon_sea)
    val deep = colorResource(R.color.icon_deep)
    val rock = colorResource(R.color.paper)
    val sky = colorResource(R.color.ink)
    Canvas(modifier) {
        fun wave(top: Dp, shift: Float, color: Color) {
            val half = size.width / 3
            val y = size.height - top.toPx()
            val rise = 14.dp.toPx()
            val path = Path().apply {
                var x = -half * (1 + shift)
                var up = true
                moveTo(x, y)
                while (x < size.width) {
                    quadraticTo(x + half / 2, if (up) y - rise else y + rise, x + half, y)
                    x += half
                    up = !up
                }
                lineTo(x, size.height); lineTo(-half * 2, size.height); close()
            }
            drawPath(path, color)
        }
        // The phone from the icon, standing in the water.
        val phone = Size(52.dp.toPx(), 110.dp.toPx())
        val corner = Offset(size.width - 100.dp.toPx(), size.height - SEA.toPx() - 46.dp.toPx())
        rotate(12f, corner + Offset(phone.width / 2, phone.height / 2)) {
            drawRoundRect(rock, corner, phone, CornerRadius(12.dp.toPx()))
            drawRoundRect(sky, corner + Offset(18.dp.toPx(), 8.dp.toPx()), Size(16.dp.toPx(), 5.dp.toPx()), CornerRadius(2.5.dp.toPx()))
        }
        wave(SEA - 14.dp, 0f, sea)
        wave(SEA / 2, 0.5f, deep)
    }
}
