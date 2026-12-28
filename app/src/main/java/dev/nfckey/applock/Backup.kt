package dev.nfckey.applock

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/** Notices when the main blocker isn't running, says so, and has [BackupService] take over. */
object Backup {
    private const val CHANNEL = "warnings"
    const val NOTE = 1
    const val SETTLE = 5_000L
    private val main = Handler(Looper.getMainLooper())

    /** The backup needs to see which app is open, and to open a screen over it. */
    fun ready(context: Context) = Usage.allowed(context) && Settings.canDrawOverlays(context)

    /** Looks again every 15 minutes or so, in case Android has closed this app altogether. */
    fun schedule(context: Context) = context.getSystemService(AlarmManager::class.java).setInexactRepeating(
        AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES, AlarmManager.INTERVAL_FIFTEEN_MINUTES,
        PendingIntent.getBroadcast(context, 0, Intent(context, WatchReceiver::class.java), PendingIntent.FLAG_IMMUTABLE),
    )

    private var armedAt = 0L

    /**
     * During a lock, asks Android to start this app again in about a minute, and keeps putting that off for as long as it runs.
     * So it only ever happens after the app was closed, such as with "Stop" in Android's list of active apps.
     */
    fun stillHere(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (!Repo.state.value.active || armedAt != 0L && now - armedAt < WAKE / 2) return
        armedAt = now
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.ELAPSED_REALTIME, now + WAKE, PendingIntent.getBroadcast(context, 1, Intent(context, WatchReceiver::class.java), PendingIntent.FLAG_IMMUTABLE))
    }
    private const val WAKE = 45_000L

    /** Waits a moment first, because Android needs one to connect the main blocker. */
    fun checkSoon(context: Context, then: () -> Unit = {}) {
        main.postDelayed({ Trouble.guard("the check") { check(context.applicationContext) }; then() }, SETTLE)
    }

    /** Only for when the main blocker should be running and isn't. Called again and again, so it does nothing if the backup is on already. */
    fun check(context: Context) {
        stillHere(context)
        if (BlockerService.running) return blockerIsBack(context)
        if (BackupService.running) return
        Repo.tick()
        val state = Repo.state.value
        if (state.keys.isEmpty() || !(state.active || state.schedules.isNotEmpty() || state.cars.isNotEmpty())) return
        if (state.active && ready(context)) return start(context)
        // Once is enough: swiping the warning away shouldn't bring it back every 15 minutes.
        if (Repo.warned) return
        Repo.warned = true
        context.getSystemService(NotificationManager::class.java).notify(NOTE, note(context, backup = false))
    }

    fun blockerIsBack(context: Context) {
        Repo.warned = false
        // Never through Android: a service that is stopped just before it gets going counts as a crash.
        BackupService.stop()
        context.getSystemService(NotificationManager::class.java).cancel(NOTE)
    }

    fun note(context: Context, backup: Boolean): Notification {
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Warnings", NotificationManager.IMPORTANCE_HIGH))
        val text = if (backup) "The backup is blocking your apps for now. Unlock with your tag, then tap here to switch the main one back on."
            else "Your apps won't be blocked until you switch it back on. Tap to fix it."
        return Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_mono)
            .setContentTitle("App blocking has stopped").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setOnlyAlertOnce(true).setAutoCancel(!backup).build()
    }

    /** From Android 15 an app in the background may only start this while it has something on the screen, so say for a moment what is going on. */
    private fun start(context: Context) {
        val service = Intent(context, BackupService::class.java)
        if (runCatching { context.startForegroundService(service) }.isSuccess) return
        val windows = context.getSystemService(WindowManager::class.java)
        val note = object : TextView(context) {
            override fun onWindowVisibilityChanged(visibility: Int) {
                super.onWindowVisibilityChanged(visibility)
                if (visibility == VISIBLE) postDelayed({
                    runCatching { context.startForegroundService(service) }
                    postDelayed({ runCatching { windows.removeView(this) } }, 3_000)
                }, 300)
            }
        }
        val space = (16 * context.resources.displayMetrics.density).toInt()
        note.text = "${BuildConfig.APP_NAME}: the backup takes over"
        note.setTextColor(context.getColor(R.color.paper))
        note.setBackgroundColor(context.getColor(R.color.ink))
        note.setPadding(space, space, space, space)
        runCatching {
            windows.addView(note, WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP })
        }
    }
}

/** Stands in for [BlockerService] during a lock, by asking Android every second which app is open. */
class BackupService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var front: ComponentName? = null
    private var seen = 0L

    private val watch = object : Runnable {
        override fun run() {
            val lit = getSystemService(PowerManager::class.java).isInteractive
            handler.postDelayed(this, if (lit) 1_000 else 5_000)
            Trouble.guard("the backup") {
                Repo.tick()
                if (BlockerService.running) return Backup.blockerIsBack(this@BackupService)
                if (!Repo.state.value.active) return stop()
                Backup.stillHere(this@BackupService)
                if (lit) {
                    look()
                    front?.let { Cover.check(this@BackupService, it) }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val note = Backup.note(this, backup = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startForeground(Backup.NOTE, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Backup.NOTE, note)
        if (current == null) Trouble.note("The backup took over")
        current = this
        handler.removeCallbacks(watch)
        handler.post(watch)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (current == this) current = null
        Trouble.note("The backup ended")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** These events are stamped with the phone's own clock. If that is set back, start over. */
    private fun look() {
        val now = System.currentTimeMillis()
        if (seen == 0L || seen > now) seen = now - 60 * 60_000L
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(seen, now) ?: return
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) {
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) front = ComponentName(e.packageName, e.className)
        }
        // Events can be written down a little late.
        seen = now - 3_000
    }

    companion object {
        private var current: BackupService? = null

        /** Whether it is really blocking right now, and not only allowed to. */
        val running get() = current != null

        fun stop() { current?.run { handler.removeCallbacksAndMessages(null); stopSelf() } }
    }
}

/** Runs after a restart, after an update of this app, and on the timer. */
class WatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        // After a restart, and in case a hidden notification is still waiting.
        Backup.checkSoon(context) { QuietService.sweep(); result.finish() }
    }
}
