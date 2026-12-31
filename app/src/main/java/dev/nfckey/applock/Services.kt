package dev.nfckey.applock

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.admin.DeviceAdminReceiver
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** Covers a blocked app the moment it comes to the front, and keeps time for schedules. */
class BlockerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())

    /** The screen in front: its app, and its class within that app. */
    private var front: ComponentName? = null
    /** Whether [front] is the page of Settings that asks for a Wi-Fi password. */
    private var wifi = false
    private val path = Cover.WifiPath()

    /** While the phone is on: start and end locks on time, even inside an app that is already open. */
    private val clock = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 10_000)
            Trouble.guard("the clock") {
                Repo.tick()
                look()
            }
            // Apart, so that trouble with these never keeps the apps from being looked at.
            Trouble.guard("the clock") {
                Backup.stillHere(this@BlockerService)
                Usage.collectDaily(this@BlockerService)
            }
        }
    }

    private val auto = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = AndroidAuto.refresh(context)
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.removeCallbacks(clock)
            AndroidAuto.refresh(context)
            if (intent.action == Intent.ACTION_SCREEN_ON) handler.post(clock)
        }
    }

    private fun look() {
        if (!Repo.agreed) return
        if (front?.className == PauseActivity::class.java.name) Breather.through?.let { front = ComponentName(it, "") }
        front?.let { Cover.check(this, it, wifi = wifi) }
        clearOthers()
    }

    /**
     * A blocked app can also sit beside or above the one in front: in split screen, a pop-up window or a small
     * floating video. This asks each window only which app it belongs to, never what is in it.
     */
    private fun clearOthers() {
        if (!Repo.state.value.run { locked || limits.isNotEmpty() }) return
        val apps = runCatching { windows }.getOrNull().orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        apps.filter { it.isInPictureInPictureMode && Repo.blocksNamed(it.title?.toString()) }.forEach { it.root?.performAction(AccessibilityNodeInfo.ACTION_DISMISS) }
        val beside = apps.filter { !it.isInPictureInPictureMode }.mapNotNull { it.root?.packageName?.toString() }.find { it != front?.packageName && (Repo.blocks(it) || Limits.over(it)) } ?: return
        performGlobalAction(GLOBAL_ACTION_HOME) // Ends split screen, which would otherwise keep the app next to the cover.
        handler.postDelayed({ Trouble.guard("the cover") { Cover.show(this, beside) } }, 500)
    }

    override fun onServiceConnected() {
        running = true
        connected = this
        Trouble.note("App blocking started")
        Backup.blockerIsBack(this)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
        Cars.refresh(this)
        AndroidAuto.watch(this, auto)
        if (getSystemService(PowerManager::class.java).isInteractive) handler.post(clock)
    }

    override fun onDestroy() {
        super.onDestroy()
        running = false
        connected = null
        Trouble.note("App blocking stopped")
        Backup.checkSoon(this)
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screen) }
        runCatching { unregisterReceiver(auto) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Trouble.guard("app blocking") { notice(event) }

    private fun notice(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || !Repo.agreed) return
        // Android Auto shows apps on the car's screen as a second display. That one is never covered.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && event.displayId > Display.DEFAULT_DISPLAY) return
        val source = ComponentName(event.packageName?.toString() ?: return, event.className?.toString() ?: return)
        // Keyboards, pop-ups and chat bubbles also send this event; only a full screen changes what is in front.
        val fullScreen = runCatching { packageManager.getActivityInfo(source, 0) }.isSuccess
        if (fullScreen) {
            if (front?.packageName != source.packageName) Breather.left()
            front = source
            wifi = path.opens(source, event.windowId)
        }
        Repo.tick()
        if (fullScreen || !Repo.state.value.strict) Cover.check(this, source, fullScreen, wifi && source.packageName == front?.packageName)
    }

    override fun onInterrupt() {}

    companion object {
        /** Whether Android has this connected right now. It can be switched on in Settings and still not be. */
        @Volatile var running = false
            private set
        private var connected: BlockerService? = null

        /** For someone who switched it on in Android's settings and then says no. */
        fun turnOff() { connected?.disableSelf() }

        /** A lock can start while a blocked app is open, such as from the Quick Settings button. */
        fun recheck() { connected?.run { handler.post { Trouble.guard("app blocking") { look() } } } }
    }
}

/**
 * Puts notifications from blocked apps to sleep with Android's own snooze, and wakes them once their app opens again.
 * Android holds them all that time; this app only remembers which ones it hid: see [Hidden].
 */
