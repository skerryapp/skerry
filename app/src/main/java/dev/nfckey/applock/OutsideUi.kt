package dev.nfckey.applock

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** An app worth having outdoors. [free] is its id where only free software is offered, if it differs there. */
class OutsideApp(val name: String, val about: String, val pkg: String, val free: String = pkg)

val OUTSIDE_APPS = listOf(
    OutsideApp("Komoot", "Plans hiking and cycling routes and guides you along.", "de.komoot.android"),
    OutsideApp("Outdooractive", "Trails and topographic maps for hiking, cycling and winter sports.", "com.outdooractive.Outdooractive"),
    OutsideApp("AllTrails", "Finds trails near you, with reviews from other hikers.", "com.alltrails.alltrails"),
    OutsideApp("Strava", "Records your runs, rides and walks.", "com.strava"),
    OutsideApp("CoMaps", "Offline maps with hiking trails. Free and open source.", "app.comaps.google", "app.comaps.fdroid"),
)

/** Opens an app's page in Google Play, or else in whatever store the phone has. False if there is none. */
fun openStore(context: Context, app: OutsideApp): Boolean {
    fun open(id: String, store: String?) = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage(store).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false }
    return open(app.pkg, "com.android.vending") || open(app.free, null)
}

/** For someone who has no app for finding their way outdoors. */
@Composable
fun GetOutside() {
    val context = LocalContext.current
    var failed by remember { mutableStateOf<OutsideApp?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(18.dp)).background(Panel).padding(vertical = 10.dp)) {
        val side = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)
        Text("Apps for going outside", side, fontWeight = FontWeight.SemiBold)
        OUTSIDE_APPS.forEach { app ->
            Column(Modifier.clickable(onClickLabel = "Open in your app store") { failed = app.takeIf { !openStore(context, it) } }.then(side)) {
                Text(app.name, color = Accent)
                Text(app.about, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        failed?.let { Text("No app store on this phone could open ${it.name}. Look for it wherever you get your apps.", side, color = Accent, style = MaterialTheme.typography.bodyMedium) }
        Text("Tap one to see it in your app store. ${BuildConfig.APP_NAME} isn't paid by or connected to any of them.", side, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}
