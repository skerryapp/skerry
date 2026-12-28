package dev.nfckey.applock

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

const val QR = "Printed QR code"

/** Makes a code, or shows one again. It counts only once the printed one has been scanned, so nobody is locked out by a code that never left the printer. */
@Composable
fun QrPage(a: MainActivity, state: State) = Page(
    QR, "Print a code, put it somewhere you have to walk to, and scan it to lock or unlock your phone. It works like a tag, and without a connection.",
) {
    var code by remember(a.refresh, a.codeId) { mutableStateOf(a.codeOnPage()) }
    var naming by remember { mutableStateOf(false) }
    val done = state.keys.find { it.id == a.codeId }
    val mine = state.keys.count { it.printed }
    a.message?.let { Text(it, color = Accent) }
    code?.takeIf { !state.locked }?.let { text ->
        HideFromRecents(a)
        Heading(done?.name ?: Repo.codeName)
        Image(remember(text) { QrCode.picture(text, 720).asImageBitmap() }, "Your code", Modifier.width(200.dp).clip(RoundedCornerShape(14.dp)).align(Alignment.CenterHorizontally))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({ a.printCode(text) }) { Text("Print") }
            OutlinedButton({ a.message = null; a.saveCode() }) { Text("Save as a picture") }
        }
        Card("No printer?", "Send the code to your computer, such as in an email to yourself. Open it there and scan it from that screen. A computer you have to walk to works best.", "Send to a computer", { a.sendCode(text) })
        if (done != null) Text("This code locks and unlocks your phone. $SCAN_HOW If you lose it, print or send it again here. During a lock you can't open this page.", color = Muted)
        else {
            Text("Your code works once you've scanned it, from the paper or the computer. You'll find it in the Settings tab, under \"$TAGS\", also to print or send it again later.", color = Muted)
            val due = remember(a.refresh) { state.waitingFor(a.codeKey(text), SteadyClock.now(), Repo.zone()).joinToString(", ") { it.label } }
            if (due.isNotEmpty()) Card("On right now: $due", "Once you've scanned the code, your phone locks. Scan it again to unlock it early.")
            Button(a::scan, Modifier.fillMaxWidth()) { Text("Scan to finish") }
            OutlinedButton(a::finishLater, Modifier.fillMaxWidth()) { Text("Save and finish later") }
            TextButton({ Repo.newCode = null; a.message = null; code = null }) { Text("Throw this code away") }
        }
    } ?: run {
        Button({ a.message = null; naming = true }) { Text(if (mine == 0) "Make a code" else "Make another code") }
    }
    Card("Don't keep a photo of it", "A photo of the code unlocks your phone just as well. So don't keep a picture of it on your phone, or you'll carry the way out in your pocket. If you sent it to your computer, delete it from your phone once you've scanned it, also from the message.")
    if (naming) Window("Name your code", "Where will you keep it? You can change the name later.", { naming = false }) {
        var name by remember { mutableStateOf("") }
        OutlinedTextField(name, { name = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        FlowRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (KEPT - state.keys.map { it.name }.toSet()).forEach { FilterChip(name == it, { name = it }, { Text(it) }) }
        }
        Button({ naming = false; Repo.codeName = name.trim(); code = QrCode.make().also { Repo.newCode = it } }, Modifier.fillMaxWidth(), enabled = name.isNotBlank()) { Text("Make the code") }
    }
}

/** The list of recent apps keeps a picture of the last page, also during a lock. */
@Composable
private fun HideFromRecents(a: MainActivity) = DisposableEffect(Unit) {
    fun hide(yes: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) a.setRecentsScreenshotEnabled(!yes)
        else if (yes) a.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    hide(true)
    onDispose { hide(false) }
}

/** Under Tags, from the moment it's made, so it's never lost. */
@Composable
fun UnfinishedCode(a: MainActivity) {
    var code by remember(a.refresh) { mutableStateOf(Repo.newCode) }
    if (code == null) return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).clickable { a.openCode() }.padding(18.dp)) {
        Text(Repo.codeName)
        Text("Not finished yet. It works once you've scanned it.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        Row {
            TextButton({ a.openCode() }) { Text("Finish") }
            TextButton({ Repo.newCode = null; a.message = null; code = null }) { Text("Remove") }
        }
    }
}

/** The new code in the setup: print it, then scan it. It stays the same one until it's scanned, also when you come back days later. */
@Composable
fun SetupCode(a: MainActivity, step: Step, code: String, onBack: () -> Unit) = SetupPage(step, "Print it, then scan it", "Your code works once you've scanned it, from the paper or from a computer screen.", onBack, "Now scan it", { a.scan(true) }) {
    HideFromRecents(a)
    a.message?.let { Text(it, color = Accent) }
    Image(remember(code) { QrCode.picture(code, 720).asImageBitmap() }, "Your code", Modifier.width(180.dp).clip(RoundedCornerShape(14.dp)).align(Alignment.CenterHorizontally))
    Button({ a.printCode(code) }, Modifier.fillMaxWidth()) { Text("Print") }
    OutlinedButton({ a.sendCode(code) }, Modifier.fillMaxWidth()) { Text("No printer? Send to a computer") }
    Text("Delete it from your phone once you've scanned it, also from the message. A picture of it unlocks your phone just as well.", color = Muted, style = MaterialTheme.typography.bodyMedium)
}

