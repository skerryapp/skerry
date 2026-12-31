package dev.nfckey.applock

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay

/**
 * Takes the colors away from the whole phone while a mode with it is on. Android 15 and later let an app do that through a Do Not
 * Disturb rule of its own. This one lets every call, alarm and notification through: it only changes the screen.
 */
object Gray {
    /** Through Android. Samsung phones take the rule, but stay in color, so those go through [Samsung]. */
    val possible @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.VANILLA_ICE_CREAM) get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && !Samsung.phone

    fun allowed(context: Context) = manager(context).isNotificationPolicyAccessGranted

    fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    /** The last thing Android was told, since this is called often. Null when that didn't work, or after a restart. */
    private var now: Boolean? = null

    fun set(context: Context, on: Boolean) {
        if (now == on) return
        if (Samsung.phone) { now = on.takeIf { Samsung.run(context, Samsung.Effect.GRAY, on) }; return }
        if (!possible) return
        // Never used, so there is nothing to switch off.
        if (!on && rule(context, ABOUT) == null) { now = false; return }
        if (!allowed(context)) return
        now = runCatching { apply(context, ABOUT, "${BuildConfig.APP_NAME}: Colors", "Black and white during a mode", ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build(), on); on }.getOrNull()
    }

    /** Asks again next time, once a routine was saved or deleted in Samsung's app. */
    fun again() { now = null }

    /** Switched off for good, so it also leaves Android's own list. */
    fun forget(context: Context) {
        rule(context, ABOUT)?.let { runCatching { manager(context).removeAutomaticZenRule(it) } }
        now = false
    }

    private const val ABOUT = "gray"
    fun about(context: Context, what: String): Uri = Uri.parse("condition://${context.packageName}/$what")

    /** Android's name for the rule of this app that is about [what]. [Night] and [Dark] have one too. */
    fun rule(context: Context, what: String) = runCatching { manager(context).automaticZenRules.entries.find { it.value.conditionId == about(context, what) }?.key }.getOrNull()

    fun tell(context: Context, id: String, what: String, on: Boolean) =
        manager(context).setAutomaticZenRuleState(id, Condition(about(context, what), BuildConfig.APP_NAME, if (on) Condition.STATE_TRUE else Condition.STATE_FALSE))

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun apply(context: Context, what: String, name: String, why: String, effects: ZenDeviceEffects, on: Boolean) {
        val id = rule(context, what) ?: manager(context).addAutomaticZenRule(
            AutomaticZenRule.Builder(name, about(context, what))
                .setConfigurationActivity(ComponentName(context, MainActivity::class.java))
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                .setDeviceEffects(effects)
                .setTriggerDescription(why)
                .setIconResId(R.drawable.ic_mono)
                .setManualInvocationAllowed(false)
                .build(),
        )
        tell(context, id, what, on)
    }

    fun openAccess(a: MainActivity) = a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
}

/** Turns the whole phone dark while a mode with it is on, where Android can: from Android 15, once Do Not Disturb access is given, or through [Samsung]. This app and its home screen are dark then anyway. */
object Dark {
    private const val ABOUT = "dark"
    private var now: Boolean? = null

    fun set(context: Context, state: State) {
        val on = state.darkNow(SteadyClock.now(), Repo.zone())
        if (now == on) return
        if (Samsung.works) { now = on.takeIf { Samsung.run(context, Samsung.Effect.DARK, on) }; return }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM || !Gray.allowed(context)) return
        if (!on && Gray.rule(context, ABOUT) == null) { now = false; return }
        now = runCatching { Gray.apply(context, ABOUT, "${BuildConfig.APP_NAME}: Dark", "Dark screen during a mode", ZenDeviceEffects.Builder().setShouldUseNightMode(true).build(), on); on }.getOrNull()
    }

    fun again() { now = null }

    fun forget(context: Context) {
        Gray.rule(context, ABOUT)?.let { runCatching { Gray.manager(context).removeAutomaticZenRule(it) } }
        now = null
    }
}

const val QUIET = "Do Not Disturb"
const val DARK = "Dark screen"
const val GRAY = "Black and white"

/** Not every phone goes along with it, and this shows it without a lock. */
@Composable
fun TryGray(a: MainActivity) {
    var trying by remember { mutableStateOf(false) }
    Card(
        "Does it work on this phone?", if (trying) "Your screen should be black and white now. If it still has colors, this phone can't do it." else "See it for ${TRY_FOR / 1000} seconds, without a lock.",
        if (trying) null else "Try it", { trying = true },
    )
    if (trying) {
        LaunchedEffect(Unit) { delay(TRY_FOR); trying = false }
        // Also when this page is left halfway.
        DisposableEffect(Unit) { Gray.set(a, true); onDispose { Gray.set(a, Repo.state.value.grayNow) } }
    }
}

private const val TRY_FOR = 10_000L
