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
private const val ABOUT_APP = "Your home screen becomes a quiet page with only the apps you chose. To get everything back, you walk to the tag or printed code you put in another room.\n\n" +
    "It has no ads and no accounts, and it can't go online. What it saves stays on your phone."
private const val ABOUT_SKERRY = "A skerry is a small, rocky island, set apart by the sea, where seals rest and seabirds nest. $APP puts you on your own private island: somewhere quiet, with only what you need.\n\n" +
    "The word comes from Orkney and Shetland, the islands off the north of Scotland, and before that from the Vikings' Old Norse \"sker\". Norway, Sweden and Finland have thousands of them, and you'll find them in Scotland, Ireland, Alaska and on other rocky coasts around the world.\n\n" +
    "Heather, the plant that turns Scotland's hills and islands purple in late summer, grows along those same coasts. $APP's colors come from it."
const val TAGLINE = "Turn your phone into a simple phone."

const val TAGS = "Tags and QR codes"
const val REPORT = "Report a problem"

/** Public, and made only for this app. */
const val CONTACT = "skerryapp@fastmail.com"

// Keep these in step with the app: read through both lists whenever a feature is added or changed.
private val GUIDE = listOf(
    "What you need" to "Something to unlock with, that isn't on your phone. Keep it somewhere you have to walk to. There are two kinds, they work the same, and you can use both:\n\n" +
        "• Print a code. Free. You scan it with your phone, on paper or from a computer screen. It works on every phone.\n" +
        "• Use a tag. $TAG_WHAT On metal, like a fridge, use one made for metal.\n\n" +
        "You find both under \"$TAGS\", in the Settings tab.",
    "Daytime" to "For the hours you want a simple phone during the day: Phone, Camera and the apps you need then, such as messages and maps. Every other app is blocked. The setup starts with 9 to 5 from Monday to Friday, and you pick what suits you.\n\n" +
        "To change it, open Modes, then Daytime. Tap a time to change its days and hours, or \"Add another time\" for other hours on some days. Your apps for the day are on the same page. On a new phone, your texting app and music are ticked for you.\n\n" +
        "Your other modes take over during their own hours. After that, Daytime goes on.",
    "Sleep" to "For the night, with only the few apps you need then, or none at all. You pick its days and hours in the setup, and can change them under Modes, then Sleep, where you also tick your apps for the night. Where Daytime begins and ends right when Sleep does, it moves along, so there's no gap. A new Sleep is quiet and dark: see \"While it's on\" below.",
    "While it's on" to "Every mode can do more than block apps. On a mode's page, under \"While it's on\", you find:\n\n" +
        "\"$QUIET\" silences your phone, also calls and the apps you allow. Alarms still ring, and music and podcasts still play. Notifications come in without a sound. You choose who can still call: your favorite contacts, all contacts, anyone or nobody. Someone who calls twice within 15 minutes gets through too, unless you chose nobody. That choice is the same for all modes. It stays on during a short unlock. Your phone's own Do Not Disturb settings don't change.\n\n" +
        "\"$DARK\" turns $APP and its home screen dark. From Android 15, the rest of your phone can follow, but not every phone goes along with it.\n\n" +
        (if (Gray.possible || Samsung.phone) "\"$GRAY\" takes the colors away from your whole phone. They come back when you unlock, and in the car, where you need them for the map. Not every phone goes along with it: tap \"Try it\" to see.\n\n" else "") +
        (if (Samsung.phone) "On a Samsung phone, the dark screen and black and white each need one step from you: Samsung's own screen opens with everything filled in, and you tap Save. That makes a routine in Samsung's Modes and Routines, which $APP turns on and off with your modes, also when you change their times. To get rid of it, delete it there. If your phone doesn't offer this, $APP doesn't either.\n\n" else "") +
        "Android asks you to allow $APP Do Not Disturb access for this. $APP doesn't see who calls you.",
    "Lock and unlock" to "Your phone locks by itself at the times you set. You can also lock it yourself:\n" +
        "• Tap \"$LOCK_NOW\" on the Lock tab, or $APP's button in the panel you swipe down\n" +
        "• Tap your tag, or scan your printed code\n\n" +
        "Then pick a mode and how long. It remembers what you chose last time. If that time runs into the hours of a mode, you see until when your phone really stays locked. If that mode has no times yet, $APP offers to do the same every day.\n\n" +
        "Only your tag or printed code unlocks your phone before the time is up. Tap the tag, or tap \"$SCAN\" on the Lock tab. $AGAIN\n\n" +
        "A lock of your own ends when you chose, or sooner if a mode with set times starts: that one takes over, with its own apps and its own end. A surprise lock only interrupts it, and yours goes on afterwards.\n\n" +
        "In the middle of a mode's own hours, after you ended it early, the button says \"Back to my schedule\". It locks in that mode again, until its usual end.\n\n" +
        "While unlocked, the Lock tab shows what comes next, such as \"Sleep mode starts at 10:00 PM.\" It never mentions surprise times.\n\n" +
        "Without a tag or a printed code, nothing ever locks your phone. You can still set everything up first: it's kept, and starts once you add one.",
    FIRM to (if (BuildConfig.PLAY) "With \"$PROTECTION\" on, you can't switch $APP off or uninstall it during a lock, and your phone's Settings stay closed, except for Wi-Fi. The setup asks if you want this, and it's in the Settings tab, where you can turn it on or off while your phone is unlocked. With it off, $APP blocks your apps just the same, but it can be switched off or uninstalled in the middle of a lock."
        else "During a lock, your phone's Settings stay closed, except for Wi-Fi, so you can't switch $APP off there. You can't uninstall it either, once you've turned on Device admin, which the setup asks for and the Settings tab shows with a red mark while it's off. To turn it off again, unlock and search your phone's Settings for \"device admin\".") + " Android itself always has the last word, so no app can promise more than that." + " $LOST\n\n" +
        "Both are for emergencies, also when your tag is just too far away, and you find them under \"Emergency unlock\", at the bottom of the Help tab. You can start the wait once all $EMERGENCY_PER_MONTH emergency unlocks are used up, and your phone unlocks when it's over.",
    "After you unlock" to "Right after the tap, $APP asks how long to unlock: ${minutesLabel(DEFAULT_UNLOCK)}, ${minutesLabel(30)}, or end the lock early. If you don't choose, it's ${minutesLabel(DEFAULT_UNLOCK)}. If the lock itself ends before that, it says so.\n\n" +
        "Ending it early ends only the lock you're in. Later times, driving, headphones and speakers still lock your phone, and so do surprise times.\n\n" +
        "Changed your mind? A mode you ended early shows \"Ended early\" under Modes, with when it locks again. Tap \"Back to my schedule\" on the Lock tab, and it runs until its usual end.\n\n" +
        "Connecting to your car ends a ${DEFAULT_UNLOCK} or 30 minute unlock right away. Everything else, headphones too, waits until the time is up.",
    "Choose apps" to "Open Modes, then a mode, and tick the apps to allow. Every other app is blocked while that mode locks your phone, and so is any app you install later, until you tick it.\n\n" +
        "An app that is in Always On says so below its name. It opens anyway, and is under \"Always On\" on your home screen. Tick it here too, and during this mode it's in the main list. The apps you allowed come first, and the phone's own apps are at the bottom, under \"System apps\". Some modes also have \"Suggested\" at the top. Sleep suggests podcast and audiobook apps, and Daytime suggests what people often need while they're up, such as maps, weather and notes. Phone and Camera are in none of the lists, because they always work.",
    "Modes" to "A mode says when your phone locks and which extra apps open then. Modes run by themselves, so there's nothing to switch.\n\n" +
        "Most people need only two: Daytime and Sleep. Want another one, such as for work? Tap \"Your own mode\" and pick a name, hours and apps. Daytime steps aside during its hours, and goes on afterwards. It can also lock by surprise.\n\n" +
        "Two modes with set times can't share the same hours, so it's always clear which one is on. If they would, the page says which hours still fit, or lets you change the other mode. Only Daytime can share: it gives way to the others. Surprise times may interrupt another mode, which goes on afterwards. Then only the apps that both allow open.\n\n" +
        "In the car, Driving replaces every other mode until you get out. Headphones and speakers add their apps to the mode that's on.\n\n" +
        "To delete a mode, swipe it in the list, or open it and tap the trash can next to its name. Its times go with it. There is always one mode: if you delete the last one, Daytime comes back, without times. Daytime itself can only be deleted while you have another mode.\n\n" +
        "Did you have a ready-made mode, such as Work or Hideaway? It stays the way you set it up.",
    "Always On" to "On the Lock tab. $ALWAYS_IS They're never blocked, and their notifications never hidden, whatever locks your phone. On your home screen they're under \"Always On\", which opens when you tap it.\n\n" +
        "Most people need only a few. Apps for the day, such as maps or messages, go in Daytime instead, and apps for the night in Sleep. To see an Always On app in the main list, tick it there as well.\n\n$CALLS $OTHER_CALLS",
    LOCK_BUTTON to "Add it from the Settings tab. Swipe down and tap it to lock. During a lock, it opens the camera to scan your code, if you printed one. Press and hold it to open $APP.\n\nTo make it bigger or smaller, or remove it, tap \"$LOCK_BUTTON\" in the Settings tab for the steps.",
    "When a mode locks" to "Open Modes, then a mode. Its times are at the top, above its apps. Press \"Save\" when they're right. If they can't work, it says why. Switches and ticked apps count right away, without saving.\n\n" +
        "For other hours on some days, such as a later bedtime on Friday, tap \"Add another time\". To delete a time, swipe it, or open it and tap \"Delete this time\".\n\n" +
        "A new time can also be a surprise. That splits a total, such as 2 hours a day, into locks you don't see coming, inside the hours you pick. None is longer than the longest single lock you set. Time you skip with your tag isn't added back. If two modes lock by surprise, they take turns, and their totals add up.\n\n" +
        "If you set times in the middle of their hours, $APP asks whether to lock now or in ${minutesLabel(DEFAULT_UNLOCK)}, so you can finish what you're doing.\n\n" +
        "\"Pause for a bit\", below a mode's times, keeps the mode from locking by itself for 1 to $MAX_DAYS_OFF days, such as for a vacation. You can still lock with it yourself. It goes on by itself after that, or when you tap \"Resume now\".",
    "Driving" to "Built in, and off until you turn it on, under Modes. Once it's on, your phone locks by itself when it connects to your car or Android Auto, and opens only the apps ticked under Driving. Your car navigation, music, audiobook, podcast and radio apps are ticked for you. The ones you install later are at the top of the list, under \"Suggested\". It unlocks when the car disconnects. In the middle of another lock, such as Work, Driving takes its place: only your driving apps open, and Work carries on when you get out.\n\n" +
        "To pick your car, open Modes, then Driving, and tick it under \"Your car's Bluetooth\". Android Auto works without this, by cable or wirelessly. Getting in the car locks your phone at once, even if you unlocked it for ${minutesLabel(DEFAULT_UNLOCK)} or ${minutesLabel(30)} just before. If you're a passenger, unlocking needs a tag you have with you, such as a spare on your keys. Tap it once the car has connected and choose \"End Driving\". It stays unlocked for the rest of that drive.\n\n" +
        "You can pause Driving for 1 to $MAX_DAYS_OFF days, or keep it off. Apps on the car's own screen aren't blocked on Android 13 and later. On an older phone, or while \"$STAY_ON\" has taken over, allow the ones you use there under Driving too.",
    LISTEN to "Under Modes, below Driving. Off until you pick a device. Tick your headphones or a speaker, and your phone locks while one of them is connected and opens only the apps ticked on the same page. Your music, podcast, audiobook and radio apps are ticked for you, and other apps that play sound and those of the big headphone brands are under \"Suggested\".\n\n" +
        "During another mode, these apps open on top of that mode's own, by themselves. When you disconnect, only that mode's apps stay open.\n\n" +
        "The list shows only devices that play sound, so no watches. If yours is missing, tap \"Show all devices\". Cars have their own page, called Driving. You can pause it for up to $MAX_DAYS_OFF days, or untick a device to stop using it. Because it needs a device, it isn't offered when you lock by hand.",
    "Tags" to "In the Settings tab, under \"$TAGS\". Add as many as you like and name them, such as Fridge or Closet. Any of them locks and unlocks this phone.\n\nIf a tag is empty, $APP offers to write its own name on it. Hold the tag against your phone until it says \"Done\". Your phone then opens $APP right away, and doesn't ask which app to use. Nothing else is written, and a tag that already holds something is never changed. Did you add an empty tag before version 0.33, and does your phone keep asking? Remove it here and add it again.\n\nNo tag? Tap \"$PRINT\" there and use that instead. Your codes are listed here too, also while they aren't finished yet.",
    QR to "A square pattern that your camera reads, and another way to lock and unlock. In the Settings tab, open \"$TAGS\" and tap \"$PRINT\". Give your code a name, and $APP makes one that you print, on paper or a sticker. Then tap \"Scan to finish\" and scan the printed one. From then on it works like a tag. Before that it does nothing, so a code that never got printed can't lock you out.\n\nNo printer? Tap \"Send to a computer\", such as in an email to yourself. Open the picture on that computer and scan it from the screen. Keep it there, and delete it from your phone, also from the message. A computer you have to walk to works best. Turn its screen up if it's too dark to scan.\n\nWant to do it later? Leave the page, or tap \"Save and finish later\". The code waits there until you finish or remove it.\n\nTo use it, open $APP and tap \"$SCAN\" on the Lock tab. The page you print says so too. The camera is on only while you scan, and it works without a connection.\n\n" +
        "Lost the paper? Open \"$TAGS\", tap \"Show code\" and print or send it again. That works only while your phone is unlocked: during a lock, $APP never shows, saves, sends or prints a code. A code you scanned before version 0.23 can't be printed or sent again, nor can one that came with a setup from another phone. Make a new one instead, and remove the old one there.\n\n" +
        "A real tag is stronger. A photo of the code unlocks your phone just as well, so don't keep one, and delete the picture if you saved or sent it.",
    ISLAND to "A quiet home screen while your phone is locked. It's on from the start, and you can switch it on or off in the Settings tab. Going home then shows only the time, what your phone is locked with, whether that was a surprise lock, Phone, Camera, and the apps you ticked for that mode. What else works in every mode is under \"Always On\": your Always On apps, Clock and $APP. Tap it to open or close it. Tap the time to open your clock. In the car, Camera moves to \"Always On\" too. The camera always opens ready for a photo. To look at photos you took, allow your gallery app too. " +
        "It works over any home screen app and changes nothing in it.",
    STAY_ON to "Android can switch off app blocking by itself, though it rarely does. Turn on \"$STAY_ON\" in the Settings tab, and $APP keeps blocking anyway and warns you.",
    "Hide notifications" to "In the Settings tab. Hides notifications from blocked apps while you're locked. They come back, without a sound, when you unlock or when the app isn't blocked anymore. After a short unlock, the ones you haven't cleared are hidden again.\n\n" +
        "Android itself holds them. $APP keeps only the count, not what they say. If you restart your phone during a lock, Android drops them, and only the count is left.",
    "Appearance" to "In the Settings tab. Choose light or dark colors, or follow your phone. You can change it during a lock too.\n\n" +
        "To have it dark only at night, turn on \"$DARK\" on the page of Sleep, under Modes.",
    "Move to a new phone" to "In the Settings tab, under \"$FILES\". Put your setup in a file, copy it to the new phone and load it there. Your modes and their times, driving, headphones, extras and tags come along. You can't load a setup while locked.",
    "Save app list" to "In the Settings tab, under \"$FILES\". Makes a text file with the apps on your phone, whether they're under \"Your apps\" or \"System apps\", where $APP suggests them, and which modes you ticked them in. Use it to see what's sorted wrongly, or send it along with your feedback. Your tags, times and devices aren't in it, and it goes nowhere unless you send it.",
    EXTRAS to "At the bottom of the Settings tab. Things to try, some of them still being tried out. All of them are off until you turn them on.",
    PAUSE to "Under Extras. For the apps you open without thinking while your phone is unlocked. Tick them there. Your Always On apps aren't in the list, as they should never have to wait. Opening one you ticked shows a quiet screen for ${PauseActivity.MOMENT} seconds, and then you choose \"Open\" or \"Not now\". If you go back to that app within 5 minutes, it opens right away.\n\n" +
        "It also shows one thing to do instead, such as \"Water a plant\". $APP comes with ${Ideas.ALL.size} ideas that take turns. On the same page you can write your own, such as \"Call a friend or family member\". A new one of yours comes up first. After that, about one in four is yours, with \"Your idea\" above it.\n\n" +
        "It never holds up a call, also not one through an app like WhatsApp. It's off during a lock and in the car: apps are then either blocked or open. $APP keeps a note on this phone of when the screen came up and what you chose, for a fuller Activity tab later.",
    LIMITS to "Under Extras. Give an app a set time for each day, such as 30 minutes. Once it's used up, that app stays closed until midnight, and the rest of your phone works as always. $APP needs usage access for this, to know how long the app was open today.\n\n" +
        "Need a little longer? When the app is closed and says it's done for today, tap your tag, or tap \"$SCAN\" there, and it opens for ${minutesLabel(DEFAULT_UNLOCK)} more. Without your tag or code, an emergency unlock lifts all limits until midnight.\n\n" +
        "You can always make a limit shorter. More time, or no limit, counts from tomorrow, also if you put the app in Always On. Just made the limit? Then you have 5 minutes to change your mind.\n\n" +
        "Phone calls, your alarm clock and Always On apps have no limit, and neither does anything while Driving is on. During a lock, the lock decides first: an app it allows still has its limit. Without a tag or a printed code, no app is limited. A limit doesn't close your phone's Settings, so it's a firm reminder, not a lock.",
    "Activity" to "$COMPARE Look at it by day or by week.\n\n" +
        "Under \"Days\", tap a day to see how long your phone was locked in each mode, such as \"Daytime, 2 h 10 min\", and tap a mode to see when. If two modes lock at the same time, that time counts for both. It only shows locks that have been, never one that's coming. $APP keeps this from version 0.28 on.\n\n" +
        "Once a day, $APP also saves which apps you used the day before, how long, at what hour, and whether your phone was locked. A later version can then show you more. That part stops if you switch off usage access.\n\nYour locks, breaks and early endings are recorded too, with their times. All of it is private and stays on this phone, unless you send a report yourself.",
    REPORT to "In the Help tab, when something doesn't work as it should. Write what went wrong, and \"Open my email\" fills in an email in your own email app, with a report: your phone model, what is switched on, your modes and times, your locks and pauses of the last two weeks, and any errors. Each time it's a new one, with everything up to that moment. You can read it first. No email app, or it doesn't open? Copy the report, or save it as a file, and send it your own way.\n\n" +
        "Names of apps, and of modes you made yourself, are only in it if you switch on \"Include app names\". What notifications say, your tags and codes, and names of devices are never in it, and neither are surprise times still to come. Nothing is sent until you press send. $APP can't see whether you did, so it asks afterwards. Say yes, and what you wrote is cleared.",
)

