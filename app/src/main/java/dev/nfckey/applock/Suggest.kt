package dev.nfckey.applock

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Telephony
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random
import org.xmlpull.v1.XmlPullParser

/** Ready-made modes. Picking one never locks anything: its schedule still has to be set up and finished. Driving and Headphones are built in instead: see [State.builtIn]. */
enum class Suggestion(val title: String, val about: String, private val days: Set<DayOfWeek>, private val from: Int, private val to: Int, private val total: Int = 0, private val longest: Int = 45, /** Older ones aren't offered anymore. Whoever has one keeps it. */ val offered: Boolean = true) {
    SIMPLE("Daytime", "The apps you need while you're up.", DayOfWeek.entries.toSet(), 8 * 60, 22 * 60),
    SLEEP("Sleep", "The few apps you need at night.", DayOfWeek.entries.toSet(), 22 * 60, 8 * 60),
    FAMILY("Family", "Time together, without your phone in the way.", setOf(DayOfWeek.SUNDAY), 9 * 60, 16 * 60, offered = false),
    MORNING("Morning", "Start your day before your phone does.", DayOfWeek.entries.toSet(), 8 * 60, 9 * 60, offered = false),
    WORK("Work", "Keep your mind on your work.", DayOfWeek.entries.take(5).toSet(), 9 * 60, 17 * 60, offered = false),
    WEEKEND("Weekend", "", setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), 9 * 60, 21 * 60, 180, 45, false),
    OUTSIDE("Outside", "", setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), 9 * 60, 17 * 60, offered = false),
    HIDEAWAY("Hideaway", "", DayOfWeek.entries.toSet(), 9 * 60, 21 * 60, 120, 30, false);

    fun schedule(mode: String) = Schedule(UUID.randomUUID().toString(), days, from, to, total, longest, Random.nextLong(), mode)
}

/** Daytime fills the time you're awake. */
fun State.suggested(s: Suggestion, mode: String): Schedule {
    val sleep = schedules.find { it.once == null && !it.random && !it.always && mode(it.mode).isSleep }
    return s.schedule(mode).let { if (s == Suggestion.SIMPLE && sleep != null) it.copy(from = sleep.to, to = sleep.from) else it }
}

/** Daytime, when it's all there is. It can't be deleted then, as it would come right back: see [orSimple]. */
fun State.onlySimple(mode: Mode) = modes.size == 1 && mode.isSimple

/** There is always a mode to lock with: without any other, it's Daytime. */
fun State.orSimple() = if (noMode) copy(modes = listOf(Mode(FIRST_MODE, Suggestion.SIMPLE.title, suggestion = Suggestion.SIMPLE.name)), selected = FIRST_MODE) else this

/** What the setup asks about: Daytime and Sleep, whichever isn't there yet. */
fun State.withDayAndNight() = listOf(Suggestion.SIMPLE to Mode::isSimple, Suggestion.SLEEP to Mode::isSleep).fold(orSimple()) { s, (made, isIt) ->
    if (s.modes.any(isIt)) s else s.copy(modes = s.modes + Mode(UUID.randomUUID().toString(), made.title, suggestion = made.name))
}

/** Whether both have their hours, so that there is nothing left for the setup to ask about them. */
val State.hasDayAndNight get() = listOf(Mode::isSimple, Mode::isSleep).all { isIt -> modes.any { isIt(it) && times(it).isNotEmpty() } }

/** What the setup makes of two times: Daytime from [up] to [bed], and Sleep for the rest. */
fun State.dayAndNight(up: Int, bed: Int, now: Long, zone: ZoneId): State = withDayAndNight().run {
    val day = modes.first { it.isSimple }
    val night = modes.first { it.isSleep }
    copy(schedules = schedules.filter { it.once != null || mode(it.mode).id !in setOf(day.id, night.id) })
        .saveSchedule(Suggestion.SIMPLE.schedule(day.id).copy(from = up, to = bed), now, zone).saveSchedule(Suggestion.SLEEP.schedule(night.id).copy(from = bed, to = up), now, zone)
}

