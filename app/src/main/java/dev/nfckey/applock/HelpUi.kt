package dev.nfckey.applock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

private const val APP = BuildConfig.APP_NAME

/** Agreed word for word. */
private const val MISSION = "$APP is here to get people off their phones and back to their lives. Less scrolling, and more time for the people you love, the outdoors and a quiet mind. The best thing this app can do is help you forget your phone for a while."
private const val ABOUT_APP = "Tap a tag or scan a code you printed, and only the apps you chose stay open. You decide which ones, and when.\n\n" +
    "It has no ads and no accounts, and it can't go online. What it saves stays on your phone."
private const val ABOUT_SKERRY = "A skerry is a small, rocky island, set apart by the sea, where seals rest and seabirds nest. $APP puts you on your own private island: somewhere quiet, with only what you need.\n\n" +
    "The word comes from Orkney and Shetland, the islands off the north of Scotland, and before that from the Vikings' Old Norse \"sker\". Norway, Sweden and Finland have thousands of them, and you'll find them in Scotland, Ireland, Alaska and on other rocky coasts around the world.\n\n" +
    "Heather, the plant that turns Scotland's hills and islands purple in late summer, grows along those same coasts. $APP's colors come from it."
const val TAGLINE = "Lock your phone. Find your island."

/** Public, and made only for this app. */
const val CONTACT = "skerryapp@fastmail.com"

