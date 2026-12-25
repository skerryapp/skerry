package dev.nfckey.applock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.net.Uri
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

/** Android Auto tells any app that asks whether it is running on a car's screen, by cable or wirelessly. No permission is needed. */
object AndroidAuto {
    const val PACKAGE = "com.google.android.projection.gearhead"
    private val STATE = Uri.parse("content://androidx.car.app.connection")
    private const val COLUMN = "CarConnectionState"
    private const val CHANGED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
    private const val ON_CAR_SCREEN = 2

    fun watch(context: Context, receiver: BroadcastReceiver) {
        ContextCompat.registerReceiver(context, receiver, IntentFilter(CHANGED), ContextCompat.RECEIVER_EXPORTED)
        refresh(context)
    }

    fun refresh(context: Context) {
        thread {
            val on = runCatching {
                context.contentResolver.query(STATE, arrayOf(COLUMN), null, null, null)?.use { c ->
                    val column = c.getColumnIndex(COLUMN)
                    column >= 0 && c.moveToNext() && c.getInt(column) == ON_CAR_SCREEN
                }
            }.getOrNull() == true
            if (on != ANDROID_AUTO in Repo.state.value.connected) Repo.connect { if (on) it + ANDROID_AUTO else it - ANDROID_AUTO }
        }
    }
}