/** Saves times you changed. Where Daytime fitted right around Sleep, it still does: a new bedtime is also when the day ends. */
fun State.changeTimes(s: Schedule, now: Long, zone: ZoneId): State {
    val old = schedules.find { it.id == s.id }
    val day = schedules.find { old != null && !s.random && !old.random && mode(s.mode).isSleep && mode(it.mode).isSimple && !it.random && it.once == null && it.days == old.days && s.days == old.days && it.from == old.to && it.to == old.from }
    return saveSchedule(s, now, zone).let { if (day == null || s.from == s.to) it else it.saveSchedule(day.copy(from = s.to, to = s.from), now, zone) }
}

/** The ready-made modes you don't have yet. */
fun State.suggestions() = Suggestion.entries.filter { s -> s.offered && modes.none { it.suggestion == s.name || it.name == s.title } }

val Mode.own get() = suggestion == OWN

/** Older modes don't say what they were made from, so those go by name. */
private fun Mode.madeFrom() = Suggestion.entries.find { if (suggestion.isEmpty()) it.title == name else it.name == suggestion }

/** What it's for, if it came ready-made. */
val Mode.line get() = madeFrom()?.about

/** The ready-made Sleep, also under another name. */
val Mode.isSleep get() = madeFrom() == Suggestion.SLEEP

val Mode.isSimple get() = madeFrom() == Suggestion.SIMPLE

/** The ready-made Outside, also under another name. */
val Mode.isOutside get() = madeFrom() == Suggestion.OUTSIDE

/** Says that a mode was made from scratch, so that one you call "Sleep" isn't taken for the ready-made one. */
const val OWN = "OWN"

/** Whether a new mode could be called this. */
fun State.nameFree(name: String) = name.isNotBlank() && ((if (noMode) emptyList() else modes) + builtIn).none { it.name.equals(name.trim(), true) }

/** What a new schedule starts from: the mode's own suggested times, or else weekdays from 9 to 5. */
fun State.startSchedule(mode: String) = this.mode(mode).madeFrom()?.let { suggested(it, mode) } ?: Suggestion.WORK.schedule(mode)

/** What "Add another time" starts from: the days that are still free, which are none if the mode locks every day. */
fun State.anotherTime(mode: String) = startSchedule(mode).let { s -> s.copy(days = s.days.filter { clashes(s.copy(days = setOf(it))).isEmpty() }.toSet().ifEmpty { DayOfWeek.entries.filter { clashes(s.copy(days = setOf(it))).isEmpty() }.toSet() }) }

/** The mode a plan for one day starts with. */
fun State.planMode() = usable.run { find { it.isSimple } ?: find { it.isOutside } ?: firstOrNull() }

/** What a plan for one day starts from: tomorrow, 10:00 to 12:00. */
fun State.newOuting(mode: String, today: LocalDate) = today.plusDays(1).let { Schedule(UUID.randomUUID().toString(), setOf(it.dayOfWeek), 10 * 60, 12 * 60, mode = mode, once = it) }

private val Entry.forSleep get() = spoken
private val Entry.forDay get() = daily || outdoors || audio
private val Entry.forOutside get() = outdoors || audio || spoken
private val Entry.forListening get() = audio || headphones

/** Where [app] is under "Suggested", whether or not you have that mode. */
fun suggestedIn(app: Entry) = listOfNotNull(
    "Sleep".takeIf { app.forSleep }, Suggestion.SIMPLE.title.takeIf { app.forDay }, "Headphones".takeIf { app.forListening }, "Driving".takeIf { app.forDriving }, "Always On".takeIf { app.background },
)

/** The apps to list first in a mode: the ones worth ticking. */
fun Mode.suggests(app: Entry) = when {
    id == DRIVING -> app.forDriving
    id == LISTENING -> app.forListening
    mostOpen -> false
    isSleep -> app.forSleep
    isSimple -> app.forDay
    isOutside -> app.forOutside
    else -> false // Nobody can tell what a mode of your own is for.
}

