package dev.nfckey.applock

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

private const val APP = BuildConfig.APP_NAME

@Composable
fun BackupScreen(a: MainActivity) = Page(
    "Backup blocker", "If Android ever switches off app blocking, the backup keeps your apps blocked until the lock ends, and a notification warns you. It needs these once.",
) {
    val sees = remember(a.refresh) { Usage.allowed(a) }
    val covers = remember(a.refresh) { Settings.canDrawOverlays(a) }
    val notifies = remember(a.refresh) { Build.VERSION.SDK_INT < 33 || a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED }
    @Composable
    fun Step(done: Boolean, title: String, body: String, onAllow: () -> Unit) =
        if (done) Card("✓ $title", "Allowed.") else Card(title, body, "Allow", onAllow)
    Step(sees, "See which app is open", "Find $APP in the list and switch on usage access. The Activity tab uses this too.", a::openUsageAccess)
    Step(covers, "Cover a blocked app", "Switch on \"Display over other apps\" for $APP.", a::openOverlay)
    Step(notifies, "Warn you", "Lets $APP show a notification when app blocking stops.", a::allowNotifications)
    if (!sees || !covers) Text(
        "If a switch is grayed out, open $APP's app info, tap the three dots at the top right and choose \"Allow restricted settings\".", color = Muted, style = MaterialTheme.typography.bodyMedium,
    )
    else Text("The backup is on. It only runs if the main blocker stops.", color = Accent)
}

@Composable
fun LicensesScreen() = Page(
    "Open-source licenses", "$APP is built with these libraries, used unchanged under the Apache License 2.0: AndroidX and Jetpack Compose (The Android Open Source Project), " +
        "ZXing core (ZXing authors), Kotlin and kotlinx.coroutines (JetBrains s.r.o. and contributors), Guava ListenableFuture (The Guava Authors), and JSpecify annotations (The JSpecify Authors).",
) {
    val context = LocalContext.current
    val text = remember { context.resources.openRawResource(R.raw.apache_2_0).bufferedReader().use { it.readText() } }
    Text(text, color = Muted, style = MaterialTheme.typography.bodySmall)
}