// Keep these in step with the app: read through both lists whenever a feature is added or changed.
private val GUIDE = listOf(
    "What you need" to "An off switch that isn't on your phone. Keep it somewhere you have to walk to. There are two kinds, they work the same, and you can use both:\n\n" +
        "• Print a QR code. $CODE_IS It also works on phones without NFC.\n" +
        "• Use an NFC tag. $TAG_IS $TAG_WORKS On metal, like a fridge, use one made for metal.\n\n" +
        "You find both under Tags, in More Settings.",
    "Lock and unlock" to "There are three ways to lock your phone:\n" +
        "• Tap your tag on the back of your phone\n" +
        "• Hold the round icon on the Lock tab, or tap the lock button in the swipe-down panel\n" +
        "• Scan your printed QR code, if you made one: tap \"scan your QR code\" on the Lock tab\n\n" +
        "The icon and the button work wherever you are, but only your tag or printed code unlocks your phone. To unlock, tap your tag again, or scan the code. $AGAIN\n\n" +
        "During a mode's own times, locking by hand uses that mode and ends when it would. At any other time, $APP asks which mode's apps to allow. You choose only the apps then, not that mode's times. With only one mode to choose from, it doesn't ask.\n\n" +
        "That lock lasts until you tap your tag, or until the next mode with set times starts and takes over. If you lock at 6 PM with Hideaway, and Sleep starts at 8 PM, then Sleep's apps open from 8 PM, and Sleep ends when it always does.\n\n" +
        "A surprise lock doesn't end a lock by hand, it only interrupts it. Say you locked by hand with Work's apps, and Hideaway comes up for 20 minutes. Only phone calls, your alarm clock and your Always On apps work during those 20 minutes, and then Work's apps open again.\n\n" +
        "While unlocked, the Lock tab shows the next mode with set times, such as \"Next scheduled lock: Sleep mode at 10:00 PM\". It never mentions modes that lock by surprise.\n\n" +
        "It also says so when a mode is paused, or when it's time for one but it isn't locking, such as \"Work mode is off until 5:00 PM, because you ended it early.\"\n\n" +
        "Without a tag or a printed code, nothing ever locks your phone. You can still set everything up first: it's kept, and starts once you add one.",
    FIRM to (if (BuildConfig.PLAY) "With \"$PROTECTION\" on, you can't switch $APP off or uninstall it during a lock, and your phone's Settings stay closed, except for Wi-Fi. The setup asks if you want this, and it's in More Settings, where you can turn it on or off while your phone is unlocked. With it off, $APP blocks your apps just the same, but it can be switched off or uninstalled in the middle of a lock."
        else "During a lock, your phone's Settings stay closed, except for Wi-Fi, so you can't switch $APP off there. You can't uninstall it either, once you've turned on Device admin, which the setup asks for.") + " Android itself always has the last word, so no app can promise more than that." + " $LOST\n\n" +
        "Both are for emergencies, also when your tag is just too far away, and you find them under \"Emergency unlock\", at the bottom of the Help tab. You can start the wait once all $EMERGENCY_PER_MONTH emergency unlocks are used up, and your phone unlocks when it's over.",
    "After you unlock" to "Right after the tap, $APP asks how long to unlock: ${minutesLabel(DEFAULT_UNLOCK)}, ${minutesLabel(30)}, or end the lock early. If you don't choose, it's ${minutesLabel(DEFAULT_UNLOCK)}.\n\n" +
        "Ending it early ends only the lock you're in. Later times, driving, headphones and speakers still lock your phone, and so does a mode that locks by surprise, such as Hideaway.\n\n" +
        "Changed your mind? A mode you ended early shows \"Ended early\" under Modes and on its own page, with when it locks again. Tap \"Start again\" there, or lock by hand, and it runs until its usual end.\n\n" +
        "Connecting to your car ends a ${DEFAULT_UNLOCK} or 30 minute unlock right away. Everything else, headphones too, waits until the time is up.",
    "Choose apps" to "Open Modes, then a mode, and tick the apps to allow. Every other app is blocked while that mode locks your phone, and so is any app you install later, until you tick it.\n\n" +
        "The line above the list counts the extra apps: the ones this mode allows on top of your Always On apps. The apps you allowed come first, and the phone's own apps are at the bottom, under \"System apps\". Sleep also has \"Suggested\" at the top: podcast and audiobook apps, including music apps that have them, such as Spotify. Outside suggests maps, trail and weather apps, activity trackers, your camera, and whatever plays. Nothing is ticked for you.\n\n" +
        "For some apps, Android says what kind they are. For the others, $APP knows the biggest ones by name, so a smaller one may be under \"Your apps\" instead.",
    "Modes" to "A mode, such as Work or Sleep, says which apps are allowed, and when your phone locks by itself, if you set it up that way. Modes with times run by themselves, so there's nothing to switch.\n\n" +
        "You only choose one yourself when you lock by hand and none is on, to say which apps to allow until the next one starts.\n\n" +
        "When two modes overlap, only the apps that both allow open. If Hideaway comes up during Work, for example, only phone calls, your alarm clock and your Always On apps work until it ends, and then Work goes on. Your phone names only Hideaway during that time: \"Locked in Hideaway mode until 1:45 PM.\" In the car, Driving replaces every other mode until you get out: only its own apps open. A planned outing replaces the other modes too, until it's over.\n\n" +
        "Headphones and speakers add to a mode instead. If you allowed Spotify for them, it opens during Work too while they're connected, next to your Work apps, and your phone says \"Locked in Work mode until 5:00 PM, with Headphones.\" In Hideaway they add nothing: it's there to let your brain rest.\n\n" +
        "\"Add a mode\" offers ready-made ones, or you can make your own, starting with its name. Work, Sleep, Weekend and Outside allow only the apps you tick. In Hideaway, only phone calls, your alarm clock, $APP and your Always On apps work. They come with times you can change, except Outside, which you lock yourself when you head out. You can plan an outing there, or give it times too. For any other mode you only want to lock by hand, switch off \"Lock at set times\". After the times you choose the apps, or allow none, and press \"Done\". Until then the mode locks nothing.\n\n" +
        "To delete a mode, swipe it in the list, or open it and tap the trash can next to its name. Its times go with it. You can delete all of them: then nothing locks until you add a new one, except Driving, and your headphones and speakers.",
    "Outside" to "For a walk, a hike or a ride: your phone helps you out there, and nothing on it pulls you back in. Add it under Modes, \"Add a mode\", and tick your apps. When you leave, tap your tag or hold the round icon, and choose Outside. If another mode is on at that moment, that one is used, as with every lock by hand.\n\n" +
        "Going out on Saturday? Open Modes, then Outside, and tap \"Plan an outing\". Pick the day, a start and an end, and press \"Save\". Outside then locks by itself, just that once, and the plan is gone when it's over. If another mode is on by then, Outside takes its place, and the other one goes on afterwards. Only Driving still comes first. You can change a plan at any time while your phone is unlocked, or swipe it to delete it, and also plan more than one.\n\n" +
        "Going with someone? Open the plan, tap \"$INVITES\" and choose the app to send it with. They get a link to a small web page that opens $APP with the day and time filled in, or shows them how to get it. They pick one of their own modes and press \"Save\". An invite never locks a phone or changes anything by itself: it waits on the Lock tab until it's answered or over. Each of you can still end your own lock early, and $APP can't tell who joined, because it doesn't go online. The link holds only the day and time: not your name, your mode or your apps.\n\n" +
        "No app for finding trails yet? Then Outside lists a few under \"Apps for going outside\". Tapping one opens its page in your phone's app store. $APP itself doesn't go online, and isn't paid by or connected to the makers of these apps. The list goes away once you have one.",
    "Always On" to "On the Lock tab, and the first thing the setup asks. For apps that must keep working, like your child's school, your bank, a smoke alarm, a password manager or your texting app, and quick tools you may need at any moment, like the camera, a translator or your notes. Your texting app is in there from the start if you began with version 0.30 or later, and you can untick it. Your notes app, chat apps like WhatsApp, and apps made for calling, such as Yolla, are only suggested. They're never blocked, and their notifications never hidden, whatever locks your phone: a mode, driving or headphones.\n\n$CALLS $OTHER_CALLS\n\nFor an app you need only in some modes, like Maps, allow it in those modes instead.",
    LOCK_BUTTON to "Add it from More Settings. One tap locks your phone, the same as holding the round icon. When no mode is on, it opens $APP to ask which one. It lights up while locked, and tapping it then only opens $APP. Press and hold it to open $APP.",
    "When a mode locks" to "Open Modes, then a mode. Its times are at the top, above its apps. \"The whole time\" locks from start to finish.\n\n" +
        "\"By surprise\" is how Hideaway and Weekend lock, unless you change that. For your other modes, it's under \"More options\". It splits a total, such as 2 hours a day, into locks you don't see coming. None is longer than the longest single lock you set. Time you skip with your tag isn't added back.\n\n" +
        "Press \"Save\" when the times are right. If you go back without saving, $APP asks first. If they can't work, it says why. Switches and ticked apps count right away, without saving.\n\n" +
        "To delete a time, swipe it on the mode's page, or open it and tap \"Delete this time\".\n\n" +
        "For other hours on some days, such as a later bedtime on Friday, tap \"Add another time\".\n\n" +
        "Two modes can't lock the whole time during the same hours, so it's always clear which one is on. $APP says which one already runs then, and lets you change either. Only a mode that locks by surprise, such as Hideaway, may interrupt another mode, which goes on afterwards. So does an outing you planned.\n\n" +
        "Two surprise modes, such as Hideaway and Weekend, take turns: they never lock at the same time, and each keeps its own total, so on a day they share the totals add up. With 2 hours of Hideaway and 3 hours of Weekend, a Saturday has up to 5 hours of locks. If that's too much, untick Saturday and Sunday in Hideaway. If a day has no room for both, one of them locks less that day.\n\n" +
        "If you set times in the middle of their hours, $APP asks whether to lock now or in ${minutesLabel(DEFAULT_UNLOCK)}, so you can finish what you're doing. A mode still waiting after that says \"Set up during its hours\", with a button to start it.\n\n" +
        "\"Pause\", under a mode's times, keeps the mode from locking by itself for 1 to $MAX_DAYS_OFF days, such as for a vacation. Outings you planned still happen. You can still choose it when you lock by hand. While it's paused, the Lock tab and the mode's page say until when. It goes on by itself after that, or when you tap \"Resume\". To stop a time for good, open it and delete it.",
    "Driving" to "Built in, and off until you turn it on, under Modes. If you used $APP before version 0.27, it stays the way you had it. Once it's on, your phone locks by itself when it connects to your car or Android Auto, and opens only the apps ticked under Driving. Your car navigation, music, audiobook, podcast and radio apps are ticked for you. The ones you install later are at the top of the list, under \"Suggested\". It unlocks when the car disconnects. In the middle of another lock, such as Work, Driving takes its place: only your driving apps open, and Work carries on when you get out.\n\n" +
        "To pick your car, open Modes, then Driving, and tick it under \"Your car's Bluetooth\". Android Auto works without this, by cable or wirelessly. Getting in the car locks your phone at once, even if you unlocked it for ${minutesLabel(DEFAULT_UNLOCK)} or ${minutesLabel(30)} just before. If you're a passenger, unlocking needs a tag you have with you, such as a spare on your keys. Tap it once the car has connected and choose \"End Driving\". It stays unlocked for the rest of that drive.\n\n" +
        "You can pause Driving for 1 to $MAX_DAYS_OFF days, or keep it off. Apps on the car's own screen aren't blocked on Android 13 and later. On an older phone, or while \"$STAY_ON\" has taken over, allow the ones you use there under Driving too.",
    LISTEN to "Under Modes, below Driving. Off until you pick a device. Tick your headphones or a speaker, and your phone locks while one of them is connected and opens only the apps ticked on the same page. Your music, podcast, audiobook and radio apps are ticked for you, and other apps that play sound and those of the big headphone brands are under \"Suggested\".\n\n" +
        "During another mode, these apps open on top of that mode's own, by themselves. When you disconnect, only that mode's apps stay open. Hideaway is the exception: nothing is added there, but calls still work.\n\n" +
        "The list shows only devices that play sound, so no watches. If yours is missing, tap \"Show all devices\". Cars have their own page, called Driving. You can pause it for up to $MAX_DAYS_OFF days, or untick a device to stop using it. Because it needs a device, it isn't offered when you lock by hand.",
    "Tags" to "In More Settings. Add as many as you like and name them, such as Fridge or Closet. Any of them locks and unlocks this phone. Tags are only read, never changed. No tag? Tap \"Print a QR code\" there and use that instead. Your codes are listed here too, also while they aren't finished yet.",
    QR to "Another way to lock and unlock, next to your tag and the round icon. In More Settings, open Tags and tap \"Print a QR code\". Give your code a name, and $APP makes one that you print, on paper or a sticker. Then tap \"Scan to finish\" and scan the printed one. From then on it works like a tag. Before that it does nothing, so a code that never got printed can't lock you out.\n\nNo printer? Tap \"Send to a computer\", such as in an email to yourself. Open the picture on that computer and scan it from the screen. Keep it there, and delete it from your phone, also from the message. A computer you have to walk to works best. Turn its screen up if it's too dark to scan.\n\nWant to do it later? Leave the page, or tap \"Save and finish later\". The code waits under Tags until you finish or remove it.\n\nTo use it, open $APP and tap \"$SCAN\" on the Lock tab. The page you print says so too. The camera is on only while you scan, and it works without a connection.\n\n" +
        "Lost the paper? Open Tags, tap \"Show code\" and print or send it again. That works only while your phone is unlocked: during a lock, $APP never shows, saves, sends or prints a code. A code you scanned before version 0.23 can't be printed or sent again, nor can one that came with a setup from another phone. Make a new one instead, and remove the old one under Tags.\n\n" +
        "A real tag is stronger. A photo of the code unlocks your phone just as well, so don't keep one, and delete the picture if you saved or sent it.",
    ISLAND to "Turns your home screen into a peaceful island. It's on from the start, unless you set $APP up before version 0.12, and you can switch it on or off in More Settings. While your phone is locked, going home shows only the time, what your phone is locked with, whether that was a surprise lock, the apps you allowed, Phone, and your camera if it's allowed or in Always On. Your other Always On apps, Clock and $APP are behind one line, \"Always On\", at the end of the list. If the apps don't all fit above the waves, it shows Phone, that camera and one line named after the mode, such as \"Outside apps\", above \"Always On\". Tap a line to open or close it. The camera always opens ready for a photo. To look at photos you took, allow your gallery app too. " +
        "It works over any home screen app and changes nothing in it.",
    STAY_ON to "Android can switch off app blocking by itself, though it rarely does. Turn on \"$STAY_ON\" in More Settings, and $APP keeps blocking anyway and warns you.",
    "Hide notifications" to "In More Settings. Hides notifications from blocked apps while you're locked. They come back, without a sound, when you unlock or when the app isn't blocked anymore. After a short unlock, the ones you haven't cleared are hidden again.\n\n" +
        "Android itself holds them. $APP keeps only the count, not what they say. If you restart your phone during a lock, Android drops them, and only the count is left.",
    "Appearance" to "In More Settings. Choose light or dark colors, or follow your phone. While locked, you can change it on the Lock tab.\n\n" +
        "During Sleep, $APP and the Island home screen are always dark, so they don't light up your bedroom. This works for the ready-made Sleep, also if you gave it another name. Your other apps don't change.",
    "Move to a new phone" to "In More Settings, under \"$FILES\". Put your setup in a file, copy it to the new phone and load it there. Your modes and their times, driving, headphones, extras and tags come along. You can't load a setup while locked.",
    "Save app list" to "In More Settings, under \"$FILES\". Makes a text file with the apps on your phone, whether they're under \"Your apps\" or \"System apps\", where $APP suggests them, and which modes you ticked them in. Use it to see what's sorted wrongly, or send it along with your feedback. Your tags, times and devices aren't in it, and it goes nowhere unless you send it.",
    EXTRAS to "At the bottom of More Settings. Things to try, some of them still being tried out. All of them are off until you turn them on.",
    PAUSE to "Under Extras. For the apps you open without thinking while your phone is unlocked. Tick them there. Your Always On apps aren't in the list, as they should never have to wait. Opening one you ticked shows a quiet screen for ${PauseActivity.MOMENT} seconds, and then you choose \"Open\" or \"Not now\". If you go back to that app within 5 minutes, it opens right away.\n\n" +
        "It also shows one thing to do instead, such as \"Water a plant\". $APP comes with ${Ideas.ALL.size} ideas that take turns. On the same page you can write your own, such as \"Call Mom\". Yours come first: they show up more often, with \"Your idea\" above them.\n\n" +
        "It never holds up a call, also not one through an app like WhatsApp. It's off during a lock and in the car: apps are then either blocked or open. $APP doesn't count how often you open an app or what you choose.",
    LIMITS to "Under Extras. Give an app a set time for each day, such as 30 minutes. Once it's used up, that app stays closed until midnight, and the rest of your phone works as always. $APP needs usage access for this, to know how long the app was open today.\n\n" +
        "Need a little longer? When the app is closed and says it's done for today, tap your tag, or tap \"$SCAN\" there, and it opens for ${minutesLabel(DEFAULT_UNLOCK)} more. Without your tag or code, an emergency unlock lifts all limits until midnight.\n\n" +
        "You can always make a limit shorter. More time, or no limit, counts from tomorrow, also if you put the app in Always On.\n\n" +
        "Phone calls, your alarm clock and Always On apps have no limit, and neither does anything while Driving is on. During a lock, the lock decides first: an app it allows still has its limit. Without a tag or a printed code, no app is limited. A limit doesn't close your phone's Settings, so it's a firm reminder, not a lock.",
    GRAY to "Under Extras, for Android 15 and later. It isn't offered on Samsung phones, because they stay in color. Takes the colors away from your whole phone during a lock, also from the apps you allow. They come back when you unlock, also for ${minutesLabel(DEFAULT_UNLOCK)} or ${minutesLabel(30)}, and in the car, where you need them for the map.\n\n" +
        "Android ties this to Do Not Disturb, so it asks for that access, and may show $APP's icon at the top of the screen. Nothing is silenced. Not every phone goes along with it: tap \"Try it\" to see.",
    "Activity" to "$COMPARE Look at it by day or by week.\n\n" +
        "Under \"Days\", tap a day to see how long your phone was locked in each mode, such as \"Hideaway, 2 h 10 min\", and tap a mode to see when. If two modes lock at the same time, that time counts for both. It only shows locks that have been, never one that's coming. $APP keeps this from version 0.28 on.\n\n" +
        "Once a day, $APP also saves which apps you used the day before, how long, at what hour, and whether your phone was locked. Nothing else is saved. A later version can then show you more: you don't see it anywhere yet. Your activity is private and stays on this phone. Saving stops if you switch off usage access.",
)

