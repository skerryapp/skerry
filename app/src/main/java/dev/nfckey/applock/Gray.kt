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
 * Takes the colors away from the whole phone during Sleep. Android 15 and later let an app do that through a Do Not
 * Disturb rule of its own. This one lets every call, alarm and notification through: it only changes the screen.
 */
object Gray {
    /** Samsung phones take the rule, but stay in color. */
    private val samsung get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    val possible @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.VANILLA_ICE_CREAM) get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && !samsung

    /** Up to 0.22 it could be switched on there too. */
    fun tidy(context: Context) {
        if (!samsung || !Repo.state.value.gray) return
        forget(context)
        Repo.update { it.copy(gray = false) }
    }

    fun allowed(context: Context) = manager(context).isNotificationPolicyAccessGranted

    fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    /** The last thing Android was told, since this is called often. Null when that didn't work, or after a restart. */
    private var now: Boolean? = null

    fun set(context: Context, on: Boolean) {
        if (!possible || now == on) return
        // Never used, so there is nothing to switch off.
        if (!on && rule(context, ABOUT) == null) { now = false; return }
        if (!allowed(context)) return
        now = runCatching { apply(context, ABOUT, "${BuildConfig.APP_NAME}: Colors", "Black and white during Sleep", ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build(), on); on }.getOrNull()
    }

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

/** Turns the whole phone dark while Sleep is on, where Android can: from Android 15, once Do Not Disturb access is given. This app and the island are dark then anyway. */
object Dark {
    private const val ABOUT = "dark"
    private var now: Boolean? = null

    fun set(context: Context, state: State) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val on = Repo.darkSleep && state.asleep(SteadyClock.now(), Repo.zone()) != null
        if (now == on || !Gray.allowed(context)) return
        if (!on && Gray.rule(context, ABOUT) == null) { now = false; return }
        now = runCatching { Gray.apply(context, ABOUT, "${BuildConfig.APP_NAME}: Dark", "Dark screen during Sleep", ZenDeviceEffects.Builder().setShouldUseNightMode(true).build(), on); on }.getOrNull()
    }

    fun forget(context: Context) {
        Gray.rule(context, ABOUT)?.let { runCatching { Gray.manager(context).removeAutomaticZenRule(it) } }
        now = null
    }
}

const val GRAY = "Black and white"

@Composable
fun GrayRow(a: MainActivity, state: State) {
    val allowed = remember(a.refresh) { Gray.allowed(a) }
    val on = state.gray && allowed
    var ask by remember { mutableStateOf(false) }
    var trying by remember { mutableStateOf(false) }
    SwitchRow(GRAY, "No colors on your whole phone until Sleep ends or you unlock.", on) { yes ->
        Repo.edit { it.copy(gray = yes) }
        if (!yes) Gray.forget(a) else if (!allowed) ask = true
    }
    if (on) Card(
        "Does it work on this phone?", if (trying) "Your screen should be black and white now. If it still has colors, this phone doesn't support it." else "Not every phone goes along with this. See it for ${TRY_FOR / 1000} seconds, without a lock.",
        if (trying) null else "Try it", { trying = true },
    )
    if (trying) {
        LaunchedEffect(Unit) { delay(TRY_FOR); trying = false }
        // Also when this page is left halfway.
        DisposableEffect(Unit) { Gray.set(a, true); onDispose { Gray.set(a, Repo.state.value.grayNow) } }
    }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(GRAY) },
        text = { Text("Android lets an app change the colors only with \"Do Not Disturb access\". ${BuildConfig.APP_NAME} won't silence your phone for this. Find ${BuildConfig.APP_NAME} in the list and switch it on.") },
        confirmButton = { TextButton(onClick = { ask = false; Gray.openAccess(a) }) { Text("Open settings") } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
    )
}

private const val TRY_FOR = 10_000L
