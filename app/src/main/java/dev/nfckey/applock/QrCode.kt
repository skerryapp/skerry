package dev.nfckey.applock

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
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

    /**
     * A card in the app's colors, [size] wide: the name, the code, how to use it, and the phone standing in the sea. The code has
     * nothing inside it and stays dark on white with a wide white border, or cameras have trouble with it. The same in dark mode, as it's for paper.
     */
    fun draw(canvas: Canvas, text: String, left: Float, top: Float, size: Float) {
        fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        fun words(line: String, y: Float, high: Float, color: Int, bold: Boolean) = canvas.drawText(line, 500f, y, fill(color).apply {
            textAlign = Paint.Align.CENTER; textSize = high; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        })
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(size / 1000, size / 1000) // Everything below counts in thousandths of the width.
        val tall = TALL * 1000
        canvas.clipPath(Path().apply { addRoundRect(0f, 0f, 1000f, tall, 70f, 70f, Path.Direction.CW) })
        canvas.drawRect(0f, 0f, 1000f, tall, fill(SKY))
        words(BuildConfig.APP_NAME, 132f, 96f, INK, true)
        words("Lock your phone. Find your island.", 196f, 42f, DEEP, false)
        canvas.drawRoundRect(80f, 240f, 920f, 1080f, 48f, 48f, fill(Color.WHITE))
        val code = matrix(text)
        val dot = 840f / (code.width + 8)
        // Without smoothing, so that no thin light lines show between the dots.
        val dark = Paint().apply { color = CODE }
        for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) canvas.drawRect(80 + (x + 4) * dot, 240 + (y + 4) * dot, 80 + (x + 5) * dot, 240 + (y + 5) * dot, dark)
        // The phone's own camera app would only show some letters, so say where to scan it.
        words("To lock or unlock, open ${BuildConfig.APP_NAME}", 1160f, 46f, INK, true)
        words("and tap \"$SCAN\".", 1220f, 46f, INK, true)
        canvas.save()
        canvas.rotate(12f, 770f, 1420f)
        canvas.drawRoundRect(700f, 1268f, 840f, 1564f, 32f, 32f, fill(Color.WHITE))
        canvas.drawRoundRect(749f, 1290f, 791f, 1303f, 7f, 7f, fill(SKY))
        canvas.restore()
        fun wave(y: Float, from: Float, color: Int) = canvas.drawPath(Path().apply {
            moveTo(from, y)
            var x = from
            while (x < 1000f) { rQuadTo(62.5f, -34f, 125f, 0f); rQuadTo(62.5f, 34f, 125f, 0f); x += 250f }
            lineTo(x, tall); lineTo(from, tall); close()
        }, fill(color))
        wave(1420f, 0f, SEA_COLOR)
        wave(1500f, -160f, DEEP)
        canvas.restore()
    }

    private val SKY = Color.rgb(0xEB, 0xCD, 0xEF)
    private val INK = Color.rgb(0x3A, 0x25, 0x45)
    private val CODE = Color.rgb(0x2A, 0x17, 0x38)
    private val SEA_COLOR = Color.rgb(0x8A, 0x5B, 0xB0)
    private val DEEP = Color.rgb(0x62, 0x3B, 0x87)

    const val TALL = 1.58f

    fun picture(text: String, width: Int): Bitmap = Bitmap.createBitmap(width, (width * TALL).toInt(), Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); draw(Canvas(it), text, 0f, 0f, width.toFloat()) }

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

    /** One page with the code in the middle, about 8 cm wide. */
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
                    val size = minOf(240f, page.canvas.width * 0.9f, page.canvas.height * 0.9f / TALL) // in points, 72 to an inch
                    draw(page.canvas, text, (page.canvas.width - size) / 2, minOf(page.canvas.height * 0.2f, (page.canvas.height - size * TALL) / 2), size)
                    pdf.finishPage(page)
                    FileOutputStream(to.fileDescriptor).use(pdf::writeTo)
                    done.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { done.onWriteFailed(e.message) } finally { pdf.close() }
            }
        }
        context.getSystemService(PrintManager::class.java).print("${BuildConfig.APP_NAME} code", adapter, null)
    }
}
