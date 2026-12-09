package no.healthlog.app.screenshot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Tekstgjenkjenning på telefonen (ML Kit via Google Play-tjenester) - bildene sendes
 * ingen steder. Må kalles utenfor hovedtråden.
 */
object ScreenshotOcr {
    /**
     * Leser et skjermbilde. Mangler det tall etter første forsøk, leses bildet en gang
     * til i dobbel størrelse: et ensifret tall alene i et kort (Body Battery "9") blir
     * ofte oversett i full skjermstørrelse, men fanges når bildet er større.
     */
    fun readScreenshot(context: Context, uri: Uri): ParsedScreenshot {
        val first = parseGarminScreenshot(readLines(context, uri, scale = 1))
        if (first.screen == null || first.days.none { it.isIncomplete(first.screen) }) return first
        val second = parseGarminScreenshot(readLines(context, uri, scale = 2))
        if (second.screen != first.screen) return first
        val retry = second.days.associateBy { it.date }
        // Første lesing vinner; den andre fyller bare hullene.
        return first.copy(days = first.days.map { day -> retry[day.date]?.merge(day) ?: day })
    }

    private fun readLines(context: Context, uri: Uri, scale: Int): List<OcrLine> {
        val image = if (scale == 1) {
            InputImage.fromFilePath(context, uri)
        } else {
            val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return emptyList()
            val scaled = Bitmap.createScaledBitmap(bitmap, bitmap.width * scale, bitmap.height * scale, true)
            if (scaled !== bitmap) bitmap.recycle()
            InputImage.fromBitmap(scaled, 0)
        }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = Tasks.await(recognizer.process(image))
            return text.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    val box = line.boundingBox ?: return@mapNotNull null
                    OcrLine(line.text, box.left, box.top, box.right, box.bottom)
                }
            }
        } finally {
            recognizer.close()
        }
    }
}