/** Adds a mode, or for null one of your own, with that [name]. The first one is always called [FIRST_MODE], so that whatever was set up before it uses it. */
fun State.addMode(suggestion: Suggestion?, id: String, name: String = ""): State {
    val others = if (noMode) emptyList() else modes
    val names = suggestion?.let { s -> sequenceOf(s.title) + generateSequence(2) { it + 1 }.map { "${s.title} $it" } } ?: sequenceOf(capital(name.trim()))
    val mode = Mode(if (noMode) FIRST_MODE else id, names.first { n -> suggestion == null || others.none { it.name == n } }, suggestion = suggestion?.name ?: OWN, draft = true)
    return copy(modes = others + mode)
}

/** Sorts the apps on this phone into kinds, from what they say about themselves and a few well-known names. */
class AppKinds(context: Context) {
    private val pm = context.packageManager
    /** Only a browser answers for a site no app has claimed. */
    private val browsers = pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_ALL)
        .map { it.activityInfo.packageName }.toSet()
    private val passwords = listOf("android.service.autofill.AutofillService", "android.service.credentials.CredentialProviderService")
        .flatMap { pm.queryIntentServices(Intent(it), 0) }.map { it.serviceInfo.packageName }.toSet()
    private val players = listOf("android.media.browse.MediaBrowserService", "androidx.media3.session.MediaLibraryService")
        .flatMap { pm.queryIntentServices(Intent(it), 0) }.map { it.serviceInfo.packageName }.toSet()
    /** Whatever offers to open a link to an app's page in a store. */
    private val stores = pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")), PackageManager.MATCH_ALL)
        .map { it.activityInfo.packageName }.toSet() - browsers
    private val texts = Telephony.Sms.getDefaultSmsPackage(context)
    private val mail = pm.queryIntentActivities(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
    private val vpns = pm.queryIntentServices(Intent("android.net.VpnService"), 0).map { it.serviceInfo.packageName }.toSet()

    /** Easy to get lost in, so never suggested. Not the phone's own texting app. */
    fun distracting(app: ApplicationInfo) = app.packageName != texts &&
        (absorbing(app) || app.category == ApplicationInfo.CATEGORY_NEWS || app.packageName in NAMES || browser(app) || store(app) || app.packageName in mail)

    /** Social apps, videos, games, news and shopping: what people open without thinking. */
    fun tempting(app: ApplicationInfo) = absorbing(app) || app.category == ApplicationInfo.CATEGORY_NEWS || app.packageName in NAMES

    /** The ones that need your eyes, so that they're no good for driving even if they play something. */
    private fun absorbing(app: ApplicationInfo) = Companion.absorbing(app)

    fun browser(app: ApplicationInfo) = app.packageName in browsers

    /** App stores are all treated alike, whether they came with the phone or not. */
    private fun store(app: ApplicationInfo) = app.packageName in STORES || app.packageName in stores

    /** Apps that keep the phone's calendar in step with an account, such as DAVx5. Mail apps do that too, but they are for reading. */
    private val syncers = pm.queryIntentServices(Intent("android.content.SyncAdapter"), PackageManager.GET_META_DATA)
        .filter { syncsCalendar(it.serviceInfo) }.map { it.serviceInfo.packageName }.toSet() - mail

    private fun syncsCalendar(service: ServiceInfo) = runCatching {
        val name = "http://schemas.android.com/apk/res/android" to "contentAuthority"
        service.loadXmlMetaData(pm, "android.content.SyncAdapter").use { x ->
            generateSequence { x.next() }.takeWhile { it != XmlPullParser.END_DOCUMENT }.any {
                val text = x.getAttributeResourceValue(name.first, name.second, 0)
                it == XmlPullParser.START_TAG && CalendarContract.AUTHORITY ==
                    if (text == 0) x.getAttributeValue(name.first, name.second) else pm.getResourcesForApplication(service.applicationInfo).getString(text)
            }
        }
    }.getOrDefault(false)

    /**
     * Shows the way on the car's screen. Neither the maps category nor answering to navigation links will do: taxi, delivery
     * and hiking apps do both. A few of those are on the car's screen too.
     */
    private val navigators = pm.queryIntentServices(Intent("androidx.car.app.CarAppService").addCategory("androidx.car.app.category.NAVIGATION"), 0).map { it.serviceInfo.packageName }
        .filter { app -> NOT_CARS.none(app::startsWith) }.toSet()

    private fun maps(app: ApplicationInfo) = app.packageName in MAPS || app.packageName in navigators

    /** Podcasts and audiobooks, to fall asleep to. To Android they're the same as music, so this goes by names. Music apps that have them count too. */
    fun spoken(app: ApplicationInfo, label: String) = !headphones(app, label) && "podcasters" !in label.lowercase() &&
        (SPOKEN.any { label.contains(it, true) || app.packageName.contains(it, true) } || TELLERS.any { label.startsWith(it, true) } || app.packageName in TELLING)

    /** Finds the way on foot or by bike, or records it. */
    fun trail(app: ApplicationInfo, label: String) = TRAILS.any { app.packageName.startsWith(it) } || !distracting(app) && TRAIL_WORDS.containsMatchIn(label)

    /** Good to have outdoors: maps, trails, activity trackers, the weather and the camera. */
    fun outdoors(app: ApplicationInfo, label: String) = trail(app, label) || maps(app) || app.packageName in TRACKERS ||
        !distracting(app) && (app.packageName in cameras || WEATHER.any { label.contains(it, true) })

    /** Whatever plays: music too. */
    fun audio(app: ApplicationInfo) = forDriving(app) && !maps(app)

    /** Sets up headphones or earbuds. */
    fun headphones(app: ApplicationInfo, label: String) = app.packageName in HEADPHONES || app.packageName.startsWith("com.samsung.accessory.") ||
        BUDS.any { label.contains(it, true) }

    /** Plays music as well as films. Good with headphones on, but not ticked by itself, nor suggested for the car or for falling asleep. */
    fun alsoPlays(app: ApplicationInfo) = app.packageName in ALSO_PLAYS

    /** Car navigation, and anything that plays: music, audiobooks, podcasts and radio. Headphone apps can be players too, but they're no use in a car. */
    fun forDriving(app: ApplicationInfo) = app.packageName in DRIVING || !absorbing(app) && !browser(app) &&
        (maps(app) || app.packageName in players || carPlayer(app)) && NOT_CARS.none(app.packageName::startsWith) && !headphones(app, app.loadLabel(pm).toString())

    /** Whether Android Auto shows it as a player. Other kinds are on the car's screen too, such as chats and smart homes. */
    private fun carPlayer(app: ApplicationInfo) = runCatching {
        val info = pm.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA)
        val xml = pm.getXml(app.packageName, info.metaData.getInt("com.google.android.gms.car.application"), info)!!
        xml.use { x ->
            generateSequence { x.next() }.takeWhile { it != XmlPullParser.END_DOCUMENT }
                .any { it == XmlPullParser.START_TAG && x.name == "uses" && x.getAttributeValue(null, "name") == "media" }
        }
    }.getOrDefault(false)

    /**
     * Came with the phone, and isn't one of the kinds people most want to block. Some phones install their own calculator,
     * notes or voice recorder like any other app, so those of Samsung and Google count too,
     * and so do apps that only sync contacts and calendars.
     */
    fun system(app: ApplicationInfo) = !distracting(app) && app.packageName !in DRIVING && (
        app.flags and ApplicationInfo.FLAG_SYSTEM != 0 && !forDriving(app) || app.packageName in syncers || app.packageName in SYNCERS ||
            MAKERS.any { app.packageName.startsWith(it) } && !app.packageName.contains("youtube"))

    fun passwords(app: ApplicationInfo) = app.packageName in passwords && !browser(app) && !system(app)

    /** Works in the background, and matters: a VPN, a device finder, a smoke alarm or a medical app. */
    fun background(app: ApplicationInfo, label: String) =
        app.packageName in vpns || app.packageName in FINDERS || WATCHFUL.any { label.contains(it, true) }

    private fun answering(action: String) = pm.queryIntentActivities(Intent(action), PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
    private val cameras = answering(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
    private val tools = cameras + answering(Intent.ACTION_TRANSLATE) + TRANSLATORS

    /** Quick tools you may need at any moment: the camera, for a photo that can't wait, and translation. */
    fun tool(app: ApplicationInfo) = app.packageName in tools && !distracting(app)

    private val writers = listOf("android.intent.action.CREATE_NOTE", "com.google.android.gms.actions.CREATE_NOTE").flatMap(::answering).toSet() + NOTES

    /** For writing something down before it's gone. Chat and mail apps offer to take a note too, but aren't for that. */
    fun notes(app: ApplicationInfo, label: String) = (app.packageName in writers || NOTE_WORDS.containsMatchIn(label)) && !distracting(app)

    /** How people reach you: the texting app you use, which also gets login codes, apps made for calling, and the big chat apps. Only suggested, as some people scroll there too. */
    fun calling(app: ApplicationInfo) = app.packageName == texts || app.packageName in CALLERS || app.packageName in CHATS

    companion object {
        fun absorbing(app: ApplicationInfo) = app.packageName in DISTRACTING || PREFIXES.any { app.packageName.startsWith(it) } ||
            app.category in setOf(ApplicationInfo.CATEGORY_SOCIAL, ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_GAME)

        private val DISTRACTING = setOf(
            "com.google.android.youtube", "com.facebook.katana", "com.facebook.lite", "com.instagram.android", "com.instagram.barcelona", "com.zhiliaoapp.musically",
            "com.twitter.android", "com.reddit.frontpage", "com.snapchat.android", "com.pinterest", "com.linkedin.android", "com.netflix.mediaclient", "tv.twitch.android.app",
        )
        /**
         * Android has no category for these, so the biggest ones around the world are known by name:
         * dating, sports and betting, food delivery, trading, news and forums, and then shops and marketplaces.
         */
        private val NAMES = setOf(
            "com.tinder", "com.bumble.app", "co.hinge.app", "com.okcupid.okcupid", "com.badoo.mobile", "com.grindrapp.android", "com.ftw_and_co.happn", "com.hily.app",
            "com.sofascore.results", "com.fivemobile.thescore", "de.motain.iliga", "com.livescore", "com.mobilefootie.wc2010", "eu.livesport.FlashScore_com",
            "com.nbaimd.gametime.nba2011", "com.gotv.nflgamecenter.us.lite", "com.bleacherreport.android.teamstream", "com.theathletic", "com.yahoo.mobile.client.android.sportacular",
            "com.ubercab.eats", "com.dd.doordash", "com.grubhub.android", "com.deliveroo.orderapp", "com.justeat.app.uk", "com.yopeso.lieferando", "com.takeaway.android",
            "com.glovo", "com.wolt.android", "com.application.zomato", "in.swiggy.android", "com.global.foodpanda.android", "com.instacart.client", "com.talabat",
            "br.com.brainweb.ifood", "com.dominospizza", "com.mcdonalds.app", "com.app.tgtg",
            "com.robinhood.android", "com.coinbase.android", "com.binance.dev", "com.etoro.openbook", "com.tradingview.tradingviewapp", "de.traderepublic.app",
            "com.avuscapital.trading212", "com.kraken.trade", "com.kraken.invest.app", "co.mona.android", "com.bybit.app", "com.okinc.okex.gp", "com.kubi.kucoin",
            "com.coinmarketcap.android", "com.zerodha.kite3", "com.nextbillion.groww", "com.yahoo.mobile.client.android.finance", "app.phantom", "io.metamask", "com.wallet.crypto.trustapp",
            "com.google.android.apps.magazines", "flipboard.app", "com.microsoft.amp.apps.bingnews", "com.samsung.android.app.spage", "jp.gocro.smartnews.android",
            "com.medium.reader", "com.substack.app", "com.quora.android", "com.imgur.mobile", "com.ninegag.android.app", "com.tumblr",
            "com.amazon.mShop.android.shopping", "in.amazon.mShop.android.shopping", "com.ebay.mobile", "com.etsy.android", "com.einnovation.temu", "com.zzkko",
            "com.alibaba.aliexpresshd", "com.contextlogic.wish", "com.shopify.arrive", "com.groupon", "com.walmart.android", "com.target.ui", "com.bestbuy.android",
            "com.costco.app.android", "com.thehomedepot", "com.lowes.android", "com.macys.android", "com.wayfair.wayfair", "com.ingka.ikea.app", "com.sephora",
            "com.nike.omega", "com.stockx.stockx", "com.inditex.zara", "com.uniqlo.usa.catalogue", "com.asos.app", "de.zalando.mobile", "de.aboutyou.mobile.app",
            "fr.vinted", "com.depop", "com.poshmark.app", "com.mercariapp.mercari", "com.kouzoh.mercari", "com.offerup", "com.wallapop", "fr.leboncoin",
            "com.ebay.kleinanzeigen", "com.gumtree.android", "com.ebay.gumtree.au", "com.bol.shop", "pl.allegro", "trendyol.com", "com.pozitron.hepsiburada",
            "com.noon.buyerapp", "com.mercadolibre", "com.schibsted.bomnegocio.androidApp", "com.flipkart.android", "com.myntra.android", "com.meesho.supply",
            "com.olx.southasia", "com.lazada.android", "com.tokopedia.tkpd", "com.coupang.mobile", "jp.co.rakuten.android", "com.taobao.taobao",
            "com.jingdong.app.mall", "com.xunmeng.pinduoduo",
        )
        /** For those with an app for each country or state. */
        private val PREFIXES = listOf("com.shopee.", "com.espn.", "com.draftkings.", "com.fanduel.", "com.betmgm.", "com.bet365", "com.williamhill.", "com.paddypower.")
        private val STORES = setOf("com.android.vending", "org.fdroid.fdroid", "com.sec.android.app.samsungapps", "com.aurora.store", "com.amazon.venezia")
        /** These sync only contacts, which chat apps do too, so they are known by name. */
        private val SYNCERS = setOf("at.bitfire.davdroid", "org.dmfs.carddav.sync", "com.messageconcept.peoplesyncclient")
        private val MAPS = setOf(
            "com.google.android.apps.maps", "com.waze", "com.here.app.maps", "com.tomtom.gplay.navapp", "com.sygic.aura", "com.generalmagic.magicearth",
            "net.osmand", "net.osmand.plus", "app.organicmaps",
        )
        /** Rides, public transport, hiking and cycling. With their other apps, such as the one for drivers. */
        private val NOT_CARS = listOf(
            "com.ubercab", "me.lyft.", "com.lyft.", "ee.mtakso.", "com.citymapper.", "com.tranzmate", "com.thetransitapp.",
            "de.komoot.", "com.alltrails.", "com.strava", "com.wikiloc.", "com.outdooractive.",
        )
        private val TRAILS = listOf(
            "de.komoot.", "com.alltrails.", "com.strava", "com.wikiloc.", "com.outdooractive.", "com.bergfex.tour", "com.trailbehind.android.gaiagps", "cz.seznam.mapy",
            "com.ridewithgps.", "net.osmand", "app.comaps.", "app.organicmaps",
        )
        private val TRAIL_WORDS = Regex("\\b(hikes?|hiking|trails?|trekking)\\b", RegexOption.IGNORE_CASE)
        /** Suunto, Garmin, Polar, adidas Running, Samsung Health and Fitbit. */
        private val TRACKERS = setOf("com.stt.android.suunto", "com.garmin.android.apps.connectmobile", "fi.polar.polarflow", "com.runtastic.android", "com.sec.android.app.shealth", "com.fitbit.FitbitMobile")
        private val WEATHER = listOf("weather", "wetter", "météo", "meteo")
        private val DRIVING = setOf("com.google.android.apps.maps", "com.waze", "com.spotify.music", "com.google.android.apps.youtube.music")
        private val MAKERS = listOf("com.samsung.", "com.sec.", "com.google.android.")
        private val FINDERS = setOf("com.google.android.apps.adm", "com.samsung.android.fmm", "com.samsung.android.app.find")
        private val TRANSLATORS = setOf("com.google.android.apps.translate", "com.deepl.mobiletranslator", "com.microsoft.translator", "com.naver.labs.translator", "ru.yandex.translate")
        /**
         * Samsung Notes, Google Keep, OneNote, Evernote, Notion, Obsidian, Joplin, Simplenote, Standard Notes, ColorNote, Zoho Notebook,
         * Notesnook, UpNote, Nextcloud Notes, and free ones: Notally, Quillpad, Omni Notes, Fossify and Simple Notes.
         */
        private val NOTES = setOf(
            "com.samsung.android.app.notes", "com.google.android.keep", "com.microsoft.office.onenote", "com.evernote", "notion.id", "md.obsidian",
            "net.cozic.joplin", "com.automattic.simplenote", "com.standardnotes", "com.socialnmobile.dictapps.notepad.color.note", "com.zoho.notebook",
            "com.streetwriters.notesnook", "com.getupnote.android", "it.niedermann.owncloud.notes", "com.omgodse.notally", "io.github.quillpad",
            "it.feio.android.omninotes", "it.feio.android.omninotes.foss", "org.fossify.notes", "com.simplemobiletools.notes.pro",
        )
        private val NOTE_WORDS = Regex("\\b(notes|notepad)\\b", RegexOption.IGNORE_CASE)
        private val SPOKEN = listOf("podcast", "audiobook", "audio book", "hörbuch", "hörbücher", "audiolibro", "livres audio", "luisterboek")
        private val TELLERS = listOf("Audible", "Libby", "LibriVox", "Libro.fm", "Storytel", "BookBeat", "Nextory", "Everand", "Pocket Casts", "AntennaPod", "Castbox", "Player FM", "Podbean", "Podkicker", "hoopla", "TuneIn")
        private val TELLING = setOf("com.audible.application", "com.overdrive.mobile.android.libby", "grit.storytel.app", "com.bookbeat.android", "de.danoeh.antennapod", "au.com.shiftyjelly.pocketcasts", "fm.player",
            // Mostly music, but with podcasts or audiobooks too.
            "com.spotify.music", "com.google.android.apps.youtube.music", "com.amazon.mp3", "deezer.android.app", "com.pandora.android", "com.clearchannel.iheartradio.controller",
            "com.bbc.sounds", "uk.co.bbc.sounds", "com.google.android.apps.books")
        private val BUDS = listOf("headphone", "earphone", "earbud", "galaxy buds", "pixel buds")
        /** The apps of the big headphone brands. Android has no kind for them, and few have "headphones" in their name. */
        private val HEADPHONES = setOf(
            "com.oceanwing.soundcore", "jbl.stc.com", "com.jbl.oneapp", "com.harman.ble.jbllink", "com.harman.akgn20lt", "com.sony.songpal.mdr", "com.sony.songpal",
            "com.bose.bosemusic", "com.bose.monet", "com.sennheiser.control", "com.sonova.chb.control", "com.jabra.moments", "com.apple.bnd",
            "com.samsung.android.app.watchmanager", "com.google.android.apps.wearables.maestro.companion", "com.nothing.smartcenter", "app.skullcandy",
            "com.zoundindustries.marshallbt", "com.bang_olufsen.OneApp", "dk.beoplay.app", "jp.co.audiotechnica.connect", "com.panasonic.technicsaudioconnect",
            "com.beyerdynamic.android", "com.beyerdynamic.app", "com.shure.listening", "com.corelink.earfun", "com.edifier.edifierconnect", "com.edifier.edifierconnex",
            "com.xingkeqi.peats", "com.thirtydays.headset", "com.onemore.life", "com.onemore.connect", "com.onemore.app.smartheadset.android",
            "com.huaweioverseas.smarthome", "com.mi.earphone", "com.oneplus.twspods", "com.heytap.headset", "com.oplus.melody", "com.realme.link",
            "com.tpvison.headphone", "com.philips.cl.headset", "cn.com.aftershokz.app", "com.bowerswilkins.splice", "com.bowers_wilkins.headphones",
        )
        private val ALSO_PLAYS = setOf("org.jellyfin.mobile")
        /** Yolla, Rebtel, Google Voice, Talk360, BOSS Revolution, Linphone and Zoiper. */
        private val CALLERS = setOf("com.yollacalls", "com.rebtel.android", "com.google.android.apps.googlevoice", "com.ringcredible", "net.idt.um.android.bossrevapp", "org.linphone", "com.zoiper.android.app")
        private val CHATS = setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms", "com.facebook.orca", "com.viber.voip", "jp.naver.line.android", "ch.threema.app", "com.tencent.mm")
        private val WATCHFUL = listOf("smoke", "security camera", "doorbell", "baby monitor", "babyphone", "x-sense", "first alert", "kidde", "glucose", "dexcom", "libre", "medisafe")
    }
}