class QuietService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onListenerConnected() {
        connected = this
        Trouble.guard("hiding notifications") { settle() }
    }

    override fun onListenerDisconnected() {
        connected = null
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Android refuses all of this for a moment when it is about to disconnect the service.
        Trouble.guard("hiding notifications") {
            Repo.tick()
            if (Repo.blocks(sbn.packageName) && sbn.isClearable) hide(sbn)
        }
    }

    private fun settle() {
        val shown = runCatching { activeNotifications }.getOrNull().orEmpty()
        shown.filter { Repo.blocks(it.packageName) && it.isClearable }.forEach(::hide)
        val asleep = runCatching { snoozedNotifications }.getOrNull().orEmpty().filter { Hidden.has(it) }
        val (blocked, back) = asleep.partition { Repo.blocks(it.packageName) }
        blocked.filter(Hidden::endsSoon).forEach(::sleep)
        if (back.isEmpty()) return
        // They already had their chance to buzz. Without this, a whole lock's worth would sound at once.
        requestListenerHints(HINT_HOST_DISABLE_NOTIFICATION_EFFECTS)
        main.removeCallbacksAndMessages(LOUD)
        main.postDelayed({ Trouble.guard("hiding notifications") { requestListenerHints(0) } }, LOUD, QUIET_FOR)
        // Android has no "wake up now" for apps like this one, but a new snooze replaces the old one.
        back.forEach { snoozeNotification(it.key, 1) }
        Hidden.woke(back)
    }

    private fun hide(sbn: StatusBarNotification) {
        if (forCar(sbn)) return
        Missed.hiding(this)
        Missed.add(sbn)
        sleep(sbn)
    }

    private fun sleep(sbn: StatusBarNotification) {
        Hidden.add(sbn)
        snoozeNotification(sbn.key, Hidden.LONGEST)
    }

    /** Android Auto reads messages aloud from their notifications, so during a drive those stay. */
    private fun forCar(sbn: StatusBarNotification) = ANDROID_AUTO in Repo.state.value.connected && sbn.notification.run {
        category == Notification.CATEGORY_MESSAGE || category == Notification.CATEGORY_CALL || extras.containsKey(Notification.EXTRA_MESSAGES)
    }

    companion object {
        private const val QUIET_FOR = 5_000L
        private const val LOUD = "loud"
        private var connected: QuietService? = null

        /** Hides what is blocked now, and brings back what no longer is. */
        fun sweep() { connected?.run { main.post { Trouble.guard("hiding notifications") { settle() } } } }
    }
}

class LockAdmin : DeviceAdminReceiver()

/** Android sends these whenever a Bluetooth device connects or drops, even if the app isn't running. */
class CarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val device = intent.bluetoothDevice() ?: return
        // The same car can hold a second, low-energy link that comes and goes on its own.
        if (intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO) == BluetoothDevice.TRANSPORT_LE) return
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> Repo.connect { it + device.address }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> Repo.connect { it - device.address }
        }
    }

    @Suppress("DEPRECATION") // The typed version needs Android 13; this app supports 12.
    private fun Intent.bluetoothDevice(): BluetoothDevice? = getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
}

/** Whether a Bluetooth device with this class and these service numbers is for listening. Watches aren't, and neither are car stereos. */
fun playsSound(kind: Int, services: List<String>) = when (kind and 0x1F00) {
    BluetoothClass.Device.Major.AUDIO_VIDEO -> kind !in NOT_FOR_LISTENING
    // Some newer earbuds and hearing aids don't say what they are, but do say that they play.
    BluetoothClass.Device.Major.MISC, BluetoothClass.Device.Major.UNCATEGORIZED -> services.any { it.lowercase() in PLAYS }
    else -> false
}

private val NOT_FOR_LISTENING = setOf(
    BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO,
    BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
    BluetoothClass.Device.AUDIO_VIDEO_MICROPHONE,
    BluetoothClass.Device.AUDIO_VIDEO_VCR,
    BluetoothClass.Device.AUDIO_VIDEO_VIDEO_CAMERA,
    BluetoothClass.Device.AUDIO_VIDEO_CAMCORDER,
    BluetoothClass.Device.AUDIO_VIDEO_VIDEO_CONFERENCING,
    BluetoothClass.Device.AUDIO_VIDEO_VIDEO_GAMING_TOY,
)
/** Music (A2DP), LE Audio, and hearing aids. */
private val PLAYS = setOf("110b", "184e", "1854", "fdf0")

object Cars {
    fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun adapter(context: Context) = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Devices paired with the phone. */
    fun paired(context: Context): List<Car> = try {
        if (!allowed(context)) emptyList()
        else adapter(context)?.bondedDevices.orEmpty().map { Car(it.address, it.name ?: it.address) }.sortedBy { it.name.lowercase() }
    } catch (_: SecurityException) { emptyList() }

    /** The paired ones that play sound, going by what they say they are. Cars that don't call themselves a car are in here too. */
    fun playing(context: Context): Set<String> = try {
        if (!allowed(context)) emptySet()
        else adapter(context)?.bondedDevices.orEmpty().filter { d -> playsSound(d.bluetoothClass?.deviceClass ?: 0, d.uuids.orEmpty().map { it.uuid.toString().substring(4, 8) }) }.map { it.address }.toSet()
    } catch (_: SecurityException) { emptySet() }

    /** After a restart the car may have connected before this app was running, so ask who is connected now. */
    fun refresh(context: Context) {
        if (!allowed(context)) return
        val adapter = adapter(context) ?: return
        if (!adapter.isEnabled) return Repo.connect { it intersect setOf(ANDROID_AUTO) }
        val found = mutableSetOf<String>()
        val waiting = mutableSetOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
        waiting.toList().forEach { profile ->
            adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    try { found += proxy.connectedDevices.map { it.address } } catch (_: SecurityException) {}
                    adapter.closeProfileProxy(p, proxy)
                    waiting -= p
                    if (waiting.isEmpty()) Repo.connect { found + (it intersect setOf(ANDROID_AUTO)) }
                }

                override fun onServiceDisconnected(p: Int) {}
            }, profile)
        }
    }
}
