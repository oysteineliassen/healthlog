package no.healthlog.app.screenshot

import java.time.LocalDate

/**
 * Leser ukeslistene i Garmin Connect (Søvn, Pulsvariasjonsstatus, Stress, Body Battery)
 * fra tekstgjenkjenningen av et skjermbilde. Ren Kotlin uten Android, så den kan testes
 * med linjene slik ML Kit gir dem: tekst pluss plassering på bildet.
 *
 * Hvert dagskort har en ukedag og en dato ("9. desember") til venstre og tallene til
 * høyre. Datoene er ankere: alt som står i samme kort som en dato hører til den dagen.
 */

/** Én tekstlinje fra tekstgjenkjenningen, med plassering i piksler. */
data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

enum class GarminScreen { SLEEP, HRV, STRESS, BODY_BATTERY }

/** Verdiene for én dag. Null = ikke på dette skjermbildet. */
data class ScreenshotDay(
    val date: LocalDate,
    val sleepScore: Int? = null,
    val sleepMinutes: Int? = null,
    val hrvMs: Double? = null,
    val stress: Int? = null,
    val bodyBatteryMax: Int? = null,
    val bodyBatteryMin: Int? = null
) {
    /** Slår sammen to skjermbilder for samme dag; verdiene i [other] vinner der begge har en. */
    fun merge(other: ScreenshotDay) = ScreenshotDay(
        date = date,
        sleepScore = other.sleepScore ?: sleepScore,
        sleepMinutes = other.sleepMinutes ?: sleepMinutes,
        hrvMs = other.hrvMs ?: hrvMs,
        stress = other.stress ?: stress,
        bodyBatteryMax = other.bodyBatteryMax ?: bodyBatteryMax,
        bodyBatteryMin = other.bodyBatteryMin ?: bodyBatteryMin
    )

    /** true når denne listen skulle gitt flere tall for dagen enn den gjorde. */
    fun isIncomplete(screen: GarminScreen): Boolean = when (screen) {
        GarminScreen.SLEEP -> sleepScore == null
        GarminScreen.HRV -> hrvMs == null
        GarminScreen.STRESS -> stress == null
        GarminScreen.BODY_BATTERY -> bodyBatteryMax == null || bodyBatteryMin == null
    }

    val isEmpty: Boolean
        get() = listOf(sleepScore, sleepMinutes, hrvMs, stress, bodyBatteryMax, bodyBatteryMin).all { it == null }
}

/** Resultatet for ett skjermbilde: hvilken liste det var, og dagene som ble funnet. */
data class ParsedScreenshot(val screen: GarminScreen?, val days: List<ScreenshotDay>)

private val MONTHS = listOf(
    "jan", "feb", "mar", "apr", "mai", "jun", "jul", "aug", "sep", "okt", "nov", "des"
)
private val ENGLISH_MONTHS = mapOf("may" to 5, "oct" to 10, "dec" to 12)

// "9. desember", "9. des.", "9 Dec" - men ikke "3.–9. des." i overskriften.
private val DATE = Regex("""(?<![\d–-])(\d{1,2})\.?\s+([a-zæøå]{3,})\.?""")
private val PLAIN_NUMBER = Regex("""^\D{0,2}(\d{1,3})$""")
private val MS_VALUE = Regex("""(\d{1,3})\s*ms""")
private val DURATION = Regex("""^(\d{1,2})\s*[th](?:\s*(\d{1,2})\s*m(?:in)?)?$""")

fun detectScreen(lines: List<OcrLine>): GarminScreen? {
    val all = lines.joinToString("\n") { it.text.lowercase() }
    return when {
        "pulsvariasjon" in all || "over natten" in all || "hrv" in all || "overnight" in all -> GarminScreen.HRV
        "body battery" in all -> GarminScreen.BODY_BATTERY
        "stressnivå" in all || "stress level" in all || lines.any { it.text.trim().equals("stress", ignoreCase = true) } ->
            GarminScreen.STRESS
        "poengsum" in all || "varighet" in all || "søvn" in all || "sleep" in all -> GarminScreen.SLEEP
        else -> null
    }
}

/** Datoen i en linje, eller null. Året er det siste der datoen ikke ligger etter [today]. */
internal fun parseDate(text: String, today: LocalDate): LocalDate? {
    val line = text.lowercase().trim()
    if ('–' in line || '-' in line) return null
    val m = DATE.find(line) ?: return null
    val day = m.groupValues[1].toInt()
    val word = m.groupValues[2]
    val month = MONTHS.indexOfFirst { word.startsWith(it) }.takeIf { it >= 0 }?.plus(1)
        ?: ENGLISH_MONTHS.entries.firstOrNull { word.startsWith(it.key) }?.value
        ?: return null
    val candidate = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
    return if (candidate.isAfter(today)) candidate.minusYears(1) else candidate
}

