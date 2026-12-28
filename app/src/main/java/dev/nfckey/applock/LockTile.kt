package dev.nfckey.applock

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** The Quick Settings button. It locks, but only a key unlocks. Holding it opens the modes: see MainActivity. */
class LockTile : TileService() {
    override fun onTileAdded() { Repo.tileAdded = true }
    override fun onTileRemoved() { Repo.tileAdded = false }

    override fun onStartListening() {
        Repo.tick()
        show()
    }

    override fun onClick() {
        val state = Repo.state.value
        // Straight to the camera, to spare whoever walked to their code a few taps. It shows nothing that unlocks.
        if (state.locked) return if (state.keys.any { it.printed }) open(MainActivity.scanNow(this), 3) else open(false)
        when (Repo.lockNow()) { Tap.LOCKED -> show(); Tap.PICK_MODE -> open(true); else -> open(false) }
    }

    private fun show() = qsTile?.run {
        val s = Repo.state.value
        val (modes, until) = s.byHand(SteadyClock.now(), Repo.zone())
        val names = if (until != null || modes.size < 2) modes.joinToString(" and ") { it.name } else LOCK_NOW
        state = if (s.locked) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val none = if (s.onlyDevices) "Add a mode" else "No mode yet"
        subtitle = if (s.locked) "Locked" else names.ifEmpty { none }
        contentDescription = if (s.locked) "$label, locked" else "$label, unlocked. ${names.ifEmpty { none }}"
        updateTile()
    }

    private fun open(pick: Boolean) = open(MainActivity.open(this, pick), if (pick) 2 else 1)

    @SuppressLint("StartActivityAndCollapseDeprecated") // The replacement needs Android 14.
    private fun open(app: Intent, code: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startActivityAndCollapse(PendingIntent.getActivity(this, code, app, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(app)
    }

    companion object {
        fun refresh(context: Context) { runCatching { requestListeningState(context, ComponentName(context, LockTile::class.java)) } }

        /** Whether Android can add it for you. */
        val canAdd get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        /** Android's own question, on 13 and later. False if this phone can't ask. */
        fun add(context: Context, onDone: () -> Unit): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
            context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(context, LockTile::class.java), BuildConfig.APP_NAME, Icon.createWithResource(context, R.drawable.ic_mono), context.mainExecutor,
            ) { result ->
                if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) Repo.tileAdded = true
                onDone()
            }
            return true
        }
    }
}