/** What most people ask first. */
private val FIRST_QUESTIONS = listOf(
    "I can't lock my phone, I have apps I need" to "They stay open. $CALLS So do the apps you mark as Always On, on the Lock tab, like your child's school, your bank or your messages. $OTHER_CALLS Apps you need only at some moments, you allow in those modes.",
    "Can I lock myself out for good?" to "No. Your tag or printed code always unlocks your phone. $LOST Phone calls and your phone's alarm clock work the whole time. And nothing ever locks your phone until you've added a tag or a printed code yourself.",
    "I lost my tag or printed code, or left it somewhere" to "Open \"Emergency unlock\", at the bottom of the Help tab. It asks you to type \"unlock\", so that it never happens by accident. You can also use one when your tag is just in another place. You get $EMERGENCY_PER_MONTH each calendar month, and your phone won't lock again after ${minutesLabel(DEFAULT_UNLOCK)} as it does with a tag. Adding a second tag as a spare is a good idea.",
    "Nothing happens when I tap my tag" to "Wake and unlock the screen first, and check that NFC is on. Hold the tag still against the upper half of the phone's back. A thick or metal case can get in the way.",
    "Blocked apps still open" to "Look at the Lock tab. If app blocking has been switched off, a card there takes you to the right switch. Also check that the app isn't ticked in the mode that locks your phone, and isn't in Always On.",
    "What can $APP see about me?" to "It sees which apps are on your screen, including floating windows, but doesn't look at what is in them. If you hide notifications, it counts them without keeping what they say. If you switch on usage access, it saves which apps you use, how long and at what hour. The camera is used only while you scan a printed code, and no picture is kept. $APP has no internet access and no account, so everything stays on this phone, except what you send yourself, such as feedback or an invite. Permissions, on the Help tab, explains each one, and the Privacy policy, at the bottom of that tab, has the whole story.",
)

