package no.healthlog.app.screenshot

import android.content.Context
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
    fun readLines(context: Context, uri: Uri): List<OcrLine> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = Tasks.await(recognizer.process(InputImage.fromFilePath(context, uri)))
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