/** How long the camera looks for a new code before it offers help. */
private const val HELP_AFTER = 15_000L

@Composable
private fun ScanHelp(a: MainActivity) {
    val late by produceState(false) { delay(HELP_AFTER); value = true }
    val code = remember { Repo.newCode }
    if (!late || code == null) return
    Text("Not working? Use more light, hold it flatter, or turn up the computer's screen.", color = Muted, textAlign = TextAlign.Center)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        OutlinedButton({ a.printCode(code) }) { Text("Print again") }
        OutlinedButton({ a.sendCode(code) }) { Text("Send to a computer") }
        if (a.hasNfc) OutlinedButton({ a.place = Repo.codeName; a.startPairing() }) { Text("Use a tag instead") }
    }
}

@Composable
fun Scan(a: MainActivity) = Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    val allowed = remember(a.refresh) { a.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    LaunchedEffect(allowed) { if (!allowed && !a.cameraDenied) a.allowCamera() }
    Text(if (a.scanNew) "Now scan it" else "Point your camera at your code", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (allowed) Camera(a, Modifier.weight(1f).aspectRatio(3f / 4f).clip(RoundedCornerShape(18.dp)))
    else Card("${BuildConfig.APP_NAME} needs the camera for this", "It only looks for the code. No picture is kept, and nothing leaves your phone.", "Allow the camera", a::allowCamera, "App info".takeIf { a.cameraDenied && !Repo.state.value.locked }, a::openAppInfo)
    a.message.orEmpty().let { if (it.isNotEmpty() || !Repo.guide) Text(it, color = Accent, textAlign = TextAlign.Center) }
    if (Repo.guide && a.scanNew && allowed) ScanHelp(a)
}

@Composable
private fun Camera(a: MainActivity, modifier: Modifier) {
    val eye = remember { Eye(a, a::onCode) { a.message = "The camera didn't start. Close other apps that use it, and try again." } }
    DisposableEffect(Unit) {
        // The picture comes in upright only when the phone is held that way.
        val before = a.requestedOrientation
        a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        a.closeCamera = eye::close
        onDispose { eye.close(); a.closeCamera = null; a.requestedOrientation = before }
    }
    AndroidView({ TextureView(it).apply { surfaceTextureListener = eye } }, modifier)
}

/** The back camera, looking for a QR code. Pictures are read in memory and dropped at once. */
private class Eye(private val context: Context, private val onCode: (String) -> Unit, private val onFail: () -> Unit) : TextureView.SurfaceTextureListener {
    private val main = Handler(context.mainLooper)
    private val thread = HandlerThread("camera").apply { start() }
    private val work = Handler(thread.looper)
    private var camera: CameraDevice? = null
    private var reader: ImageReader? = null
    @Volatile private var closed = false

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        texture.setDefaultBufferSize(WIDE, HIGH)
        if (!closed) runCatching { open(Surface(texture)) }.onFailure { onFail() }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { close(); return true }

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        work.post { camera?.close(); reader?.close(); thread.quitSafely() }
    }

    @SuppressLint("MissingPermission") // [Scan] shows this only once it's allowed.
    private fun open(screen: Surface) {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.first { manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK }
        val pictures = ImageReader.newInstance(WIDE, HIGH, ImageFormat.YUV_420_888, 2).also { reader = it }
        pictures.setOnImageAvailableListener({ r ->
            val picture = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            // The first plane is the picture in gray, which is all a code needs.
            val plane = picture.planes[0]
            val gray = ByteArray(WIDE * HIGH)
            for (y in 0 until HIGH) { plane.buffer.position(y * plane.rowStride); plane.buffer.get(gray, y * WIDE, WIDE) }
            picture.close()
            QrCode.read(gray, WIDE, HIGH)?.let { text -> main.post { if (!closed) onCode(text) } }
        }, work)
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(device: CameraDevice) {
                camera = device
                if (closed) return device.close()
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(screen); addTarget(pictures.surface)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                }.build()
                device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(screen), OutputConfiguration(pictures.surface)), { work.post(it) }, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) { runCatching { session.setRepeatingRequest(request, null, work) }.onFailure { fail() } }
                    override fun onConfigureFailed(session: CameraCaptureSession) = fail()
                }))
            }
            override fun onDisconnected(device: CameraDevice) = device.close()
            override fun onError(device: CameraDevice, error: Int) { device.close(); fail() }
        }, work)
    }

    private fun fail() { main.post { if (!closed) onFail() } }

    private companion object {
        // Every camera that Android allows can do this size. It's 4 by 3, like the picture on the screen.
        const val WIDE = 640
        const val HIGH = 480
    }
}
