package dev.nfckey.applock

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Decides what goes over the screen in front. Shared by the main blocker and the backup. */
object Cover {
    /** Everywhere this app could be switched off, on Android and on Samsung (accessibility, device care). */
    val SETTINGS = setOf("com.android.settings", "com.samsung.accessibility", "com.samsung.android.lool", "com.samsung.android.sm")

    /** Panels are the small pop-up sheets, needed to turn NFC back on. FallbackHome is a blank screen shown while starting up. */
    fun isSettings(source: ComponentName) = source.packageName in SETTINGS &&
        !source.className.contains("Panel") && !source.className.contains("FallbackHome")

    /** Covers [source] if it is blocked. [fullScreen] is false for pop-ups, which never count as the home screen. */
    fun check(context: Context, source: ComponentName, fullScreen: Boolean = true) {
        val state = Repo.state.value
        if (fullScreen) Breather.check(context, source)
        if (!state.locked || Repo.isVoiceTyping(source)) return
        if (Repo.blocks(source.packageName) || isSettings(source) && Repo.firm()) show(context, source.packageName)
        else if (fullScreen && state.island && Repo.isHome(source)) context.startActivity(Intent(context, IslandActivity::class.java).addFlags(FLAGS))
    }

    fun show(context: Context, pkg: String) = context.startActivity(
        Intent(context, BlockedActivity::class.java).putExtra(BlockedActivity.PACKAGE, pkg).addFlags(FLAGS)
    )

    private const val FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
}