/** What most people ask first. */
private val FIRST_QUESTIONS = listOf(
    "I can't lock my phone, I have apps I need" to "They stay open. $CALLS So do the apps you mark as Always On, on the Lock tab, like a smoke alarm or a security camera. Apps for the day, such as maps or messages, you tick in Daytime.",
    "Can I lock myself out for good?" to "No. Your tag or printed code always unlocks your phone. $LOST Phone calls, your phone's alarm clock and your camera work the whole time. And nothing ever locks your phone until you've added a tag or a printed code yourself.",
    "I lost my tag or printed code, or left it somewhere" to "Open \"Emergency unlock\", at the bottom of the Help tab. It asks you to type \"unlock\", so that it never happens by accident. You can also use one when your tag is just in another place. You get $EMERGENCY_PER_MONTH each calendar month, and your phone won't lock again after ${minutesLabel(DEFAULT_UNLOCK)} as it does with a tag. Adding a second tag as a spare is a good idea.",
    "Nothing happens when I tap my tag" to "Wake and unlock the screen first, and check that NFC is on. Hold the tag still against the upper half of the phone's back. A thick or metal case can get in the way.",
    "Blocked apps still open" to "Look at the Lock tab. If app blocking has been switched off, a card there takes you to the right switch. Also check that the app isn't ticked in the mode that locks your phone, and isn't in Always On.",
    "What can $APP see about me?" to "It sees which apps are on your screen, including floating windows, but doesn't look at what is in them. If you hide notifications, it counts them without keeping what they say. If you switch on usage access, it saves which apps you use, how long and at what hour. The camera is used only while you scan a printed code, and no picture is kept. $APP has no internet access and no account, so everything stays on this phone, except what you send yourself, such as a report or an invite. Permissions, on the Help tab, explains each one, and the Privacy policy, at the bottom of that tab, has the whole story.",
)

