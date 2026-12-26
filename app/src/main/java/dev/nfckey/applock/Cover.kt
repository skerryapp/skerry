package dev.nfckey.applock

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Decides what goes over the screen in front. Shared by the main blocker and the backup. */
object Cover {
    /** Everywhere this app could be switched off, on Android and on Samsung (accessibility, device care). */
    val SETTINGS = setOf("com.android.settings", "com.samsung.accessibility", "com.samsung.android.lool", "com.samsung.android.sm")

    /**
     * Panels are the small pop-up sheets, needed to turn NFC back on. FallbackHome is a blank screen shown while starting up.
     * The Wi-Fi pages stay open too, to join a network: nothing can be switched off there, and whatever they lead to has a name of its own.
     */
    fun isSettings(source: ComponentName) = source.packageName in SETTINGS && OPEN.none { source.className.contains(it, true) }

    /** The last two are Android's page with Wi-Fi and mobile networks together, and its question whether to save a network an app offers. */
    private val OPEN = listOf("Panel", "FallbackHome", "Wifi", "NetworkProviderSettings", "AddAppNetworks")

    /** Covers [source] if it is blocked. [fullScreen] is false for pop-ups, which never count as the home screen. */
    fun check(context: Context, source: ComponentName, fullScreen: Boolean = true) {
        val state = Repo.state.value
        if (fullScreen) Limits.seen(context, source.packageName)
        // A lock has its own screen, and comes first.
        if (fullScreen && Limits.over(source.packageName) && !Repo.blocks(source.packageName) && !Breather.inCall(context) && !Repo.isVoiceTyping(source)) return show(context, source.packageName)
        if (fullScreen) Breather.check(context, source)
        if (!state.locked || Repo.isVoiceTyping(source)) return
        if (Repo.blocks(source.packageName) || isSettings(source) && Repo.firm()) show(context, source.packageName)
        else if (fullScreen && state.island && Repo.isHome(source)) context.startActivity(Intent(context, IslandActivity::class.java).addFlags(FLAGS))
    }

    fun show(context: Context, pkg: String) = context.startActivity(
        Intent(context, BlockedActivity::class.java).putExtra(BlockedActivity.PACKAGE, pkg).putExtra(BlockedActivity.LIMIT, !Repo.blocks(pkg) && Limits.over(pkg)).addFlags(FLAGS)
    )

    private const val FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
}
