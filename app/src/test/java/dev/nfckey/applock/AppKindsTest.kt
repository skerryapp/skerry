package dev.nfckey.applock

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppKindsTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun app(name: String, kind: Int = ApplicationInfo.CATEGORY_UNDEFINED, came: Boolean = false) = ApplicationInfo().apply {
        packageName = name; category = kind; if (came) flags = ApplicationInfo.FLAG_SYSTEM
    }

    @Test fun `the phone maker's tools are system apps, even when installed like any other`() {
        val kinds = AppKinds(context)
        listOf("com.sec.android.app.popupcalculator", "com.samsung.android.app.notes", "com.google.android.calculator").forEach { assertTrue(it, kinds.system(app(it))) }
        assertTrue("a recorder is audio", kinds.system(app("com.sec.android.app.voicenote", ApplicationInfo.CATEGORY_AUDIO)))
        assertTrue(kinds.system(app("com.other.maker.tool", came = true)))
    }

    @Test fun `apps people want to block stay with their own`() {
        val kinds = AppKinds(context)
        listOf("com.google.android.youtube", "com.google.android.apps.youtube.kids", "com.google.android.apps.maps", "com.reddit.frontpage").forEach { assertFalse(it, kinds.system(app(it, came = it == "com.reddit.frontpage"))) }
        assertFalse(kinds.system(app("com.samsung.android.tvplus", ApplicationInfo.CATEGORY_VIDEO)))
        assertFalse(kinds.system(app("org.some.calculator")))
    }

    @Test fun `shops are suggested for blocking, and still have a website`() {
        val kinds = AppKinds(context)
        listOf("com.amazon.mShop.android.shopping", "com.ebay.mobile", "com.shopee.sg").forEach { assertTrue(it, kinds.distracting(app(it, came = true)) && !kinds.system(app(it, came = true))) }
        assertFalse(kinds.distracting(app("com.amazon.kindle")))
    }

    @Test fun `music plays and maps do not`() {
        val kinds = AppKinds(context)
        assertTrue(kinds.audio(app("com.spotify.music"))); assertFalse(kinds.audio(app("com.waze")))
    }

    @Test fun `outside knows trails, trackers and the weather`() {
        val kinds = AppKinds(context)
        OUTSIDE_APPS.forEach { a -> listOf(a.pkg, a.free).forEach { assertTrue(it, kinds.trail(app(it), a.name)) } }
        assertTrue(kinds.trail(app("some.app"), "Best Hiking Maps")); assertFalse("films", kinds.trail(app("some.app"), "Movie Trailers"))
        assertFalse(kinds.trail(app("some.game", ApplicationInfo.CATEGORY_GAME), "Trail Racer"))
        for ((pkg, label) in listOf("com.stt.android.suunto" to "Suunto", "com.sec.android.daemonapp" to "Weather", "com.google.android.apps.maps" to "Maps")) { assertTrue(label, kinds.outdoors(app(pkg), label)); assertFalse("still worth finding a trail app", kinds.trail(app(pkg), label)) }
        assertFalse(kinds.outdoors(app("com.ubercab"), "Uber")); assertFalse(kinds.outdoors(app("com.instagram.android"), "Instagram"))
    }

    @Test fun `sleep suggests podcasts and audiobooks, but no music-only apps`() {
        val kinds = AppKinds(context)
        for ((pkg, label) in listOf("com.audible.application" to "Audible", "com.bambuna.podcastaddict" to "Podcast Addict", "de.ph1b.audiobook" to "Voice", "some.library" to "Libby", "some.player" to "Hörbuch-Spieler", "com.spotify.music" to "Spotify", "com.google.android.apps.youtube.music" to "YT Music", "com.amazon.mp3" to "Amazon Music", "deezer.android.app" to "Deezer", "au.com.shiftyjelly.pocketcasts" to "Pocket Casts", "de.danoeh.antennapod" to "AntennaPod")) assertTrue(label, kinds.spoken(app(pkg), label))
        for ((pkg, label) in listOf("com.apple.android.music" to "Apple Music", "com.aspiro.tidal" to "TIDAL", "com.spotify.creators" to "Spotify for Podcasters", "com.google.android.apps.maps" to "Maps", "some.texts" to "Messages", "com.amazon.kindle" to "Kindle")) assertFalse(label, kinds.spoken(app(pkg), label))
    }

    @Test fun `app stores are all suggested for blocking, and never count as system apps`() {
        shadowOf(context.packageManager).run {
            val page = ComponentName("some.store", "some.store.Page")
            addActivityIfNotPresent(page); addIntentFilterForActivity(page, IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("market"); addCategory(Intent.CATEGORY_DEFAULT) })
        }
        val kinds = AppKinds(context)
        listOf(app("com.android.vending", came = true), app("org.fdroid.fdroid"), app("some.store")).forEach {
            assertTrue(it.packageName, kinds.distracting(it)); assertFalse(kinds.system(it))
        }
    }

    @Test fun `news, dating, sports, food, trading and mail are suggested, but not the texting app or a bank`() {
        shadowOf(context.packageManager).run {
            val page = ComponentName("some.mail", "some.mail.Write")
            addActivityIfNotPresent(page); addIntentFilterForActivity(page, IntentFilter(Intent.ACTION_SENDTO).apply { addDataScheme("mailto"); addCategory(Intent.CATEGORY_DEFAULT) })
        }
        org.robolectric.shadows.ShadowTelephony.ShadowSms.setDefaultSmsPackage("some.texts")
        val kinds = AppKinds(context)
        listOf(app("some.news", ApplicationInfo.CATEGORY_NEWS), app("com.tinder"), app("com.espn.score_center"), app("com.dd.doordash"), app("com.robinhood.android"), app("some.mail")).forEach { assertTrue(it.packageName, kinds.distracting(it)) }
        val texts = app("some.texts", ApplicationInfo.CATEGORY_SOCIAL); assertFalse(kinds.distracting(texts))
        assertFalse(kinds.distracting(app("some.bank"))); assertFalse(kinds.distracting(app("some.maps", ApplicationInfo.CATEGORY_MAPS)))
    }

    @Test fun `navigation is suggested for driving, but no taxis or smart homes`() {
        shadowOf(context.packageManager).run {
            for ((pkg, kind) in listOf("some.maps" to "NAVIGATION", "de.komoot.android" to "NAVIGATION", "com.ubercab.driver" to "NAVIGATION", "some.home" to "IOT")) {
                val service = ComponentName(pkg, "$pkg.Car"); addServiceIfNotPresent(service)
                addIntentFilterForService(service, IntentFilter("androidx.car.app.CarAppService").apply { addCategory("androidx.car.app.category.$kind") })
            }
            for (pkg in listOf("de.komoot.android", "com.ubercab", "some.taxi")) {
                val page = ComponentName(pkg, "$pkg.Go"); addActivityIfNotPresent(page)
                addIntentFilterForActivity(page, IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("google.navigation"); addCategory(Intent.CATEGORY_DEFAULT) })
            }
        }
        for (pkg in listOf("com.oceanwing.soundcore", "jbl.stc.com")) offers(pkg, "android.media.browse.MediaBrowserService")
        val kinds = AppKinds(context)
        for (pkg in listOf("de.komoot.android", "com.ubercab", "com.ubercab.driver", "some.taxi", "com.oceanwing.soundcore", "jbl.stc.com")) { assertFalse(pkg, kinds.forDriving(app(pkg))); assertFalse(pkg, kinds.audio(app(pkg))); assertFalse(pkg, kinds.spoken(app(pkg), pkg)) }
        for (pkg in listOf("com.here.app.maps", "com.sygic.aura", "net.osmand", "app.organicmaps")) assertTrue(pkg, kinds.forDriving(app(pkg)))
        assertTrue(kinds.headphones(app("com.oceanwing.soundcore"), "soundcore"))
        assertTrue(kinds.forDriving(app("some.maps"))); assertFalse(kinds.audio(app("some.maps")))
        assertFalse(kinds.forDriving(app("some.home"))); assertFalse(kinds.forDriving(app("com.ubercab", ApplicationInfo.CATEGORY_MAPS)))
    }

    @Test fun `the camera and translators are suggested for always on`() {
        shadowOf(context.packageManager).run {
            for (pkg in listOf("some.camera", "some.friends")) {
                val page = ComponentName(pkg, "$pkg.Camera"); addActivityIfNotPresent(page)
                addIntentFilterForActivity(page, IntentFilter("android.media.action.STILL_IMAGE_CAMERA").apply { addCategory(Intent.CATEGORY_DEFAULT) })
            }
        }
        val kinds = AppKinds(context)
        assertTrue(kinds.tool(app("some.camera", came = true))); assertTrue(kinds.tool(app("com.deepl.mobiletranslator")))
        assertFalse(kinds.tool(app("some.friends", ApplicationInfo.CATEGORY_SOCIAL))); assertFalse(kinds.tool(app("some.notes")))
    }

    @Test fun `notes apps are suggested for always on, but no chat that also takes notes`() {
        shadowOf(context.packageManager).run {
            for (pkg in listOf("some.pad", "some.friends")) {
                val page = ComponentName(pkg, "$pkg.New"); addActivityIfNotPresent(page)
                addIntentFilterForActivity(page, IntentFilter("com.google.android.gms.actions.CREATE_NOTE").apply { addCategory(Intent.CATEGORY_DEFAULT) })
            }
        }
        val kinds = AppKinds(context)
        for ((pkg, label) in listOf("com.samsung.android.app.notes" to "Samsung Notes", "com.google.android.keep" to "Keep", "some.pad" to "Pad", "other.pad" to "My Notepad")) assertTrue(label, kinds.notes(app(pkg), label))
        assertFalse(kinds.notes(app("some.friends", ApplicationInfo.CATEGORY_SOCIAL), "Friends")); assertFalse(kinds.notes(app("some.piano"), "Footnotes"))
    }

    @Test fun `apps that only sync contacts and calendars are system apps`() {
        assertTrue(AppKinds(context).system(app("at.bitfire.davdroid"))); assertFalse(AppKinds(context).system(app("com.whatsapp")))
    }

    private fun offers(pkg: String, action: String, kind: Int = ApplicationInfo.CATEGORY_UNDEFINED) = shadowOf(context.packageManager).run {
        installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = app(pkg, kind) })
        val service = ComponentName(pkg, "$pkg.Service")
        addServiceIfNotPresent(service); addIntentFilterForService(service, IntentFilter(action))
    }

    @Test fun `anything that plays audio is suggested for driving, but no video or social app`() {
        val player = "android.media.browse.MediaBrowserService"
        offers("com.books", player); offers("com.films", player, ApplicationInfo.CATEGORY_VIDEO); offers("com.friends", player, ApplicationInfo.CATEGORY_SOCIAL)
        val kinds = AppKinds(context)
        assertTrue(kinds.forDriving(app("com.books")))
        assertFalse(kinds.forDriving(app("com.films", ApplicationInfo.CATEGORY_VIDEO))); assertFalse(kinds.forDriving(app("com.friends", ApplicationInfo.CATEGORY_SOCIAL)))
        assertFalse(kinds.forDriving(app("com.notes")))
        assertFalse("a headphone app plays nothing", kinds.forDriving(app("com.headphones", ApplicationInfo.CATEGORY_AUDIO)))
    }

    @Test fun `any password manager is suggested for the day, but not the phone's own`() {
        offers("com.vault", "android.service.autofill.AutofillService"); offers("com.passkeys", "android.service.credentials.CredentialProviderService")
        offers("com.google.android.gms", "android.service.autofill.AutofillService")
        val kinds = AppKinds(context)
        assertEquals(listOf(true, true, false, false), listOf("com.vault", "com.passkeys", "com.google.android.gms", "com.notes").map { kinds.passwords(app(it)) }); assertFalse(kinds.background(app("com.vault"), "Vault"))
    }

    @Test fun `the apps of headphone brands are suggested for Headphones only`() {
        val kinds = AppKinds(context)
        for ((pkg, label) in listOf("com.oceanwing.soundcore" to "soundcore", "jbl.stc.com" to "JBL Headphones", "com.sony.songpal.mdr" to "Sony | Sound Connect", "com.samsung.accessory.zenithmgr" to "Galaxy Buds2 Pro", "some.brand" to "My Earbuds")) {
            assertTrue(label, kinds.headphones(app(pkg), label)); assertFalse(label, kinds.forDriving(app(pkg))); assertFalse(label, kinds.spoken(app(pkg), label))
        }
        for ((pkg, label) in listOf("com.sony.tvsideview.phone" to "Video & TV SideView", "com.spotify.music" to "Spotify", "com.samsung.android.calendar" to "Calendar")) assertFalse(label, kinds.headphones(app(pkg), label))
    }

    @Test fun `the texting app in use and calling apps are suggested for always on, but no chats`() {
        org.robolectric.shadows.ShadowTelephony.ShadowSms.setDefaultSmsPackage("dev.octoshrimpy.quik.fdroid")
        val kinds = AppKinds(context)
        for (pkg in listOf("dev.octoshrimpy.quik.fdroid", "com.yollacalls", "com.google.android.apps.googlevoice", "com.whatsapp", "org.telegram.messenger")) assertTrue(pkg, kinds.calling(app(pkg)))
        for (pkg in listOf("com.google.android.apps.messaging", "com.instagram.android", "com.chase.sig.android")) assertFalse(pkg, kinds.calling(app(pkg)))
    }

    @Test fun `Jellyfin is suggested for Headphones, but never ticked by itself`() {
        val kinds = AppKinds(context); val it = app("org.jellyfin.mobile", ApplicationInfo.CATEGORY_VIDEO)
        assertTrue(kinds.alsoPlays(it)); assertFalse(kinds.audio(it)); assertFalse(kinds.forDriving(it)); assertFalse(kinds.spoken(it, "Jellyfin")); assertFalse(kinds.system(it))
    }

    @Test fun `every permission is explained`() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS)
        val held = info.requestedPermissions!!.toSet() + (info.services.orEmpty().map { it.permission } + info.receivers.orEmpty().map { it.permission }).filterNotNull()
        val ours = held.filter { it != "android.permission.DUMP" } // Guards a library's receiver; this app doesn't hold it.
        assertEquals(ours.sorted(), (NEEDED + OPTIONAL + AUTOMATIC).flatMap { it.names.toList() }.sorted())
    }
}