fun parseGarminScreenshot(lines: List<OcrLine>, today: LocalDate = LocalDate.now()): ParsedScreenshot {
    val screen = detectScreen(lines) ?: return ParsedScreenshot(null, emptyList())
    val anchors = lines.mapNotNull { line -> parseDate(line.text, today)?.let { line to it } }
        .sortedBy { it.first.centerY }
    if (anchors.isEmpty()) return ParsedScreenshot(screen, emptyList())

    // Avstanden mellom to kort som står rett under hverandre (den minste), så vi vet hvor
    // langt opp og ned et kort strekker seg. Ett kort alene: anslått fra linjehøyden.
    val lineHeight = anchors.first().first.let { it.bottom - it.top }.coerceAtLeast(10)
    val spacing = anchors.zipWithNext { a, b -> b.first.centerY - a.first.centerY }
        .filter { it > lineHeight }
        .minOrNull() ?: (lineHeight * 5)

    val days = anchors.mapNotNull { (anchor, date) ->
        val from = anchor.centerY - spacing * 0.6
        val to = anchor.centerY + spacing * 0.4
        val inCard = lines.filter { it !== anchor && it.centerY > from && it.centerY < to && it.left > anchor.right }
        val day = when (screen) {
            GarminScreen.SLEEP -> {
                val score = inCard.firstNotNullOfOrNull { plainNumber(it.text) }?.takeIf { it in 0..100 }
                val minutes = inCard.firstNotNullOfOrNull { duration(it.text) }?.takeIf { it in 1..24 * 60 }
                ScreenshotDay(date, sleepScore = score, sleepMinutes = minutes)
            }
            GarminScreen.HRV -> {
                // To verdier per dag: 7-dagers snitt (midten) og natten (lengst til høyre).
                val night = inCard.mapNotNull { l -> MS_VALUE.find(l.text)?.let { l.centerX to it.groupValues[1].toInt() } }
                    .maxByOrNull { it.first }?.second?.takeIf { it in 5..250 }
                ScreenshotDay(date, hrvMs = night?.toDouble())
            }
            GarminScreen.STRESS -> {
                val stress = inCard.firstNotNullOfOrNull { plainNumber(it.text) }?.takeIf { it in 0..100 }
                ScreenshotDay(date, stress = stress)
            }
            GarminScreen.BODY_BATTERY -> {
                val numbers = inCard.mapNotNull { l -> plainNumber(l.text)?.let { l.centerX to it } }
                    .filter { it.second in 0..100 }
                    .sortedBy { it.first }
                // Hvert tall hører til etiketten ("Høyt"/"Lavt") rett under det. Da blir et
                // tall riktig plassert selv om tekstgjenkjenningen mistet det andre (et
                // ensifret "9" blir lett borte).
                val highLabel = inCard.firstOrNull { it.text.trim().lowercase() in setOf("høyt", "high") }
                val lowLabel = inCard.firstOrNull { it.text.trim().lowercase() in setOf("lavt", "low") }
                if (highLabel != null && lowLabel != null) {
                    val (high, low) = numbers.partition { (x, _) ->
                        kotlin.math.abs(x - highLabel.centerX) <= kotlin.math.abs(x - lowLabel.centerX)
                    }
                    ScreenshotDay(date, bodyBatteryMax = high.firstOrNull()?.second, bodyBatteryMin = low.lastOrNull()?.second)
                } else if (numbers.size >= 2) {
                    // Uten etiketter: høyt står til venstre for lavt.
                    ScreenshotDay(date, bodyBatteryMax = numbers.first().second, bodyBatteryMin = numbers.last().second)
                } else {
                    ScreenshotDay(date)
                }
            }
        }
        day.takeUnless { it.isEmpty }
    }
    return ParsedScreenshot(screen, days)
}

/** Slår sammen dagene fra flere skjermbilder, én rad per dato, nyeste dato først. */
fun mergeScreenshotDays(parsed: List<ParsedScreenshot>): List<ScreenshotDay> =
    parsed.flatMap { it.days }
        .groupBy { it.date }
        .map { (_, sameDate) -> sameDate.reduce { acc, d -> acc.merge(d) } }
        .sortedByDescending { it.date }

// Et tall som står helt alene leses noen ganger som en bokstav som ligner ("9" -> "g").
private val LOOKALIKE_DIGITS = mapOf('g' to 9, 'q' to 9, 'o' to 0, 'O' to 0, 'l' to 1, 'I' to 1, '|' to 1, 'S' to 5, 's' to 5, 'B' to 8, 'Z' to 2)

private fun plainNumber(text: String): Int? {
    val t = text.trim()
    if (t.length == 1) LOOKALIKE_DIGITS[t[0]]?.let { return it }
    return PLAIN_NUMBER.find(t)?.groupValues?.get(1)?.toInt()
}

private fun duration(text: String): Int? {
    val m = DURATION.find(text.trim().lowercase()) ?: return null
    return m.groupValues[1].toInt() * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
}
