package dev.nfckey.applock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val APP = BuildConfig.APP_NAME

/** What Android calls it on most phones, and why this app has it. [names] are the manifest's own names for it. */
class Permission(val title: String, why: String, vararg val names: String, play: String = why) {
    /** The version for Google Play leaves more to choose, so there it may say something else. */
    val why = if (BuildConfig.PLAY) play else why
}

private const val P = "android.permission."

// A test checks that everything in the manifest is explained here. The F-Droid page uses the same words.
val NEEDED = listOf(
    Permission("Accessibility", "Notices when you open a blocked app and covers it, closes floating videos and split screens, keeps Settings closed during a lock, except for Wi-Fi, and shows the simple home screen. If you turn on \"Pause while unlocked\" or \"Daily time limits\" under Extras, it also notices when you open one of the apps you chose for that. It checks which apps are on the screen, not what is in them.", P + "BIND_ACCESSIBILITY_SERVICE",
        play = "Notices when you open a blocked app and covers it, closes floating videos and split screens, and shows the simple home screen. If you turn on \"$PROTECTION\", it also keeps Settings closed during a lock, except for Wi-Fi. If you turn on \"Pause while unlocked\" or \"Daily time limits\" under Extras, it also notices when you open one of the apps you chose for that. It checks which apps are on the screen, not what is in them."),
)
val OPTIONAL = listOf(
    Permission("NFC", "Reads the tag that locks and unlocks your phone, if you use one. If you say yes, it writes $APP's name on an empty tag, so that $APP opens right away. Other tags are never changed.", P + "NFC"),
    Permission("Device admin", "If you turn it on, $APP can't be uninstalled during a lock. It has no other powers over your phone.", P + "BIND_DEVICE_ADMIN",
        play = "If you turn on \"$PROTECTION\", this stops $APP from being uninstalled during a lock. It has no other powers over your phone."),
    Permission("Nearby devices (Bluetooth)", "Shows your paired devices, so you can pick your car or headphones, and notices when they connect. It doesn't search for other devices.", P + "BLUETOOTH_CONNECT"),
    Permission("Notification access", "Hides notifications from blocked apps during a lock, counts them, and brings them back afterwards. $APP doesn't keep what they say.", P + "BIND_NOTIFICATION_LISTENER_SERVICE"),
    Permission("Usage access", "Compares your screen time with your locked time on the Activity tab, saves which apps you use, how long and at what hour, keeps to any daily time limits you set, and lets \"Keep blocking if it stops\" see which app is open. All of it stays on this phone.", P + "PACKAGE_USAGE_STATS"),
    Permission("Display over other apps", "Lets $APP cover a blocked app if app blocking ever stops.", P + "SYSTEM_ALERT_WINDOW"),
    Permission("Camera", "Reads the QR code you printed, if you use one instead of a tag. It's only on while you scan, and no picture is kept.", P + "CAMERA"),
    Permission("Do Not Disturb access", "Turns on Do Not Disturb, a dark screen or black and white while a mode is on, if you switch those on for it. You choose who can still call. $APP doesn't see who calls you.", P + "ACCESS_NOTIFICATION_POLICY"),
    Permission("Notifications", "Warns you if app blocking stops. $APP sends no other notifications.", P + "POST_NOTIFICATIONS"),
)
val AUTOMATIC = listOf(
    Permission("Run at startup", "Checks that blocking still works after your phone restarts.", P + "RECEIVE_BOOT_COMPLETED"),
    Permission("Foreground service", "Keeps apps blocked during a lock, if app blocking ever stops.", P + "FOREGROUND_SERVICE", P + "FOREGROUND_SERVICE_SPECIAL_USE"),
    Permission("Vibration", "Buzzes when your tag is read and when you lock.", P + "VIBRATE"),
    Permission("Advanced Protection status", "Warns you if this Android security setting is on, because it can stop $APP from blocking. Android 16 and later.", P + "QUERY_ADVANCED_PROTECTION_MODE"),
    Permission("Swipe-down button", "Lets Android show it in the panel you swipe down.", P + "BIND_QUICK_SETTINGS_TILE"),
    Permission("Samsung's Modes and Routines", "On Samsung phones, turns the dark screen or black and white on and off with your modes, once you've saved them in Samsung's app. It could also read the names of your other routines, but doesn't keep them. Other phones don't have this.", "com.samsung.android.app.routines.permission.READ_ROUTINE_INFO"),
    Permission("Internal", "Added by Android's own building blocks. It keeps other apps from sending messages to $APP, and gives access to nothing.", BuildConfig.APPLICATION_ID + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"),
)

@Composable
fun PermissionsScreen() = Page(
    "Permissions", "Everything $APP may do on your phone, and why. It can't use the internet, so nothing leaves this phone unless you send or save it yourself.",
) {
    Group("Needed for locking", NEEDED)
    Group("Only if you use the feature", OPTIONAL)
    Group("Given by Android without asking", AUTOMATIC)
    Text("$APP can also see which apps are installed, so you can choose which ones to allow.", color = Muted)
}

@Composable
private fun Group(title: String, all: List<Permission>) {
    Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(18.dp), Arrangement.spacedBy(14.dp)) {
        all.forEach { p ->
            Column {
                Text(p.title, fontWeight = FontWeight.SemiBold)
                Text(p.why, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
