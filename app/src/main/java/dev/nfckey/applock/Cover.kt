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

    /**
     * Some phones, such as Samsung's, ask for the password on a page that has the same name as nearly every other page in
     * Settings. So that one is only let through if it opened right from a Wi-Fi page, and nothing opened from it is.
     * [id] is Android's number for its window.
     */
    class WifiPath {
        private var before: ComponentName? = null
        private var page: Int? = null

        /** Whether [source] may stay. Call it for every full screen, in order. */
        fun opens(source: ComponentName, id: Int): Boolean {
            val from = before
            before = source
            if (!isSettings(source)) { page = null; return true }
            if (!source.className.endsWith(".SubSettings")) { page = null; return false }
            if (from != null && from.packageName == source.packageName && from.className.contains("Wifi", true)) page = id
            return page == id
        }
    }

    /** Covers [source] if it is blocked. [fullScreen] is false for pop-ups, which never count as the home screen. */
    fun check(context: Context, source: ComponentName, fullScreen: Boolean = true, /** From [WifiPath]. */ wifi: Boolean = false) {
        val state = Repo.state.value
        if (fullScreen) Limits.seen(context, source.packageName)
        // A lock has its own screen, and comes first.
        if (fullScreen && Limits.over(source.packageName) && !Repo.blocks(source.packageName) && !Breather.inCall(context) && !Repo.isVoiceTyping(source)) return show(context, source.packageName)
        if (fullScreen) Breather.check(context, source)
        if (!state.locked || Repo.isVoiceTyping(source)) return
        if (Repo.blocks(source.packageName) || !wifi && isSettings(source) && Repo.firm()) {
            // Its name helps when something that should open doesn't. It's a page of the phone's own, never an app of yours.
            if (isSettings(source)) noteOnce(source.className)
            show(context, source.packageName)
        } else if (fullScreen && state.island && Repo.isHome(source)) context.startActivity(Intent(context, IslandActivity::class.java).addFlags(FLAGS))
    }

    private var noted: String? = null
    private fun noteOnce(page: String) { if (page != noted) { noted = page; Trouble.note("Closed a page of Settings: $page") } }

    fun show(context: Context, pkg: String) = context.startActivity(
        Intent(context, BlockedActivity::class.java).putExtra(BlockedActivity.PACKAGE, pkg).putExtra(BlockedActivity.LIMIT, !Repo.blocks(pkg) && Limits.over(pkg)).addFlags(FLAGS)
    )

    private const val FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
}
