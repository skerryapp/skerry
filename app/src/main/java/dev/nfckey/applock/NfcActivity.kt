package dev.nfckey.applock

import android.app.PendingIntent
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.MifareUltralight
import android.nfc.tech.NdefFormatable
import kotlin.concurrent.thread
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class ScannedTag(val keyId: String?, val details: String, /** Empty, and this app could write on it: see [NfcActivity.writeOn]. */ val blank: Boolean = false, /** Already has what this app writes. */ val written: Boolean = false)

/**
 * All that is ever written on a tag, and only on an empty one after you said yes: which app it's for. Android then opens
 * that app right away, where it would otherwise ask between all apps that can read tags.
 */
fun tagNote(pkg: String) = NdefMessage(NdefRecord.createApplicationRecord(pkg))

fun isEmpty(message: NdefMessage?) = message == null || message.records.all { it.tnf == NdefRecord.TNF_EMPTY }

/** Listens for tags while on screen, which also stops other apps reacting to the same tap. */
abstract class NfcActivity : ComponentActivity() {
    var nfcOn by mutableStateOf(true)
        private set

    val hasNfc get() = NfcAdapter.getDefaultAdapter(this) != null

    abstract fun onTag(tag: ScannedTag)

    /** The id of the one tag to write on, while its owner holds the phone against it again. */
    protected open val writeOn: String? get() = null
    /** The tag as it reads afterwards, or null if that didn't work. */
    protected open fun onWritten(tag: ScannedTag?) {}

    /** The tag that was here last. Android says nothing more about one that just stays against the phone. */
    @Volatile private var last: Tag? = null

    /** Off the main thread. */
    private fun found(tag: Tag) {
        last = tag
        val scanned = read(tag)
        val id = writeOn ?: return runOnUiThread { onTag(scanned) }
        val done = scanned.takeIf { it.keyId == id }?.let { if (it.written) it else if (it.blank) write(tag) else null }
        runOnUiThread { if (writeOn == id) onWritten(done) }
    }

    /** You may still be holding the tag there when you say yes. If not, this does nothing, and it waits for the tag. */
    protected fun writeOnLast() {
        val tag = last ?: return
        val id = writeOn ?: return
        thread { if (read(tag).keyId == id) write(tag)?.let { runOnUiThread { if (writeOn == id) onWritten(it) } } }
    }

    /** Looks at the tag itself once more first, as what Android remembers of it may be old. One at a time. */
    @Synchronized
    private fun write(tag: Tag): ScannedTag? = runCatching {
        val note = tagNote(packageName)
        val ndef = Ndef.get(tag)
        if (ndef != null) ndef.use {
            it.connect()
            val has = it.ndefMessage
            // It got there the last time, when the tag was gone too soon to say so.
            if (has != note) {
                check(isEmpty(has) && it.isWritable && it.maxSize >= note.byteArrayLength)
                it.writeNdefMessage(note)
                // Android has said that it worked. Looking again can fail when the tag is just being taken away.
                check(runCatching { it.ndefMessage }.getOrNull().let { now -> isEmpty(now) || now == note })
            }
        } else {
            // Never been written on in this way, but it could still hold something else, such as a ticket.
            MifareUltralight.get(tag).use { it.connect(); for (page in 4..12 step 4) check(it.readPages(page).all { b -> b == 0.toByte() }) }
            NdefFormatable.get(tag).use { it.connect(); it.format(note) }
        }
        read(tag, note)
    }.getOrNull()

    override fun onResume() {
        super.onResume()
        use24Hour = DateFormat.is24HourFormat(this)
        val adapter = NfcAdapter.getDefaultAdapter(this)
        nfcOn = adapter == null || adapter.isEnabled // no point asking if there is no NFC to turn on
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        adapter?.enableReaderMode(this, ::found, flags, Bundle.EMPTY)
        // Second line of defence: if the phone skips the listener above, tags still come here, not to a chooser.
        adapter?.enableForegroundDispatch(this, PendingIntent.getActivity(this, 0,
            Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_MUTABLE), null, null)
    }

    override fun onPause() {
        super.onPause()
        NfcAdapter.getDefaultAdapter(this)?.run {
            disableReaderMode(this@NfcActivity)
            disableForegroundDispatch(this@NfcActivity)
        }
    }

    /** Handles the app being opened by a tag. */
    protected fun readFrom(intent: Intent): Boolean {
        if (intent.action !in setOf(NfcAdapter.ACTION_NDEF_DISCOVERED, NfcAdapter.ACTION_TECH_DISCOVERED, NfcAdapter.ACTION_TAG_DISCOVERED)) return false
        // Reopening from Recents replays the old intent; that is not a tap.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        @Suppress("DEPRECATION") // The typed version needs Android 13; this app supports 12.
        val tag = intent.getParcelableExtra<Tag>(NfcAdapter.EXTRA_TAG) ?: return false
        setIntent(Intent(Intent.ACTION_MAIN))
        if (writeOn != null) { thread { found(tag) }; return true }
        val scanned = read(tag)
        // This app asks for web tags when a key is one, so pass other people's web tags on to the browser.
        val link = intent.data
        if (link != null && intent.component?.className?.endsWith(".WebTags") == true && Repo.state.value.keys.none { it.id == scanned.keyId }) {
            startActivity(Intent(Intent.ACTION_VIEW, link).addCategory(Intent.CATEGORY_BROWSABLE))
            return true
        }
        onTag(scanned)
        return true
    }

    private fun read(tag: Tag, message: NdefMessage? = runCatching { Ndef.get(tag)?.cachedNdefMessage }.getOrNull()): ScannedTag {
        val uid = tag.id ?: ByteArray(0)
        val records = message?.records?.map { r ->
            r.toUri()?.toString() ?: "${String(r.type)}: ${String(r.payload).filter { !it.isISOControl() }}"
        }.orEmpty()
        val details = buildString {
            appendLine("Serial: ${uid.hex()}")
            appendLine("Type: ${tag.techList.joinToString { it.substringAfterLast('.') }}")
            append("Content: ${records.ifEmpty { listOf("empty") }.joinToString(" | ")}")
        }
        val open = runCatching { Ndef.get(tag)?.let { it.isWritable && it.maxSize >= tagNote(packageName).byteArrayLength } ?: (NdefFormatable.get(tag) != null && MifareUltralight.get(tag) != null) }.getOrDefault(false)
        return ScannedTag(tagKeyId(uid, message?.toByteArray()), details, open && isEmpty(message), message == tagNote(packageName))
    }

    protected fun toggle(tag: ScannedTag): Tap? {
        if (taps.isRepeat(tag.keyId, SystemClock.elapsedRealtime())) return null
        return Repo.tap(tag.keyId).also { if (it != Tap.LOCKED || this !is MainActivity) buzz(it in setOf(Tap.LOCKED, Tap.UNLOCKED, Tap.PICK_MODE)) }
    }

    protected fun repeats(tag: ScannedTag) = taps.isRepeat(tag.keyId, SystemClock.elapsedRealtime())

    protected fun markSeen(tag: ScannedTag) { taps.isRepeat(tag.keyId, SystemClock.elapsedRealtime()) }

    protected fun buzz(ok: Boolean) {
        val effect = if (ok) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_DOUBLE_CLICK
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(effect))
    }

    companion object { private val taps = Debounce(2000) }
}
