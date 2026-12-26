package dev.nfckey.applock

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private const val APP = BuildConfig.APP_NAME

@Composable
fun BackupScreen(a: MainActivity) = Page(
    "Backup blocker", "If Android ever switches off app blocking, the backup keeps your apps blocked until the lock ends, and a notification tells you. It runs only during a lock, and stops by itself when the main one is back. It needs these once.",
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
    if ((!sees || !covers) && !BuildConfig.PLAY) Text(
        "If a switch is grayed out, open $APP's app info, tap the three dots at the top right and choose \"Allow restricted settings\".", color = Muted, style = MaterialTheme.typography.bodyMedium,
    )
    if (sees && covers) Text("The backup is on. It only runs if the main blocker stops.", color = Accent)
}

private const val CODE = "https://github.com/skerryapp/skerry"

@Composable
fun LicensesScreen(a: MainActivity) = Page(
    "Licenses", "$APP is free software under the GNU General Public License, version 3. You may use, study, share and change it, and it comes with no warranty. The code is here:",
) {
    Text(CODE)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { a.openCodePage(CODE) }) { Text("Open") }
        OutlinedButton(onClick = { a.copy(CODE) }) { Text("Copy address") }
    }
    LicenseText("GNU General Public License, version 3", R.raw.gpl_3)
    Heading("Libraries")
    Text(
        "$APP is built with these libraries, used unchanged under the Apache License 2.0: AndroidX and Jetpack Compose (The Android Open Source Project), " +
        "ZXing core (ZXing authors), Kotlin and kotlinx.coroutines (JetBrains s.r.o. and contributors), Guava ListenableFuture (The Guava Authors), and JSpecify annotations (The JSpecify Authors).", color = Muted,
    )
    LicenseText("Apache License 2.0", R.raw.apache_2_0)
}

@Composable
private fun LicenseText(title: String, file: Int) {
    val context = LocalContext.current
    val text = remember { context.resources.openRawResource(file).bufferedReader().use { it.readText() } }
    Foldout(title, text)
}