private val QUESTIONS = listOf(
    "Is a lock the same as my screen lock?" to "No. Your PIN, pattern or fingerprint stays as it is, and $APP never asks for it. When $APP says your phone is locked, it means that only the apps you chose still open. You can turn on your screen, see the time and make calls as always.",
    "Why not just use Do Not Disturb or another app blocker?" to "$AWAY $AWAY_WHY",
    "What if I run out of emergency unlocks?" to "This is the last resort, for extreme emergencies: open \"Emergency unlock\", at the bottom of the Help tab, and tap \"I've lost my tag\". That button appears once your emergency unlocks are used up. Your phone unlocks $WAIT_HOURS hours later and stays unlocked. Your modes' times, driving and device locks are switched off, not deleted, until you turn them back on, so you have time to add a new tag. Using your tag or tapping Cancel stops the wait.",
    "What always works while locked?" to "Phone calls, your phone's alarm clock, your home screen, any apps in Always On, and your keyboards. $OTHER_CALLS That means every keyboard switched on in your phone's settings, also ones you installed yourself, such as HeliBoard. Voice typing works too, such as FUTO Voice Input, whether it's switched on as a keyboard or opens its own small window.",
    "How do I join a new Wi-Fi network while locked?" to "Tap \"$JOIN_WIFI\" on the Lock tab. Your phone's own Wi-Fi page opens, and you pick the network and type its password there, as always. The rest of Settings " +
        (if (BuildConfig.PLAY) "stays closed if \"$PROTECTION\" is on." else "stays closed.") + " $APP itself still can't go online, and doesn't see your networks or passwords.",
    "Why won't Settings open while locked?" to if (BuildConfig.PLAY) "That's because \"$PROTECTION\" is on: otherwise $APP could be switched off there. Only its Wi-Fi page still opens. Settings opens again when you unlock. You can turn this off in More Settings while your phone is unlocked."
        else "Otherwise $APP could be switched off there. Only its Wi-Fi page still opens. Settings opens again when you unlock.",
    "Can't I just use the website instead?" to "Not if your browsers are blocked too, and they are unless you tick them. $APP blocks whole apps, not single websites, because it never looks at what you read.",
    "What about videos in a small floating window?" to "When a lock starts, $APP closes floating videos and split screens from blocked apps. Some phones have their own kinds of pop-up window, which may stay open.",
    "What is Advanced Protection?" to "An Android security setting that is off unless you turn it on. From Android 17 it stops apps like $APP from blocking. The Lock tab warns you if it's on.",
    "Can I change settings while locked?" to "No. Unlock first, then change your modes and their times, or pause a mode for a while.",
    "Does changing the phone's clock end a lock?" to "No. $APP follows your phone's clock only while that is right to within a few minutes. Otherwise it keeps its own time, also without a connection, and tells you on the Lock tab. So changing the clock or time zone doesn't end a lock, make an unlock last longer or add emergency unlocks.",
    "Why is an app I just installed blocked?" to "Apps installed after you lock stay blocked until that lock is over, in every mode, even if you unlock for a few minutes in between. After that, each mode keeps it blocked until you tick it there.",
    "Which tags should I buy?" to "Any shop you like. We don't sell them. They cost very little and usually come in packs. Search for:\n" +
        "$TAG_SEARCH\n\n" +
        "Most other NFC tags and cards work too. A few change their ID with every tap and can't be used. $APP tells you if yours is one of them.",
    "How do I uninstall it?" to "Unlock your phone, then uninstall it like any other app. If Android refuses, " +
        (if (BuildConfig.PLAY) "turn off \"$PROTECTION\" in More Settings" else "search Settings for \"device admin\", switch $APP off there,") + " and try again.",
)

