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

/** Høyeste bilde som leses i ett, etter forstørring. Høyere bilder deles i striper. */
private const val MAX_READ_HEIGHT = 2600
private const val STRIP_OVERLAP = 200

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
            return readGarminScreenshot { region, scale ->
                if (region != null) recognizer.readLines(bitmap, region, scale)
                else recognizer.readWhole(bitmap, scale)
            }
        } finally {
            recognizer.close()
            bitmap.recycle()
        }
    }

    private fun TextRecognizer.readWhole(bitmap: Bitmap, scale: Int): List<OcrLine> {
        val lines = strips(bitmap.height, MAX_READ_HEIGHT / scale, STRIP_OVERLAP).flatMap { strip ->
            readLines(bitmap, Region(0, strip.first, bitmap.width, strip.last), scale).filter { line ->
                // En linje som er kuttet av stripekanten kan være feillest; den står hel i
                // nabostripen.
                (strip.first == 0 || line.top > strip.first + 2) &&
                    (strip.last == bitmap.height || line.bottom < strip.last - 2)
            }
        }
        return withoutDuplicates(lines)
    }

    /** Linjene i et utsnitt av [bitmap], lest [scale] ganger forstørret, i bildets egne koordinater. */
    private fun TextRecognizer.readLines(bitmap: Bitmap, region: Region, scale: Int): List<OcrLine> {
        val left = region.left.coerceIn(0, bitmap.width)
        val top = region.top.coerceIn(0, bitmap.height)
        val width = region.right.coerceIn(left, bitmap.width) - left
        val height = region.bottom.coerceIn(top, bitmap.height) - top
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
