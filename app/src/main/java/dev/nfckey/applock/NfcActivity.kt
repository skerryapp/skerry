package dev.nfckey.applock

import android.app.PendingIntent
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class ScannedTag(val keyId: String?, val details: String)

/** Listens for tags while on screen, which also stops other apps reacting to the same tap. */
abstract class NfcActivity : ComponentActivity() {
    var nfcOn by mutableStateOf(true)
        private set

    val hasNfc get() = NfcAdapter.getDefaultAdapter(this) != null

    abstract fun onTag(tag: ScannedTag)

    override fun onResume() {
        super.onResume()
        use24Hour = DateFormat.is24HourFormat(this)
        val adapter = NfcAdapter.getDefaultAdapter(this)
        nfcOn = adapter == null || adapter.isEnabled // no point asking if there is no NFC to turn on
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        adapter?.enableReaderMode(this, { tag -> val s = read(tag); runOnUiThread { onTag(s) } }, flags, Bundle.EMPTY)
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

    private fun read(tag: Tag): ScannedTag {
        val message: NdefMessage? = runCatching { Ndef.get(tag)?.cachedNdefMessage }.getOrNull()
        val uid = tag.id ?: ByteArray(0)
        val records = message?.records?.map { r ->
            r.toUri()?.toString() ?: "${String(r.type)}: ${String(r.payload).filter { !it.isISOControl() }}"
        }.orEmpty()
        val details = buildString {
            appendLine("Serial: ${uid.hex()}")
            appendLine("Type: ${tag.techList.joinToString { it.substringAfterLast('.') }}")
            append("Content: ${records.ifEmpty { listOf("empty") }.joinToString(" | ")}")
        }
        return ScannedTag(tagKeyId(uid, message?.toByteArray()), details)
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
