package no.healthlog.app.screenshot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Minste side ML Kit godtar. */
private const val MIN_IMAGE_SIDE = 32

/**
 * Tekstgjenkjenning på telefonen (ML Kit via Google Play-tjenester) - bildene sendes
 * ingen steder. Må kalles utenfor hovedtråden.
 */
object ScreenshotOcr {

    /** Leser et skjermbilde fra Garmin Connect, med nye forsøk der tall mangler (se readGarminScreenshot). */
    fun readScreenshot(context: Context, uri: Uri): ParsedScreenshot {
        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: return ParsedScreenshot(null, emptyList())
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            return readGarminScreenshot { region, scale -> recognizer.readLines(bitmap, region, scale) }
        } finally {
            recognizer.close()
            bitmap.recycle()
        }
    }

    /** Linjene i et utsnitt av [bitmap], lest [scale] ganger forstørret, i bildets egne koordinater. */
    private fun TextRecognizer.readLines(bitmap: Bitmap, region: Region?, scale: Int): List<OcrLine> {
        val left = (region?.left ?: 0).coerceIn(0, bitmap.width)
        val top = (region?.top ?: 0).coerceIn(0, bitmap.height)
        val width = (region?.right ?: bitmap.width).coerceIn(left, bitmap.width) - left
        val height = (region?.bottom ?: bitmap.height).coerceIn(top, bitmap.height) - top
        if (width * scale < MIN_IMAGE_SIDE || height * scale < MIN_IMAGE_SIDE) return emptyList()

        val cropped = Bitmap.createBitmap(bitmap, left, top, width, height)
        val scaled = Bitmap.createScaledBitmap(cropped, width * scale, height * scale, true)
        try {
            val text = Tasks.await(process(InputImage.fromBitmap(scaled, 0)))
            return text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                OcrLine(
                    line.text,
                    left = left + box.left / scale,
                    top = top + box.top / scale,
                    right = left + box.right / scale,
                    bottom = top + box.bottom / scale
                )
            }
        } finally {
            // Både utsnitt og skalering kan gi tilbake samme objekt når ingenting endres.
            if (scaled !== cropped && scaled !== bitmap) scaled.recycle()
            if (cropped !== bitmap) cropped.recycle()
        }
    }
}