@Composable
fun HelpTab(a: MainActivity, state: State) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp),
) {
    Text("Help", style = MaterialTheme.typography.headlineSmall)
    Row2("How it works", "", "In three pictures, and what people ask most") { a.screen = Screen.GUIDE }
    Row2("Everything in detail", "", "Every part of $APP, and more questions") { a.screen = Screen.QUESTIONS }
    Row2("Permissions", "", "What $APP may do, and why") { a.screen = Screen.PERMISSIONS }
    Row2("Contact", "", "Report a problem or share an idea") { a.screen = Screen.CONTACT }
    Row2("About $APP", "", "What it's for, and why it's called that") { a.screen = Screen.ABOUT }
    // Last on purpose: easy to find, but not asking to be used.
    Row2("Emergency unlock", "", if (state.waitUntil != 0L) "Your phone unlocks at ${clock(state.waitUntil)}" else "If you can't get to your tag or code") { a.screen = Screen.EMERGENCY }
    VersionLine(a)
}

/** Small, as few people need them, but as tall as buttons, so they're easy to hit. */
@Composable
private fun VersionLine(a: MainActivity) = Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
    @Composable
    fun Link(name: String, screen: Screen) = Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable { a.screen = screen }.heightIn(min = 48.dp).padding(horizontal = 10.dp), Alignment.Center) {
        Text(name, color = Muted, textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.bodySmall)
    }
    Text("$APP ${BuildConfig.VERSION_NAME}", color = Muted, style = MaterialTheme.typography.bodySmall)
    Link("Privacy policy", Screen.PRIVACY)
    Link("Licenses", Screen.LICENSES)
}

