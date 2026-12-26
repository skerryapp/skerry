package dev.nfckey.applock

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val APP = BuildConfig.APP_NAME

/** What to tap in Android's settings, in pictures. Comes after [ConsentPage], never instead of it. */
@Composable
fun SwitchOn(a: MainActivity) {
    // Done, so back to where you came from.
    LaunchedEffect(a.refresh) { if (Repo.blockerOn()) a.screen = Screen.HOME }
    val samsung = Build.MANUFACTURER.equals("samsung", true)
    /** The lines to tap, and then the switch. */
    val steps = (if (samsung) listOf("Installed apps") else emptyList()) + APP
    Page("What to tap", "Android's settings open next. Do this there, then tap Back until you see $APP again.") {
        if (a.triedSwitch && !BuildConfig.PLAY) Card(
            "Did it say \"Restricted setting\"?",
            "1. Tap \"App info\" below.\n2. Tap the three dots at the top, then \"Allow restricted settings\".\n3. Come back here and try again.\n\nAndroid holds this back for apps from outside a big store, so allow it only for apps you trust.",
            "App info", a::openAppInfo,
        )
        (steps + null).forEachIndexed { i, tap ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(150.dp).height(104.dp).clip(RoundedCornerShape(14.dp)).background(Panel).border(1.dp, Raised, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp).clearAndSetSemantics {}, Alignment.Center) { if (tap == null) MiniSwitch(samsung) else MiniList(tap, tap == APP) }
                Text("${i + 1}. " + if (tap == null) "Turn on the top switch, then tap \"Allow\"" else "Tap \"$tap\"", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            }
        }
        if (!samsung) Text("$APP may be further down, under \"Downloaded apps\".", color = Muted)
        Text("Android then warns about \"full control\". It says that for every app with this permission. $APP doesn't look at what is in your apps.", color = Muted)
        Button(onClick = a::showAccessibility) { Text("Open settings") }
    }
}

/** A list in Android's settings, with only the line that matters written out. */
@Composable
private fun MiniList(name: String, icon: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Blank(70.dp)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(2.dp, Accent, RoundedCornerShape(10.dp)).padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (icon) MiniIcon()
        Text(name, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1)
    }
    Blank(90.dp)
}

@Composable
private fun MiniSwitch(samsung: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { MiniIcon(); Text(APP, fontSize = 13.sp, lineHeight = 16.sp) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(2.dp, Accent, RoundedCornerShape(10.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (samsung) "On" else "Use $APP", Modifier.weight(1f), fontSize = 13.sp, lineHeight = 16.sp)
        Box(Modifier.size(34.dp, 20.dp).clip(CircleShape).background(Accent).padding(3.dp), Alignment.CenterEnd) { Box(Modifier.size(14.dp).clip(CircleShape).background(Ink)) }
    }
}

@Composable
private fun Blank(width: Dp) = Box(Modifier.padding(start = 8.dp).size(width, 8.dp).clip(CircleShape).background(Raised))

@Composable
private fun MiniIcon() = Box(Modifier.size(22.dp).clip(CircleShape).background(Accent), Alignment.Center) { Image(painterResource(R.drawable.ic_launcher_fg), null, Modifier.requiredSize(33.dp)) }
