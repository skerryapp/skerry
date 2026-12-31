package dev.nfckey.applock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val APP = BuildConfig.APP_NAME

/** Says in full what [BlockerService] sees and does, so change them together. The form for Google Play says the same. */
val ACCESS = "$APP uses it to see which apps are on your screen, so it can cover the ones you've blocked, " +
    (if (BuildConfig.PLAY) "close floating videos and split screens, and show the simple home screen. If you turn on \"$PROTECTION\", it also keeps Settings closed during a lock, except for Wi-Fi." else "close floating videos and split screens, keep Settings closed during a lock, except for Wi-Fi, and show the simple home screen.") +
    " If you turn on \"$PAUSE\" or \"$LIMITS\", it also notices when you open the apps you chose for that.\n\n" +
    "It doesn't look at what is in your apps. Nothing is collected or shared, and nothing leaves your phone."

/** Comes before Android's own settings, every time until you agree. It's about nothing else, and leaving it any other way counts as a no. */
@Composable
fun ConsentPage(a: MainActivity) = Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp), Arrangement.spacedBy(16.dp)) {
    Text("$APP needs the Accessibility permission", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Text(ACCESS)
    Text("If you agree, you switch it on in Android's settings, and the next page shows you how. If not, nothing is blocked, and you can come back to this later. While your phone is unlocked, you can switch it off again at any time.", color = Muted)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = a::agree) { Text("Agree") }
        OutlinedButton(onClick = a::disagree) { Text("Not now") }
    }
}