@Composable
fun ContactPage(a: MainActivity, state: State) = Page("Contact", "Found a problem or have an idea? This opens your email app, with your $APP and Android versions and phone model filled in. You see everything before you send it. $APP itself sends nothing.") {
    Text(CONTACT)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { a.email(CONTACT) }) { Text("Send feedback") }
        OutlinedButton(onClick = { a.copy(CONTACT) }) { Text("Copy address") }
    }
    if (state.locked) Text("If your email app is blocked, unlock your phone first.", color = Muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun AboutPage() = Page("About $APP", null) {
    Heading("Our mission")
    Text("$MISSION\n\n$ABOUT_APP", color = Muted)
    Heading("Why it's called $APP")
    Text(ABOUT_SKERRY, color = Muted)
    Text(TAGLINE, Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold)
    Text("Made by Patrick, one person, not a company.", color = Muted, style = MaterialTheme.typography.bodySmall)
    Text("Proudly from Portugal.", color = Muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun GuidePage() = Page("How it works", null) {
    HowItWorks()
    Heading("What people ask most")
    FIRST_QUESTIONS.forEach { (title, body) -> Foldout(title, body) }
}

@Composable
fun QuestionsPage() = Page("Everything in detail", "Tap a title to read more.") {
    GUIDE.forEach { (title, body) -> Foldout(title, body) }
    Heading("More questions")
    QUESTIONS.forEach { (title, body) -> Foldout(title, body) }
}

/** Typed on purpose, so a phone in a pocket can't unlock itself. Keyboards like to add a capital or a space. */
fun saysUnlock(typed: String) = typed.trim().equals("unlock", true)

@Composable
fun EmergencyPage(a: MainActivity, state: State) {
    var ask by remember { mutableStateOf(false) }
    var typed by remember(ask) { mutableStateOf("") }
    val left = state.emergencyLeft(Repo.month())
    val waiting = state.waitUntil != 0L
    // Only when nothing locks the phone: a lock comes first.
    val limits = !state.locked && remember(a.refresh, state) { Limits.allOver().isNotEmpty() }
    Page(
        "Emergency unlock",
        when {
            waiting -> "Your phone ${waitLabel(state.waitUntil)}, and then stays unlocked. Using your tag stops this wait."
            limits && left > 0 -> "Opens the apps that used up their time for today, if you can't get to your tag or printed code. They then have no limit until midnight."
            limits -> "You've used all $EMERGENCY_PER_MONTH for this month. The apps that used up their time open again at midnight."
            left > 0 -> "Unlocks your phone if you can't get to your tag or printed code."
            state.locked -> "You've used all $EMERGENCY_PER_MONTH for this month. For extreme emergencies, such as a lost tag, there is a last resort: your phone can unlock after a $WAIT_HOURS-hour wait."
            else -> "You've used all $EMERGENCY_PER_MONTH for this month."
        },
    ) {
        if (!waiting && left > 0) Text("$left of $EMERGENCY_PER_MONTH left this month.")
        if (waiting) Button(onClick = { Repo.update { it.cancelWait() } }) { Text("Cancel the wait") }
        else if (state.locked) Button(onClick = { ask = true }) { Text(if (left > 0) "Unlock without my tag" else "I've lost my tag") }
        else if (limits) { if (left > 0) Button(onClick = { ask = true }) { Text("Open them without my tag") } }
        else Text("The button appears here during a lock.", color = Muted)
    }
    if (ask && (state.locked || limits) && !waiting) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(if (limits) "Open them without your tag?" else if (left > 0) "Unlock without your tag?" else "Unlock in $WAIT_HOURS hours?") },
        text = {
            if (left > 0) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This uses one of your $EMERGENCY_PER_MONTH emergency unlocks for the month. To go ahead, type \"unlock\".")
                OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), placeholder = { Text("unlock") }, singleLine = true)
            } else Text(
                "Your phone will then stay unlocked, with your modes' times, driving and device locks switched off until you turn them back on. You can cancel at any time.",
            )
        },
        confirmButton = {
            TextButton(enabled = left == 0 || saysUnlock(typed), onClick = {
                ask = false
                Repo.update { if (limits) it.liftLimits(Repo.month(), SteadyClock.now(), Repo.zone()) else if (left > 0) it.emergencyUnlock(Repo.month()) else it.startWait(SteadyClock.now(), Repo.month()) }
                // The Lock tab says that it worked.
                if (left > 0) a.screen = Screen.HOME
            }) { Text(if (limits) "Open" else if (left > 0) "Unlock" else "Start the wait") }
        },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(if (limits) "Cancel" else "Stay locked") } },
    )
}

@Composable
fun Foldout(title: String, body: String) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel)
            .clickable(onClickLabel = if (open) "Close" else "Open") { open = !open }.padding(18.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f))
            Text(if (open) "−" else "+", color = Accent)
        }
        if (open) Text(body, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
}