private val QUESTIONS = listOf(
    "Is a lock the same as my screen lock?" to "No. Your PIN, pattern or fingerprint stays as it is, and $APP never asks for it. When $APP says your phone is locked, it means that only the apps you chose still open. You can turn on your screen, see the time and make calls as always.",
    "Why not just use Do Not Disturb or another app blocker?" to "Those can be switched off in seconds, right on your phone. With $APP, you have to get up and walk to your tag or printed code.",
    "What if I run out of emergency unlocks?" to "This is the last resort, for extreme emergencies: open \"Emergency unlock\", at the bottom of the Help tab, and tap \"I've lost my tag\". That button appears once your emergency unlocks are used up. Your phone unlocks $WAIT_HOURS hours later and stays unlocked. Your modes' times, driving and device locks are switched off, not deleted, until you turn them back on, so you have time to add a new tag. Using your tag or tapping Cancel stops the wait.",
    "What always works while locked?" to "Phone calls, your phone's alarm clock, your camera, your home screen, any apps in Always On, your keyboards, and the apps that find a lost phone: Google's Find Hub and Samsung Find. Those are in none of the lists, and a tap on their notification opens them. $OTHER_CALLS That means every keyboard switched on in your phone's settings, also ones you installed yourself, such as HeliBoard. Voice typing works too, such as FUTO Voice Input, whether it's switched on as a keyboard or opens its own small window.",
    "How do I join a new Wi-Fi network while locked?" to "Tap \"$JOIN_WIFI\" on the Lock tab. Your phone's own Wi-Fi page opens, and you pick the network and type its password there, as always. If a page closes there that you need, tell us with \"$REPORT\". The rest of Settings " +
        (if (BuildConfig.PLAY) "stays closed if \"$PROTECTION\" is on." else "stays closed.") + " $APP itself still can't go online, and doesn't see your networks or passwords.",
    "Why won't Settings open while locked?" to if (BuildConfig.PLAY) "That's because \"$PROTECTION\" is on: otherwise $APP could be switched off there. Only its Wi-Fi page still opens. Settings opens again when you unlock. You can turn this off in the Settings tab while your phone is unlocked."
        else "Otherwise $APP could be switched off there. Only its Wi-Fi page still opens. Settings opens again when you unlock.",
    "Can't I just use the website instead?" to "Not if your browsers are blocked too, and they are unless you tick them. $APP blocks whole apps, not single websites, because it never looks at what you read.",
    "What about videos in a small floating window?" to "When a lock starts, $APP closes floating videos and split screens from blocked apps. Some phones have their own kinds of pop-up window, which may stay open.",
    "What is Advanced Protection?" to "An Android security setting that is off unless you turn it on. From Android 17 it stops apps like $APP from blocking. The Lock tab warns you if it's on.",
    "Can I change settings while locked?" to "No. Unlock first, then change your modes and their times, or pause a mode for a while.",
    "Does changing the phone's clock end a lock?" to "No. $APP follows your phone's clock only while that is right to within a few minutes. Otherwise it keeps its own time, also without a connection, and tells you on the Lock tab. So changing the clock or time zone doesn't end a lock, make an unlock last longer or add emergency unlocks.",
    "Why is an app I just installed blocked?" to "Apps installed after you lock stay blocked until that lock is over, in every mode, even if you unlock for a few minutes in between. After that, each mode keeps it blocked until you tick it there.",
    "Which tags should I buy?" to "Any shop you like. We don't sell them. They cost very little and usually come in packs. Shops call them NFC tags. Search for:\n" +
        "• \"NTAG215 stickers\" for a wall, a desk or a drawer\n" +
        "• \"NTAG215 key fob\" for a hook or a bag\n" +
        "• \"on-metal NFC tag\" for a fridge or anything metal\n\n" +
        "Most other NFC tags and cards work too. A few change their ID with every tap and can't be used. $APP tells you if yours is one of them.",
    "How do I uninstall it?" to "Unlock your phone, then uninstall it like any other app. If Android refuses, " +
        (if (BuildConfig.PLAY) "turn off \"$PROTECTION\" in the Settings tab" else "search Settings for \"device admin\", switch $APP off there,") + " and try again.",
)

@Composable
fun HelpTab(a: MainActivity, state: State) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp),
) {
    Text("Help", style = MaterialTheme.typography.headlineSmall)
    Row2("How it works", "", "In three pictures, and what people ask most") { a.screen = Screen.GUIDE }
    Row2("Everything in detail", "", "Every part of $APP, and more questions") { a.screen = Screen.QUESTIONS }
    Row2(REPORT, "", "Something doesn't work as it should") { a.screen = Screen.REPORT }
    Row2("Contact", "", "Ask something, or share an idea") { a.screen = Screen.CONTACT }
    Row2("Permissions", "", "What $APP may do, and why") { a.screen = Screen.PERMISSIONS }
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
fun ContactPage(a: MainActivity, state: State) = Page("Contact", "A question or an idea? This opens your email app, with your $APP and Android versions and phone model filled in. You see everything before you send it. $APP itself sends nothing.") {
    Text(CONTACT)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { a.email(CONTACT) }) { Text("Write to us") }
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
