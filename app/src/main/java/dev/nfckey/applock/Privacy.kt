package dev.nfckey.applock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight

private const val APP = BuildConfig.APP_NAME

/** The web page says the same, word for word: change both together, and the date with them. */
val PRIVACY = listOf(
    "" to "$APP is an app that blocks other apps on your phone while your phone is locked with it. It collects no data. It has no accounts, no ads and no trackers, and it doesn't have permission to use the internet.",
    "What stays on your phone" to "• Your setup: your modes, their times, one-time plans, the apps you choose, any things to do you write down, and any daily time limits.\n" +
        "• Your tags and QR codes, so that $APP recognizes them. On an empty tag, $APP can write its own name if you say yes, and nothing else.\n" +
        "• The car, headphones and speakers you pick.\n" +
        "• When your phone was locked, unlocked or on a break, and in which mode, for the Activity tab.\n" +
        "• If you use the pause before apps: when it came up, for which app, and what you chose.\n" +
        "• When $APP itself stopped or had an error, without the names of your apps.\n" +
        "• If you turn on usage access: which apps you use, how long, at what hour, and whether your phone was locked.\n" +
        "• If you turn on notification access: how many notifications were hidden, for each app.\n" +
        "• During a lock: which apps are installed, so that new ones stay blocked. That list goes when the lock ends. Otherwise $APP only reads it to show you your apps.\n\n" +
        "Android keeps this closed to other apps, and it isn't in Android's cloud backups.",
    "What $APP sees but doesn't keep" to "• With the Accessibility permission, $APP sees which apps are on your screen, so it can cover the ones you blocked. It doesn't look at what is in them.\n" +
        "• With notification access, $APP hides notifications from blocked apps during a lock, counts them and brings them back. It doesn't keep what they say.\n" +
        "• With the Nearby devices permission, it sees your paired Bluetooth devices and when they connect.\n" +
        "• The camera is on only while you scan a QR code. No picture is kept.",
    "What leaves your phone" to "Only what you choose to send, save or print yourself: an email or a problem report, an invite, a setup file, a list of your apps, or a QR code. An invite link holds only a start time and a length. A problem report shows how $APP is set up, your locks and pauses of the last two weeks, your phone model and any errors. Names of your apps are only in it if you switch that on, and you can read it before you send it. If you email us, we use your message only to answer you and improve $APP. " +
        "Our web pages, such as the one an invite opens, are hosted by GitHub, which may log visits under its own privacy policy.",
    "The waiting list on our website" to "If you join it, we get the email address you type and anything else you fill in. We use that only to tell you about $APP on Google Play or to invite you to test it, and then delete it. The form is run by Tally (tally.so), which stores the answers in the EU. To be taken off the list sooner, write to us.",
    "Deleting your data" to "$APP keeps it until you delete it. Uninstall $APP, or clear its storage in your phone's settings, and everything it saved on your phone is gone. Files you saved elsewhere are yours to delete. To have an email deleted, write to us.",
    "Contact" to CONTACT,
    "Last updated" to "31 December 2026",
)

@Composable
fun PrivacyPage() = Page("Privacy policy", null) {
    PRIVACY.forEach { (title, body) ->
        Column {
            if (title.isNotEmpty()) Text(title, fontWeight = FontWeight.SemiBold)
            Text(body, color = Muted)
        }
    }
}
