package dev.nfckey.applock

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * A tag on paper. The code is made here and kept, so it can be printed again, but it's never shown, saved or printed
 * during a lock. Its [Key] has only a fingerprint of it, as with a tag, so a setup file can't give it away.
 */
object QrCode {
    /** Marks a [Key] as one of these. */
    const val DETAILS = "Printed QR code"
    const val FILE = "skerry-code.png"
    private const val START = "SKERRY-"

    /** Only what a QR code can hold in its most compact way. Not a link, so other camera apps open nothing. */
    fun make(): String = START + ByteArray(16).also(SecureRandom()::nextBytes).hex().uppercase()

    fun keyId(text: String) = MessageDigest.getInstance("SHA-256").digest("qr:$text".toByteArray()).hex()

    fun matrix(text: String): BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.Q, EncodeHintType.MARGIN to 0))

    /** Finds a code in the gray values of one camera picture. */
    fun read(gray: ByteArray, width: Int, height: Int): String? = runCatching {
        val picture = BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(gray, width, height, 0, 0, width, height, false)))
        QRCodeReader().decode(picture, mapOf(DecodeHintType.TRY_HARDER to true)).text
    }.getOrNull()

    /** The code with its caption, [size] wide with its white border. Always black on white, or it can't be read. */
    fun draw(canvas: Canvas, text: String, left: Float, top: Float, size: Float) {
        val code = matrix(text)
        val dot = size / (code.width + 8)
        val black = Paint().apply { color = Color.BLACK }
        canvas.drawRect(left, top, left + size, top + size * TALL, Paint().apply { color = Color.WHITE })
        for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) canvas.drawRect(left + (x + 4) * dot, top + (y + 4) * dot, left + (x + 5) * dot, top + (y + 5) * dot, black)
        val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textAlign = Paint.Align.CENTER; textSize = size / 16 }
        // The phone's own camera app would only show some letters, so say where to scan it.
        listOf("To lock or unlock, open ${BuildConfig.APP_NAME}", "and tap \"$SCAN\".").forEachIndexed { i, line -> canvas.drawText(line, left + size / 2, top + size * (1.03f + i * 0.08f), words) }
    }

    const val TALL = 1.16f

    fun picture(text: String, width: Int): Bitmap = Bitmap.createBitmap(width, (width * TALL).toInt(), Bitmap.Config.ARGB_8888).also { draw(Canvas(it), text, 0f, 0f, width.toFloat()) }

    fun save(context: Context, code: String, to: Uri) = runCatching {
        context.contentResolver.openOutputStream(to, "wt")!!.use { picture(code, 1200).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.isSuccess

    /** Sends the picture with an app you choose, such as an email to yourself. Nothing of it stays here: see [forget]. */
    fun share(context: Context, code: String): Intent {
        val file = File(folder(context).apply { mkdirs() }, FILE)
        file.outputStream().use { picture(code, 1200).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.shared", file)
        return Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, "${BuildConfig.APP_NAME} code")
            .apply { clipData = ClipData.newRawUri(null, uri) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** The picture made for sending goes once the code is scanned, and whenever the app starts. */
    fun forget(context: Context) { folder(context).deleteRecursively() }

    private fun folder(context: Context) = File(context.cacheDir, "code")

    /** One page with the code in the middle, about 7 cm wide. */
    fun print(context: Context, text: String) {
        val adapter = object : PrintDocumentAdapter() {
            private lateinit var paper: PrintAttributes

            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, done: LayoutResultCallback, extras: Bundle?) {
                paper = new
                done.onLayoutFinished(PrintDocumentInfo.Builder(FILE.replace("png", "pdf")).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(1).build(), old != new)
            }

            override fun onWrite(pages: Array<out PageRange>?, to: ParcelFileDescriptor, cancel: CancellationSignal?, done: WriteResultCallback) {
                // The print screen may still be open when a lock starts.
                if (Repo.state.value.locked) return done.onWriteFailed("Unlock your phone first.")
                val pdf: PdfDocument = PrintedPdfDocument(context, paper)
                try {
                    val page = (pdf as PrintedPdfDocument).startPage(0)
                    val size = minOf(200f, page.canvas.width * 0.9f) // in points, 72 to an inch
                    draw(page.canvas, text, (page.canvas.width - size) / 2, page.canvas.height * 0.2f, size)
                    pdf.finishPage(page)
                    FileOutputStream(to.fileDescriptor).use(pdf::writeTo)
                    done.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { done.onWriteFailed(e.message) } finally { pdf.close() }
            }
        }
        context.getSystemService(PrintManager::class.java).print("${BuildConfig.APP_NAME} code", adapter, null)
    }
}
