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
 * Takes the colors away from the whole phone during a lock. Android 15 and later let an app do that through a Do Not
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

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    /** The last thing Android was told, since this is called often. Null when that didn't work, or after a restart. */
    private var now: Boolean? = null

    fun set(context: Context, on: Boolean) {
        if (!possible || now == on) return
        // Never used, so there is nothing to switch off.
        if (!on && rule(context) == null) { now = false; return }
        if (!allowed(context)) return
        now = runCatching { apply(context, on); on }.getOrNull()
    }

    /** Switched off for good, so it also leaves Android's own list. */
    fun forget(context: Context) {
        rule(context)?.let { runCatching { manager(context).removeAutomaticZenRule(it) } }
        now = false
    }

    private fun rule(context: Context) = runCatching { manager(context).automaticZenRules.keys.firstOrNull() }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun apply(context: Context, on: Boolean) {
        val name = BuildConfig.APP_NAME
        val about = Uri.parse("condition://${context.packageName}/gray")
        val id = rule(context) ?: manager(context).addAutomaticZenRule(
            AutomaticZenRule.Builder(name, about)
                .setConfigurationActivity(ComponentName(context, MainActivity::class.java))
                .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                .setDeviceEffects(ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build())
                .setTriggerDescription("Black and white during a lock")
                .setIconResId(R.drawable.ic_mono)
                .setManualInvocationAllowed(false)
                .build(),
        )
        manager(context).setAutomaticZenRuleState(id, Condition(about, name, if (on) Condition.STATE_TRUE else Condition.STATE_FALSE))
    }

    fun openAccess(a: MainActivity) = a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
}

const val GRAY = "Black and white during a lock"

@Composable
fun GrayRow(a: MainActivity, state: State) {
    val allowed = remember(a.refresh) { Gray.allowed(a) }
    val on = state.gray && allowed
    var ask by remember { mutableStateOf(false) }
    var trying by remember { mutableStateOf(false) }
    SwitchRow(GRAY, "Takes the colors away from your whole phone, also from the apps you allow. They come back when you unlock, and in the car. Calls and notifications don't change.", on) { yes ->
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
        text = { Text("Android lets an app change the colors only with \"Do Not Disturb access\". ${BuildConfig.APP_NAME} uses it for nothing else, and never silences your phone. Find ${BuildConfig.APP_NAME} in the list and switch it on.") },
        confirmButton = { TextButton(onClick = { ask = false; Gray.openAccess(a) }) { Text("Open settings") } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Cancel") } },
    )
}

private const val TRY_FOR = 10_000L
