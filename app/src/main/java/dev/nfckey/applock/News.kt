package dev.nfckey.applock

/** The newest version in [NEWS]. A test fails when it's forgotten in a new one. */
const val NEWS_FOR = 41

/** What changed in each version, for people who update. Shown once, so keep it short, and start with what they'll notice. */
val NEWS = mapOf(
    NEWS_FOR to listOf(
        "Any mode can now turn on $QUIET, a dark screen${if (Gray.possible) " or black and white" else ""}. See \"While it's on\", on the mode's page.",
        "Locking by hand? If your time runs into a mode, you now see until when your phone stays locked.",
        "Going away? \"Pause for a bit\" is now right below a mode's times.",
        "Joining a Wi-Fi network with a password should work during a lock on more phones.",
        "Does your phone ask which app to use when you tap your tag? Remove the tag and add it again: ${BuildConfig.APP_NAME} can then write its name on it.",
        "Tap the time on the home screen to open your clock. Apps that find a lost phone always work.",
    ),
    39 to listOf(
        "New: Daytime, for the hours you're up. Add it under Modes, and tick the apps you need, such as maps and messages.",
        "Phone and Camera always work now. They're on your home screen with the apps you ticked for that mode, and the rest is under \"Always On\".",
        "Sleep can turn on Do Not Disturb and a dark screen.",
        "\"$LOCK_NOW\" on the Lock tab, and a tab for Settings.",
        "Something wrong? \"$REPORT\", in the Help tab.",
        "${Ideas.ALL.size} ideas in \"$PAUSE\", and blocking starts again by itself if ${BuildConfig.APP_NAME} ever stops.",
    ),
    34 to listOf(
        "Your printed QR code has a new look. Codes you already printed keep working.",
        "Camera on the island opens the camera, and no longer the last photo you looked at.",
        "When a surprise lock comes, the island says so.",
        "$PAUSE, under $EXTRAS, now comes with 100 ideas for something else to do. Your own come first.",
        "Moving to a new phone and saving your app list are now on one page in the Settings tab: \"$FILES\".",
    ),
    33 to listOf(
        "No printer? A QR code now also works from a computer screen. Under Tags, tap \"Print a QR code\", then \"Send to a computer\".",
        "Always On suggests chat apps too, such as WhatsApp. Your list stays the way you have it.",
        "The setup asks when your phone should lock, and new phones start with their texting app in Always On.",
    ),
    32 to listOf(
        "${BuildConfig.APP_NAME} is simpler now. Everything you set up works as before, and nothing is gone.",
        "Driving and $LISTEN moved from the Lock tab to Modes.",
        "Labs is now called $EXTRAS. The backup blocker is \"$STAY_ON\", and the Quick Settings button is \"$LOCK_BUTTON\". All are in the Settings tab.",
        "Activity starts with today in one sentence, and Help with three pictures and what people ask most.",
        "The setup has five steps, and shows what to tap to turn on app blocking.",
    ),
    31 to listOf(
        "Somewhere new during a lock? Tap \"$JOIN_WIFI\" on the Lock tab. The rest of Settings stays as it was.",
        "Activity shows how long you spent in each mode, day by day, and when. It counts from today.",
        "The Island home screen keeps your camera next to Phone, if it's in Always On or allowed in the mode that's on.",
        "New under $EXTRAS: $LIMITS. Pick an app and its time for each day. When that's used up, it stays closed until midnight.",
        "Settings has a new order: your tags come first, and $EXTRAS is at the bottom.",
        "Always On also suggests your notes app, for writing something down during a lock. Nothing is ticked for you.",
    ),
    30 to listOf(
        "Driving is now off until you turn it on, and the setup offers it, together with $LISTEN. Yours stays the way you have it.",
        "Always On says what needs to be in there to keep working: texts, WhatsApp calls and other alarm apps. $CALLS",
        "The setup, Help and Permissions are more exact, such as about what your car's screen may show.",
    ),
    29 to listOf(
        "Clearer words, and nothing works differently: the setup and Help now say the same about a lost tag or code. $WAY_OUT",
        "They also say sooner that your phone locks again by itself after you unlock it, unless you end the lock.",
        "Your Always On apps open in Hideaway too, as they always did. Now it says so.",
        "A QR code you print now says how to use it: $SCAN_HOW Codes you printed before still work.",
    ),
    28 to listOf(
        "Before app blocking is switched on, ${BuildConfig.APP_NAME} now says exactly what it sees and does, and asks if you agree. If yours is already on, nothing changes.",
        "The setup now starts with the apps that must always work, and explains tags and printed codes with pictures. To see it, or show it to someone: \"Setup, step by step\", in the Settings tab.",
        "The lock screens say that calls, alarms and your Always On apps still work, and a lock by hand says it lasts \"until you end it\".",
        "There's a privacy policy at the bottom of the Help tab.",
        "${BuildConfig.APP_NAME} also works on phones without NFC, with a printed QR code.",
        "If the backup blocker has to take over, a short message on the screen says so.",
    ) + if (BuildConfig.PLAY) listOf("Whether ${BuildConfig.APP_NAME} can be uninstalled during a lock is now your choice: see \"$PROTECTION\" in the Settings tab. If you had it on, it stays on.") else emptyList(),
    27 to listOf(
        "If it's time for a mode but it isn't locking, the Lock tab and the mode say why, such as \"Ended early\" or \"Paused\". You can start it again from the mode's page.",
        "The three ways to lock are together on the Lock tab: your tag, the icon and your QR code. Making a QR code moved from Labs to Tags, in the Settings tab.",
        "Many apps allowed? The Island home screen now has one line for the mode's apps, such as \"Outside apps\", and one for Always On.",
        "${BuildConfig.APP_NAME}'s code is public, and free software. See Licenses, at the bottom of the Help tab.",
    ),
    26 to listOf(
        "Printed QR codes, in Labs: give yours a name first. It then stays under Tags, so you can finish it later, or print it again if you lose the paper.",
        "Emergency unlock moved to the bottom of the Help tab and has its own page. It works the same.",
        "Settings is sorted into groups, and \"Headphones and speakers\" on the Lock tab is now called \"$LISTEN\".",
        "In Labs, \"Pause before an app\" is now called \"$PAUSE\", because that's when it works.",
        "Black and white during a lock is no longer offered on Samsung phones, because they stay in color. If it was on, it's off now.",
    ),
    25 to listOf(
        "Going out together? Open a planned outing and tap \"$INVITES\". They get a link that plans the same time on their phone, or helps them get ${BuildConfig.APP_NAME} first.",
        "\"Save\" is back where you set times or plan an outing. If you go back without saving, ${BuildConfig.APP_NAME} asks first. Names of modes and tags have it too.",
        "Swipe a planned outing or a mode's time to delete it, the way you delete a mode.",
        "The Help tab fits on one screen. Contact and About ${BuildConfig.APP_NAME} each have their own page now.",
    ),
    24 to listOf(
        "Plan an outing: open Outside under Modes and pick a day, a start and an end. Your phone then locks in Outside by itself, just that once.",
        "New in the Settings tab: Labs, for optional extras. All of them are off until you turn them on.",
        "Labs: a quiet pause of ${PauseActivity.MOMENT} seconds before the apps you choose, while your phone is unlocked. It can show ideas from your own list of things to do.",
        "Labs: your whole phone in black and white during a lock. For Android 15 and later, and not every phone goes along, so there's a button to try it.",
        "Your phone says \"mode\" after every mode's name, and names start with a capital, so it's always clear what is meant.",
        "Usage access also saves at what hour you use an app, for a fuller Activity tab later. Your activity is private and stays on this phone.",
        "Labs: print a QR code and scan it instead of tapping a tag.",
    ),
    23 to listOf(
        "There's a new ready-made mode, Outside, for a walk, a hike or a ride. You lock it yourself when you head out, and it suggests maps, trail apps, music and your camera. No trail app yet? It shows you a few.",
        "Help is tidier: the User guide and Common questions each have their own page.",
        "An emergency unlock now asks you to type \"unlock\" first, so your phone can't unlock itself in a pocket.",
        "During Sleep, ${BuildConfig.APP_NAME} and the Island home screen are always dark, also if you renamed Sleep.",
        "The Island home screen lists your apps only if they all fit above the waves. Otherwise they're behind \"Show all apps\".",
        "Voice typing that opens its own small window is never blocked anymore.",
    ),
    22 to listOf(
        "\"Setup, step by step\" no longer asks about the Island home screen once you've answered.",
        "Each mode's page counts its apps as extra, such as \"3 extra apps are allowed in Sleep.\", because your Always On apps open too.",
        "Always On moved from Modes to its own page on the Lock tab, because it also counts for driving and headphones.",
        "${BuildConfig.APP_NAME} now saves how long you use each app each day, for a fuller Activity tab later. It stays on this phone, and only happens with usage access on.",
    ),
    21 to listOf(
        "While unlocked, the Lock tab shows what comes next, such as \"Next scheduled lock: Sleep mode at 22:00.\" Surprise locks stay a surprise.",
        "Always On also suggests your texting app, which gets login codes too, and apps made for calling, such as Yolla.",
        "Headphones and speakers now have their own page on the Lock tab, next to Driving, with their apps. It lists only what plays sound, so no watches. Yours keep working as you set them up.",
        "Jellyfin is suggested there too.",
        "Where you choose apps, it's clearer which are allowed in that mode and which are in Always On.",
    ),
    20 to listOf(
        "New in the Settings tab: \"Save app list\". It makes a file that shows how your apps are sorted, where they're suggested and what you ticked. It goes nowhere unless you send it.",
        "Activity says more clearly how long you used the apps you allow during your locks.",
    ),
    19 to listOf(
        "Stranded is now called Hideaway. Its times and settings stay the same, and calls still come through. If you renamed yours, it keeps your name.",
        "Headphones now add their apps to the mode that's on. With Spotify allowed in Headphones, it opens during Work too while they're connected. Only Hideaway stays free of apps.",
        "Getting in your car locks your phone at once, even in the middle of a 15 or 30 minute unlock. Until you get out, only the apps you allowed under Driving open, whatever else is on.",
        "The Island home screen now shows the right apps as soon as the car, headphones or another mode changes them.",
        "A lock by hand now lasts until the next mode with set times starts. That mode then takes over, with its own apps and its own end.",
        "Locking by hand says more clearly that you only choose which mode's apps to allow, and how long the lock lasts.",
        "While locked, your phone says it in full: \"Locked in Work mode until 17:00.\"",
        "Making your own mode starts with its name, and no longer suggests apps, as nobody can tell what the mode is for.",
        "Sleep also suggests music apps that have podcasts or audiobooks, such as Spotify.",
        "Driving no longer suggests ride, hiking or headphone apps, such as Uber, Komoot and Soundcore. If one is ticked there already, it stays until you untick it.",
    ),
    18 to listOf(
        "Locking by hand now asks which mode to use each time, also soon after an unlock. Before, it could keep using the last one.",
        "Headphones locks only while your headphones are connected. It's no longer a choice when you lock by hand.",
        "The ready-made Weekend now locks by surprise, 3 hours a day. A Weekend you already have stays as it is.",
        "Surprise modes, such as Hideaway and Weekend, take turns and never lock at the same time. Their totals add up, and setting one up says so.",
        "When Hideaway interrupts Work, your phone names only Hideaway until it's over. Then Work goes on.",
        "In Work and Weekend, all your apps are in one list again, without \"Distracting apps\" and \"Tick all\".",
        "Sleep suggests only podcast and audiobook apps. Headphones also suggests the apps of the big headphone brands.",
        "While locked, the Lock tab no longer invites you to unlock either.",
        "You can now delete your last mode too, and start over.",
    ),
    17 to listOf(
        "Times now follow the clock you see on your phone, even if it runs a few minutes fast or slow.",
        "While locked, the Island home screen no longer invites you to unlock. A lock by hand says it has no end time.",
        "Setting up a mode goes straight on: first its times, then its apps. It's added when you press \"Done\".",
        "Nothing needs saving anymore: new times count once you leave their page. Every page has a back arrow at the top.",
        "There's a new ready-made mode, Weekend, for Saturday and Sunday.",
        "Going away? Open a mode and tap \"Pause\" to keep it from locking by itself for 1 to $MAX_DAYS_OFF days. It replaces the switch there.",
        "The Island home screen now comes with every lock. If many apps stay open, they're behind \"Show all apps\".",
    ),
    16 to listOf(
        "Each mode now holds its own times, together with its apps.",
        "Need different hours on some days? Open the mode and tap \"Add another time\".",
        "Two modes can't lock at the same hours anymore, except Hideaway, which locks by surprise.",
    ),
    15 to listOf(
        "Locking by hand follows the times that are on, and ends when they do. At any other moment, ${BuildConfig.APP_NAME} asks which mode to use.",
        "Each mode has one list: tick the apps to allow. Your modes still block the same apps, but apps you install from now on stay blocked until you tick them.",
        "After you unlock, you see only your choices: 15 minutes, 30 minutes, or ending the lock early.",
    ),
)

/** For someone coming from version [last], who may have passed over a few. */
fun newsSince(last: Int) = NEWS.filterKeys { it > last }.toSortedMap(reverseOrder()).values.flatten()
